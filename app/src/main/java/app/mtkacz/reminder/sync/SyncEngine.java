package app.mtkacz.reminder.sync;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskDao;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Core bidirectional synchronization engine reconciling local Room {@link Task} entities with the
 * single JSON sync file stored in the user's Google Drive {@code appDataFolder}.
 *
 * <p>Key guarantees:
 * <ul>
 *     <li><b>Process-wide serialization:</b> Synchronizes execution under a static lock so manual,
 *     debounced, and periodic workers never collide.</li>
 *     <li><b>Last-write-wins merge by {@code syncUuid}:</b> Compares {@code updatedAt} timestamps
 *     per task while merging recurring {@code completedDates} and {@code excludedDates} sets and
 *     preserving local Room primary keys ({@code Task.id}) so {@link AlarmHelper} {@code PendingIntent}s
 *     stay stable.</li>
 *     <li><b>Optimistic concurrency &amp; token refresh:</b> Retries once on HTTP 401 after clearing
 *     stale OAuth tokens and retries merge on {@link DriveSyncClient.RevisionConflictException} when
 *     another device updates {@code headRevisionId} mid-sync.</li>
 *     <li><b>Tombstone GC:</b> Purges synced soft-deleted tombstones older than 30 days.</li>
 * </ul>
 */
public class SyncEngine {

    private static final String TAG = "SyncEngine";

    /**
     * App-scoped broadcast action emitted whenever remote sync changes modify local Room tasks.
     */
    public static final String ACTION_TASKS_SYNCED = "app.mtkacz.reminder.ACTION_TASKS_SYNCED";

    private static final long TOMBSTONE_RETENTION_MILLIS = 30L * 24 * 60 * 60 * 1000L;
    private static final int MAX_MERGE_ATTEMPTS = 2;
    private static final Object SYNC_LOCK = new Object();

    /**
     * Abstraction for supplying and invalidating OAuth2 access tokens during sync runs.
     */
    public interface TokenProvider {
        String getAccessToken() throws AuthRequiredException;

        default void clearAccessToken(String token) {
            // Optional hook for clearing stale cached OAuth tokens on HTTP 401
        }
    }

    /**
     * Callback invoked after remote changes are applied to local Room storage so UI caches
     * and system alarms can be refreshed.
     */
    public interface PostSyncCallbacks {
        void onLocalTasksModified();
    }

    private final AppDatabase db;
    private final TaskDao dao;
    private final PreferencesManager prefs;
    private final TokenProvider tokenProvider;
    private final DriveSyncClient driveClient;
    private final PostSyncCallbacks postSyncCallbacks;

    public SyncEngine(Context context) {
        Context appContext = context.getApplicationContext();
        this.db = AppDatabase.getInstance(appContext);
        this.dao = this.db.taskDao();
        this.prefs = new PreferencesManager(appContext);
        GoogleAuthManager authManager = new GoogleAuthManager(appContext);
        this.tokenProvider = new TokenProvider() {
            @Override
            public String getAccessToken() throws AuthRequiredException {
                return authManager.getAccessTokenBlocking();
            }

            @Override
            public void clearAccessToken(String token) {
                authManager.clearAccessTokenBlocking(token);
            }
        };
        this.driveClient = new DriveSyncClient();
        this.postSyncCallbacks = () -> {
            TaskRepository.markDataChanged();
            AlarmHelper.rescheduleAll(appContext);
            Intent broadcast = new Intent(ACTION_TASKS_SYNCED);
            broadcast.setPackage(appContext.getPackageName());
            appContext.sendBroadcast(broadcast);
        };
    }

    public SyncEngine(
            AppDatabase db,
            PreferencesManager prefs,
            TokenProvider tokenProvider,
            DriveSyncClient driveClient,
            PostSyncCallbacks postSyncCallbacks) {
        this.db = db;
        this.dao = db.taskDao();
        this.prefs = prefs;
        this.tokenProvider = tokenProvider;
        this.driveClient = driveClient;
        this.postSyncCallbacks = postSyncCallbacks;
    }

    /**
     * Executes a full bidirectional sync cycle if {@code GOOGLE_DRIVE} sync mode is active.
     *
     * @throws IOException           on network or Google Drive API failures
     * @throws AuthRequiredException when the user must re-authenticate or re-grant Drive consent
     */
    public void synchronize() throws IOException, AuthRequiredException {
        synchronized (SYNC_LOCK) {
            if (!prefs.isGoogleDriveMode()) {
                Log.d(TAG, "Skipping sync - not in GOOGLE_DRIVE mode.");
                return;
            }

            String accessToken = tokenProvider.getAccessToken();
            boolean anyLocalChangesFromRemote = false;
            boolean retriedAfter401 = false;

            for (int attempt = 1; attempt <= MAX_MERGE_ATTEMPTS; attempt++) {
                try {
                    boolean modifiedLocal = performSyncAttempt(accessToken);
                    if (modifiedLocal) {
                        anyLocalChangesFromRemote = true;
                    }
                    break;
                } catch (AuthRequiredException authEx) {
                    if (authEx.getHttpCode() == 401 && !retriedAfter401) {
                        Log.w(TAG, "Received HTTP 401, clearing cached access token and retrying once.");
                        retriedAfter401 = true;
                        tokenProvider.clearAccessToken(accessToken);
                        accessToken = tokenProvider.getAccessToken();
                        attempt--;
                    } else {
                        throw authEx;
                    }
                } catch (DriveSyncClient.RevisionConflictException conflict) {
                    Log.w(TAG, "Revision conflict on attempt " + attempt + ": " + conflict.getMessage());
                    if (attempt == MAX_MERGE_ATTEMPTS) {
                        throw conflict;
                    }
                }
            }

            if (anyLocalChangesFromRemote) {
                TaskRepository.markDataChanged();
                if (postSyncCallbacks != null) {
                    postSyncCallbacks.onLocalTasksModified();
                }
            }

            prefs.setLastSyncTime(System.currentTimeMillis());
            prefs.setLastSyncError(null);
        }
    }

    private boolean performSyncAttempt(String accessToken) throws IOException, AuthRequiredException {
        long now = System.currentTimeMillis();
        long tombstoneCutoff = now - TOMBSTONE_RETENTION_MILLIS;
        final String cachedFileId = prefs.getDriveFileId();
        final String cachedRev = prefs.getLastSyncedHeadRevisionId();
        final long lastSyncTime = prefs.getLastSyncTime();

        // 1. Discover remote sync file(s) ordered newest-first to protect against duplicate files
        List<GoogleDriveApi.DriveFileMetadata> remoteFiles = driveClient.findAllSyncFiles(accessToken);
        DriveSyncClient.RemoteFileResult primaryResult = null;
        List<String> duplicateFileIds = new ArrayList<>();

        if (remoteFiles != null && !remoteFiles.isEmpty()) {
            GoogleDriveApi.DriveFileMetadata primaryMeta = remoteFiles.get(0);
            if (primaryMeta != null && primaryMeta.id != null) {
                // Fast-path: if there is only one remote file, its headRevisionId matches our last synced revision,
                // and there are no local dirty tasks, skip downloading/parsing JSON altogether.
                if (remoteFiles.size() == 1
                        && primaryMeta.id.equals(cachedFileId)
                        && primaryMeta.headRevisionId != null
                        && !primaryMeta.headRevisionId.isEmpty()
                        && primaryMeta.headRevisionId.equals(cachedRev)
                        && dao.getDirtyTaskCount() == 0) {
                    Log.d(TAG, "Remote headRevisionId unchanged (" + cachedRev + ") and no local dirty tasks; skipping download.");
                    dao.purgeSyncedDeletedTasks(tombstoneCutoff);
                    return false;
                }

                prefs.setDriveFileId(primaryMeta.id);
                primaryResult = driveClient.downloadSyncFile(accessToken, primaryMeta.id);
            }
        }

        // 2. If remote file does not exist yet: initial upload of local tasks
        if (primaryResult == null) {
            prefs.setDriveFileId(null);
            prefs.setLastSyncedHeadRevisionId(null);
            List<Task> localTasks = dao.getAllTasksIncludingDeleted();
            List<Task> tasksToUpload = new ArrayList<>();
            boolean hasDirty = false;
            long maxDirtyUpdatedAt = Long.MIN_VALUE;

            for (Task t : localTasks) {
                ensureUuid(t);
                if (t.isDirty()) {
                    hasDirty = true;
                    if (t.getUpdatedAt() > maxDirtyUpdatedAt) {
                        maxDirtyUpdatedAt = t.getUpdatedAt();
                    }
                }
                if (!t.isDeleted()) {
                    tasksToUpload.add(t);
                }
            }

            DriveSyncPayload initialPayload = TaskSyncMapper.toPayload(tasksToUpload, now);
            GoogleDriveApi.DriveFileMetadata created = driveClient.createSyncFile(accessToken, initialPayload);
            if (created != null) {
                if (created.id != null) {
                    prefs.setDriveFileId(created.id);
                }
                if (created.headRevisionId != null) {
                    prefs.setLastSyncedHeadRevisionId(created.headRevisionId);
                }
            }
            clearDirtyFlagsSafely(hasDirty, maxDirtyUpdatedAt);
            dao.purgeSyncedDeletedTasks(tombstoneCutoff);
            return false;
        }

        // 2b. If duplicate sync files exist (e.g. two devices did first sync simultaneously), merge them
        Map<String, SyncTaskDto> combinedRemoteByUuid = new LinkedHashMap<>();
        if (primaryResult.payload() != null && primaryResult.payload().tasks != null) {
            mergeDtosIntoMap(combinedRemoteByUuid, primaryResult.payload().tasks);
        }

        if (remoteFiles.size() > 1) {
            Log.w(TAG, "Detected " + remoteFiles.size() + " duplicate sync files in appDataFolder; merging.");
            for (int i = 1; i < remoteFiles.size(); i++) {
                GoogleDriveApi.DriveFileMetadata dupMeta = remoteFiles.get(i);
                if (dupMeta == null || dupMeta.id == null || dupMeta.id.equals(primaryResult.metadata().id)) {
                    continue;
                }
                DriveSyncClient.RemoteFileResult dupResult = driveClient.downloadSyncFile(accessToken, dupMeta.id);
                if (dupResult != null && dupResult.payload() != null && dupResult.payload().tasks != null) {
                    mergeDtosIntoMap(combinedRemoteByUuid, dupResult.payload().tasks);
                }
                duplicateFileIds.add(dupMeta.id);
            }
        }

        final List<SyncTaskDto> remoteTasks = new ArrayList<>(combinedRemoteByUuid.values());
        final String remoteFileId = primaryResult.metadata().id;
        final String remoteHeadRevisionId = primaryResult.metadata().headRevisionId;
        final boolean remoteFileUnchangedSinceLastSync = duplicateFileIds.isEmpty()
                && remoteFileId != null
                && remoteFileId.equals(cachedFileId)
                && remoteHeadRevisionId != null
                && !remoteHeadRevisionId.isEmpty()
                && remoteHeadRevisionId.equals(cachedRev);
        prefs.setDriveFileId(remoteFileId);

        final boolean[] flags = new boolean[2]; // [0] = localModifiedFromRemote, [1] = needsUpload
        if (!duplicateFileIds.isEmpty()) {
            flags[1] = true; // Must push merged primary file before deleting duplicates
        }

        // 3. Merge remote tasks with local Room database in a transaction
        db.runInTransaction(() -> {
            List<Task> localList = dao.getAllTasksIncludingDeleted();
            Map<String, Task> localByUuid = new HashMap<>();
            for (Task local : localList) {
                if (local.getSyncUuid() == null || local.getSyncUuid().isEmpty()) {
                    local.setSyncUuid(UUID.randomUUID().toString());
                    local.setDirty(true);
                    dao.update(local);
                }
                localByUuid.put(local.getSyncUuid(), local);
                if (local.isDirty()) {
                    flags[1] = true; // needsUpload
                }
            }

            Set<String> seenRemoteUuids = new HashSet<>();
            for (SyncTaskDto remote : remoteTasks) {
                if (remote == null || remote.syncUuid == null || remote.syncUuid.isEmpty()) {
                    continue;
                }
                seenRemoteUuids.add(remote.syncUuid);
                Task local = localByUuid.get(remote.syncUuid);

                if (local == null) {
                    if (!remote.isDeleted) {
                        Task newEntity = TaskSyncMapper.toNewEntity(remote);
                        newEntity.setDirty(false);
                        long id = dao.insert(newEntity);
                        newEntity.setId((int) id);
                        localByUuid.put(newEntity.getSyncUuid(), newEntity);
                        flags[0] = true; // localModifiedFromRemote
                    }
                } else {
                    boolean remoteConcurrentlyModified = hasConcurrentRemoteModification(
                            remote.updatedAt,
                            remoteFileUnchangedSinceLastSync,
                            lastSyncTime
                    );
                    if (remote.updatedAt > local.getUpdatedAt()) {
                        boolean wasLocalDirty = local.isDirty();
                        boolean wasLocalActive = !local.isDeleted();
                        String localCompleted = local.getCompletedDates();
                        String localExcluded = local.getExcludedDates();

                        TaskSyncMapper.applyToExistingEntity(remote, local);

                        boolean mergedUnionChangedRemote = false;
                        if (wasLocalDirty && wasLocalActive && !remote.isDeleted
                                && TaskConstants.isRecurring(local.getRecurrenceType())
                                && remoteConcurrentlyModified) {
                            mergedUnionChangedRemote = mergeRecurringDateSets(
                                    local,
                                    remote.completedDates,
                                    localCompleted,
                                    remote.excludedDates,
                                    localExcluded
                            );
                        }

                        if (mergedUnionChangedRemote) {
                            local.setUpdatedAt(Math.max(now, remote.updatedAt));
                            local.setDirty(true);
                            flags[1] = true; // push merged union back to Drive
                        } else {
                            local.setDirty(false);
                        }
                        dao.update(local);
                        flags[0] = true; // localModifiedFromRemote
                    } else if (local.getUpdatedAt() > remote.updatedAt) {
                        if (local.isDirty() && !local.isDeleted() && !remote.isDeleted
                                && TaskConstants.isRecurring(local.getRecurrenceType())
                                && remoteConcurrentlyModified) {
                            boolean mergedUnionChangedLocal = mergeRecurringDateSets(
                                    local,
                                    local.getCompletedDates(),
                                    remote.completedDates,
                                    local.getExcludedDates(),
                                    remote.excludedDates
                            );
                            if (mergedUnionChangedLocal) {
                                dao.update(local);
                                flags[0] = true; // localModifiedFromRemote
                            }
                        }
                        flags[1] = true; // needsUpload (local version is newer)
                    } else if (local.isDirty()) {
                        if (!local.isDeleted() && !remote.isDeleted
                                && TaskConstants.isRecurring(local.getRecurrenceType())
                                && remoteConcurrentlyModified) {
                            boolean mergedUnionChangedLocal = mergeRecurringDateSets(
                                    local,
                                    local.getCompletedDates(),
                                    remote.completedDates,
                                    local.getExcludedDates(),
                                    remote.excludedDates
                            );
                            if (mergedUnionChangedLocal) {
                                dao.update(local);
                                flags[0] = true;
                            }
                        }
                        flags[1] = true; // needsUpload
                    }
                }
            }

            for (Task local : localByUuid.values()) {
                if (!seenRemoteUuids.contains(local.getSyncUuid())) {
                    if (!local.isDeleted() || local.isDirty()) {
                        flags[1] = true; // needsUpload
                    }
                }
            }
        });

        boolean localModifiedFromRemote = flags[0];
        boolean needsUpload = flags[1];

        // 4. Push merged state back to Google Drive if local had newer or unuploaded changes
        if (needsUpload) {
            List<Task> mergedTasks = dao.getAllTasksIncludingDeleted();
            List<Task> payloadTasks = new ArrayList<>();
            boolean hasDirty = false;
            long maxDirtyUpdatedAt = Long.MIN_VALUE;

            for (Task t : mergedTasks) {
                if (t.isDirty()) {
                    hasDirty = true;
                    if (t.getUpdatedAt() > maxDirtyUpdatedAt) {
                        maxDirtyUpdatedAt = t.getUpdatedAt();
                    }
                }
                if (!t.isDeleted() || t.getUpdatedAt() >= tombstoneCutoff) {
                    payloadTasks.add(t);
                }
            }

            DriveSyncPayload updatedPayload = TaskSyncMapper.toPayload(payloadTasks, System.currentTimeMillis());
            GoogleDriveApi.DriveFileMetadata updatedMeta = driveClient.updateSyncFile(
                    accessToken,
                    remoteFileId,
                    updatedPayload,
                    remoteHeadRevisionId
            );
            if (updatedMeta != null) {
                if (updatedMeta.id != null) {
                    prefs.setDriveFileId(updatedMeta.id);
                }
                if (updatedMeta.headRevisionId != null) {
                    prefs.setLastSyncedHeadRevisionId(updatedMeta.headRevisionId);
                }
            }
            clearDirtyFlagsSafely(hasDirty, maxDirtyUpdatedAt);

            // Clean up merged duplicate files only after primary update succeeded
            for (String dupId : duplicateFileIds) {
                try {
                    driveClient.deleteSyncFile(accessToken, dupId);
                    Log.i(TAG, "Deleted merged duplicate sync file: " + dupId);
                } catch (Exception e) {
                    Log.w(TAG, "Failed to delete duplicate sync file " + dupId + ": " + e.getMessage());
                }
            }
        } else if (remoteHeadRevisionId != null && !remoteHeadRevisionId.isEmpty()) {
            prefs.setLastSyncedHeadRevisionId(remoteHeadRevisionId);
        }

        // 5. Purge old synced tombstones
        dao.purgeSyncedDeletedTasks(tombstoneCutoff);
        return localModifiedFromRemote;
    }

    private void clearDirtyFlagsSafely(boolean hasDirty, long maxDirtyUpdatedAt) {
        if (hasDirty) {
            dao.clearDirtyFlagsUpTo(maxDirtyUpdatedAt);
        }
    }

    @VisibleForTesting
    static boolean hasConcurrentRemoteModification(
            long remoteUpdatedAt,
            boolean remoteFileUnchangedSinceLastSync,
            long lastSyncTime
    ) {
        if (remoteFileUnchangedSinceLastSync) {
            return false;
        }
        return lastSyncTime <= 0L || remoteUpdatedAt > lastSyncTime;
    }

    /**
     * Merges {@code completedDates} and {@code excludedDates} as a union of base + other.
     * Returns {@code true} if the merged result differs from the base values.
     */
    private boolean mergeRecurringDateSets(
            Task target,
            String baseCompleted,
            String otherCompleted,
            String baseExcluded,
            String otherExcluded) {
        String normBaseCompleted = RecurrenceUtils.normalizeDateCsv(baseCompleted);
        String mergedCompleted = RecurrenceUtils.mergeDateCsvUnion(baseCompleted, otherCompleted);
        String normBaseExcluded = RecurrenceUtils.normalizeDateCsv(baseExcluded);
        String mergedExcluded = RecurrenceUtils.mergeDateCsvUnion(baseExcluded, otherExcluded);

        boolean changed = !Objects.equals(normBaseCompleted, mergedCompleted)
                || !Objects.equals(normBaseExcluded, mergedExcluded);
        if (changed) {
            target.setCompletedDates(mergedCompleted);
            target.setExcludedDates(mergedExcluded);
        }
        return changed;
    }

    private void mergeDtosIntoMap(Map<String, SyncTaskDto> targetMap, List<SyncTaskDto> incoming) {
        for (SyncTaskDto dto : incoming) {
            if (dto == null || dto.syncUuid == null || dto.syncUuid.isEmpty()) {
                continue;
            }
            SyncTaskDto existing = targetMap.get(dto.syncUuid);
            if (existing == null) {
                targetMap.put(dto.syncUuid, dto);
            } else {
                SyncTaskDto winner = dto.updatedAt > existing.updatedAt ? dto : existing;
                SyncTaskDto loser = winner == dto ? existing : dto;
                if (!winner.isDeleted && !loser.isDeleted && !"NONE".equals(winner.recurrenceType)) {
                    winner.completedDates = RecurrenceUtils.mergeDateCsvUnion(winner.completedDates, loser.completedDates);
                    winner.excludedDates = RecurrenceUtils.mergeDateCsvUnion(winner.excludedDates, loser.excludedDates);
                }
                targetMap.put(dto.syncUuid, winner);
            }
        }
    }

    private void ensureUuid(Task task) {
        if (task.getSyncUuid() == null || task.getSyncUuid().isEmpty()) {
            task.setSyncUuid(UUID.randomUUID().toString());
            dao.update(task);
        }
    }
}
