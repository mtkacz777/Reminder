package app.mtkacz.reminder.sync;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.FakeAppDatabase;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemoryTaskDao;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

class SyncEngineTest {

    private FakeAppDatabase db;
    private InMemoryTaskDao dao;
    private PreferencesManager prefs;
    private FakeDriveSyncClient driveClient;
    private AtomicInteger tokenRequests;
    private AtomicBoolean localModifiedCallbackInvoked;
    private SyncEngine syncEngine;

    @BeforeEach
    void setUp() {
        dao = new InMemoryTaskDao();
        db = new FakeAppDatabase(dao);
        InMemorySharedPreferences rawPrefs = new InMemorySharedPreferences();
        prefs = new PreferencesManager(rawPrefs);
        prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
        prefs.setGoogleAccountEmail("user@example.com");

        driveClient = new FakeDriveSyncClient();
        tokenRequests = new AtomicInteger(0);
        localModifiedCallbackInvoked = new AtomicBoolean(false);

        syncEngine = new SyncEngine(
                db,
                prefs,
                () -> {
                    tokenRequests.incrementAndGet();
                    return "fake-access-token";
                },
                driveClient,
                () -> localModifiedCallbackInvoked.set(true)
        );
    }

    @Test
    public void localOnlyMode_doesNotCallTokenProviderOrDriveClient() throws Exception {
        prefs.setSyncMode(PreferencesManager.SYNC_MODE_LOCAL_ONLY);
        prefs.setGoogleAccountEmail(null);

        Task local = new Task("Offline task", "Desc", 1700000000000L, "NONE", 1);
        dao.insert(local);

        syncEngine.synchronize();

        assertEquals(0, tokenRequests.get());
        assertEquals(0, driveClient.findCalls);
        assertEquals(0, driveClient.createCalls);
        assertEquals(0, driveClient.updateCalls);
        assertFalse(localModifiedCallbackInvoked.get());
    }

    @Test
    public void firstSync_emptyAppDataFolder_createsRemoteFileAndClearsDirtyFlags() throws Exception {
        Task t1 = new Task("Buy milk", "2 liters", 1700000000000L, "NONE", 1);
        t1.setUpdatedAt(1000L);
        t1.setDirty(true);
        dao.insert(t1);

        syncEngine.synchronize();

        assertEquals(1, driveClient.createCalls);
        assertEquals(0, driveClient.updateCalls);
        assertEquals("file-1", prefs.getDriveFileId());
        assertNotNull(driveClient.remotePayload);
        assertEquals(1, driveClient.remotePayload.tasks.size());
        assertEquals("Buy milk", driveClient.remotePayload.tasks.get(0).title);
        assertEquals("2 liters", driveClient.remotePayload.tasks.get(0).description);
        assertEquals(0, dao.getDirtyTaskCount());
        assertFalse(localModifiedCallbackInvoked.get());
    }

    @Test
    public void firstSync_localOfflineTasksAndExistingRemoteFile_mergesBothSetsWithoutDataLoss() throws Exception {
        // Local task created before user signed in
        Task localTask = new Task("Local task A", "Created offline", 1700000000000L, "NONE", 1);
        localTask.setSyncUuid("uuid-local-a");
        localTask.setUpdatedAt(2000L);
        localTask.setDirty(true);
        dao.insert(localTask);

        // Existing remote file from a second device
        DriveSyncPayload existingRemote = new DriveSyncPayload();
        Task remoteEntity = new Task("Remote task B", "From device 2", 1700050000000L, "DAILY", 1);
        remoteEntity.setSyncUuid("uuid-remote-b");
        remoteEntity.setUpdatedAt(3000L);
        existingRemote.tasks.add(TaskSyncMapper.toDto(remoteEntity));
        driveClient.seedRemoteFile("remote-file-99", "rev-1", existingRemote);

        syncEngine.synchronize();

        // Both tasks must exist locally and remotely
        List<Task> allLocal = dao.getAllTasks();
        assertEquals(2, allLocal.size());
        assertNotNull(dao.getTaskBySyncUuid("uuid-local-a"));
        assertNotNull(dao.getTaskBySyncUuid("uuid-remote-b"));

        assertEquals(1, driveClient.updateCalls);
        assertEquals(2, driveClient.remotePayload.tasks.size());
        assertEquals(0, dao.getDirtyTaskCount());
        assertTrue(localModifiedCallbackInvoked.get());
    }

    @Test
    public void conflictOnSameSyncUuid_lastWriteWinsAndPreservesLocalDatabaseId() throws Exception {
        // Local task with id = 42, older updatedAt = 1000
        Task localTask = new Task("Old title", "Old desc", 1700000000000L, "NONE", 1);
        localTask.setId(42);
        localTask.setSyncUuid("shared-uuid-1");
        localTask.setUpdatedAt(1000L);
        localTask.setDirty(false);
        dao.insertWithExplicitId(localTask);

        // Remote has newer version of the same syncUuid (updatedAt = 5000)
        DriveSyncPayload remotePayload = new DriveSyncPayload();
        Task remoteUpdated = new Task("Updated title from device 2", "New desc", 1700080000000L, "WEEKLY", 2);
        remoteUpdated.setCompleted(true);
        remoteUpdated.setSyncUuid("shared-uuid-1");
        remoteUpdated.setUpdatedAt(5000L);
        remotePayload.tasks.add(TaskSyncMapper.toDto(remoteUpdated));
        driveClient.seedRemoteFile("file-1", "rev-10", remotePayload);

        syncEngine.synchronize();

        Task afterSync = dao.getTaskBySyncUuid("shared-uuid-1");
        assertNotNull(afterSync);
        // Critical for AlarmHelper PendingIntent requestCode consistency: local id must remain 42
        assertEquals(42, afterSync.getId());
        assertEquals("Updated title from device 2", afterSync.getTitle());
        assertEquals("New desc", afterSync.getDescription());
        assertEquals(5000L, afterSync.getUpdatedAt());
        assertTrue(afterSync.isCompleted());
        assertEquals("WEEKLY", afterSync.getRecurrenceType());
        assertEquals(2, afterSync.getRecurrenceInterval());
        assertFalse(afterSync.isDirty());
        assertTrue(localModifiedCallbackInvoked.get());
    }

    @Test
    public void conflictOnSameSyncUuid_localNewerWinsAndUploadsToDrive() throws Exception {
        Task localTask = new Task("Newer local title", "Local desc", 1700000000000L, "NONE", 1);
        localTask.setId(7);
        localTask.setSyncUuid("shared-uuid-2");
        localTask.setUpdatedAt(9000L);
        localTask.setDirty(true);
        dao.insertWithExplicitId(localTask);

        DriveSyncPayload remotePayload = new DriveSyncPayload();
        Task remoteOlder = new Task("Older remote title", "Remote desc", 1700000000000L, "NONE", 1);
        remoteOlder.setSyncUuid("shared-uuid-2");
        remoteOlder.setUpdatedAt(4000L);
        remotePayload.tasks.add(TaskSyncMapper.toDto(remoteOlder));
        driveClient.seedRemoteFile("file-1", "rev-1", remotePayload);

        syncEngine.synchronize();

        Task afterSync = dao.getTaskBySyncUuid("shared-uuid-2");
        assertEquals(7, afterSync.getId());
        assertEquals("Newer local title", afterSync.getTitle());
        assertEquals(1, driveClient.updateCalls);
        assertEquals("Newer local title", driveClient.remotePayload.tasks.get(0).title);
        assertEquals(9000L, driveClient.remotePayload.tasks.get(0).updatedAt);
        assertFalse(localModifiedCallbackInvoked.get());
    }

    @Test
    public void softDeleteFromRemote_marksLocalTaskDeletedAndHidesFromUiQueries() throws Exception {
        long now = System.currentTimeMillis();
        Task localTask = new Task("Task to be deleted remotely", "Desc", now + 3600_000L, "NONE", 1);
        localTask.setId(15);
        localTask.setSyncUuid("uuid-delete-me");
        localTask.setUpdatedAt(now - 10_000L);
        localTask.setDirty(false);
        dao.insertWithExplicitId(localTask);

        DriveSyncPayload remotePayload = new DriveSyncPayload();
        SyncTaskDto tombstone = TaskSyncMapper.toDto(localTask);
        tombstone.isDeleted = true;
        tombstone.updatedAt = now;
        remotePayload.tasks.add(tombstone);
        driveClient.seedRemoteFile("file-1", "rev-2", remotePayload);

        syncEngine.synchronize();

        // Active UI query must exclude the soft-deleted task
        assertTrue(dao.getAllTasks().isEmpty());
        // Full table still holds the tombstone with preserved local id
        Task storedTombstone = dao.getTaskBySyncUuid("uuid-delete-me");
        assertNotNull(storedTombstone);
        assertEquals(15, storedTombstone.getId());
        assertTrue(storedTombstone.isDeleted());
        assertTrue(localModifiedCallbackInvoked.get());
    }

    @Test
    public void concurrentEditDuringUpload_preservesDirtyFlagForNewerEdit() throws Exception {
        Task uploadedTask = new Task("Task 1", "Initial", 1700000000000L, "NONE", 1);
        uploadedTask.setSyncUuid("uuid-1");
        uploadedTask.setUpdatedAt(2000L);
        uploadedTask.setDirty(true);
        dao.insert(uploadedTask);

        DriveSyncPayload existingRemote = new DriveSyncPayload();
        driveClient.seedRemoteFile("file-1", "rev-1", existingRemote);

        // Simulate user adding/editing a task while the HTTP upload is in flight
        driveClient.onBeforeUpdate = () -> {
            Task concurrentEdit = new Task("Concurrent task", "Added during upload", 1700010000000L, "NONE", 1);
            concurrentEdit.setSyncUuid("uuid-concurrent");
            concurrentEdit.setUpdatedAt(5000L);
            concurrentEdit.setDirty(true);
            dao.insert(concurrentEdit);
        };

        syncEngine.synchronize();

        assertFalse(dao.getTaskBySyncUuid("uuid-1").isDirty());
        assertTrue(dao.getTaskBySyncUuid("uuid-concurrent").isDirty());
        assertEquals(1, dao.getDirtyTaskCount());
    }

    @Test
    public void recurringConflictOffline_mergesCompletedAndExcludedDatesUnion() throws Exception {
        // Local device modified recurring task offline: completed day1, excluded day3
        Task localTask = new Task("Daily standup", "Desc", 1700000000000L, "DAILY", 1);
        localTask.setId(21);
        localTask.setSyncUuid("uuid-rec-1");
        localTask.setCompletedDates("2023-11-14");
        localTask.setExcludedDates("2023-11-16");
        localTask.setUpdatedAt(3000L);
        localTask.setDirty(true);
        dao.insertWithExplicitId(localTask);

        // Remote device has a newer edit: completed day2, excluded day4
        DriveSyncPayload remotePayload = new DriveSyncPayload();
        Task remoteTask = new Task("Daily standup (renamed)", "Desc", 1700000000000L, "DAILY", 1);
        remoteTask.setSyncUuid("uuid-rec-1");
        remoteTask.setCompletedDates("2023-11-15");
        remoteTask.setExcludedDates("2023-11-17");
        remoteTask.setUpdatedAt(4000L);
        remotePayload.tasks.add(TaskSyncMapper.toDto(remoteTask));
        driveClient.seedRemoteFile("file-1", "rev-1", remotePayload);

        syncEngine.synchronize();

        Task mergedLocal = dao.getTaskBySyncUuid("uuid-rec-1");
        assertNotNull(mergedLocal);
        assertEquals(21, mergedLocal.getId());
        assertEquals("Daily standup (renamed)", mergedLocal.getTitle());
        assertEquals("2023-11-14,2023-11-15", mergedLocal.getCompletedDates());
        assertEquals("2023-11-16,2023-11-17", mergedLocal.getExcludedDates());

        // Merged union must also be pushed back to Drive
        assertEquals(1, driveClient.updateCalls);
        SyncTaskDto uploadedDto = driveClient.remotePayload.tasks.get(0);
        assertEquals("2023-11-14,2023-11-15", uploadedDto.completedDates);
        assertEquals("2023-11-16,2023-11-17", uploadedDto.excludedDates);
        assertEquals(0, dao.getDirtyTaskCount());
    }

    @Test
    public void recurringConflictOffline_mergesLegacyMillisAndIsoDatesWithoutDuplicates() throws Exception {
        long day1LegacyMs = app.mtkacz.reminder.util.RecurrenceUtils.getStartOfDayMillis(
                java.time.LocalDate.of(2023, 11, 14));
        long day2LegacyMs = app.mtkacz.reminder.util.RecurrenceUtils.getStartOfDayMillis(
                java.time.LocalDate.of(2023, 11, 15));
        long day3LegacyMs = app.mtkacz.reminder.util.RecurrenceUtils.getStartOfDayMillis(
                java.time.LocalDate.of(2023, 11, 16));

        // Local device offline: completed day1(legacy) + day2(legacy), excluded day3(legacy)
        Task localTask = new Task("Daily standup", "Desc", day1LegacyMs, "DAILY", 1);
        localTask.setId(22);
        localTask.setSyncUuid("uuid-rec-mixed");
        localTask.setCompletedDates(day1LegacyMs + "," + day2LegacyMs);
        localTask.setExcludedDates(String.valueOf(day3LegacyMs));
        localTask.setUpdatedAt(3000L);
        localTask.setDirty(true);
        dao.insertWithExplicitId(localTask);

        // Remote device (newer): completed day1(ISO) + day3(ISO), excluded day3(ISO) + day4(ISO)
        DriveSyncPayload remotePayload = new DriveSyncPayload();
        Task remoteTask = new Task("Daily standup (remote)", "Desc", day1LegacyMs, "DAILY", 1);
        remoteTask.setSyncUuid("uuid-rec-mixed");
        remoteTask.setCompletedDates("2023-11-14,2023-11-16");
        remoteTask.setExcludedDates("2023-11-16,2023-11-17");
        remoteTask.setUpdatedAt(4000L);
        remotePayload.tasks.add(TaskSyncMapper.toDto(remoteTask));
        driveClient.seedRemoteFile("file-1", "rev-1", remotePayload);

        syncEngine.synchronize();

        Task mergedLocal = dao.getTaskBySyncUuid("uuid-rec-mixed");
        assertNotNull(mergedLocal);
        assertEquals("2023-11-14,2023-11-15,2023-11-16", mergedLocal.getCompletedDates());
        assertEquals("2023-11-16,2023-11-17", mergedLocal.getExcludedDates());

        SyncTaskDto uploadedDto = driveClient.remotePayload.tasks.get(0);
        assertEquals("2023-11-14,2023-11-15,2023-11-16", uploadedDto.completedDates);
        assertEquals("2023-11-16,2023-11-17", uploadedDto.excludedDates);
    }

    @Test
    public void duplicateRemoteFiles_mergesAllTasksIntoPrimaryAndDeletesDuplicates() throws Exception {
        DriveSyncPayload primaryPayload = new DriveSyncPayload();
        Task fromDeviceA = new Task("From A", "", 1700000000000L, "NONE", 1);
        fromDeviceA.setSyncUuid("uuid-a");
        fromDeviceA.setUpdatedAt(5000L);
        primaryPayload.tasks.add(TaskSyncMapper.toDto(fromDeviceA));

        DriveSyncPayload duplicatePayload = new DriveSyncPayload();
        Task fromDeviceB = new Task("From B", "", 1700010000000L, "NONE", 1);
        fromDeviceB.setSyncUuid("uuid-b");
        fromDeviceB.setUpdatedAt(4000L);
        duplicatePayload.tasks.add(TaskSyncMapper.toDto(fromDeviceB));

        driveClient.seedRemoteFile("file-primary", "rev-2", primaryPayload);
        driveClient.addDuplicateRemoteFile("file-duplicate", "rev-1", duplicatePayload);

        syncEngine.synchronize();

        assertEquals(2, dao.getAllTasks().size());
        assertNotNull(dao.getTaskBySyncUuid("uuid-a"));
        assertNotNull(dao.getTaskBySyncUuid("uuid-b"));
        assertEquals("file-primary", prefs.getDriveFileId());
        assertEquals(1, driveClient.updateCalls);
        assertEquals(2, driveClient.remotePayload.tasks.size());
        assertEquals(1, driveClient.deletedFileIds.size());
        assertEquals("file-duplicate", driveClient.deletedFileIds.get(0));
    }

    @Test
    public void http401OnFirstAttempt_clearsStaleTokenAndRetriesSuccessfully() throws Exception {
        final List<String> clearedTokens = new ArrayList<>();
        final AtomicInteger calls = new AtomicInteger(0);

        SyncEngine engineWith401 = new SyncEngine(
                db,
                prefs,
                new SyncEngine.TokenProvider() {
                    @Override
                    public String getAccessToken() {
                        return calls.incrementAndGet() == 1 ? "stale-token" : "fresh-token";
                    }

                    @Override
                    public void clearAccessToken(String token) {
                        clearedTokens.add(token);
                    }
                },
                driveClient,
                () -> localModifiedCallbackInvoked.set(true)
        );

        driveClient.rejectTokenWith401 = "stale-token";

        Task t1 = new Task("After 401 refresh", "", 1700000000000L, "NONE", 1);
        t1.setUpdatedAt(1000L);
        t1.setDirty(true);
        dao.insert(t1);

        engineWith401.synchronize();

        assertEquals(1, clearedTokens.size());
        assertEquals("stale-token", clearedTokens.get(0));
        assertEquals(2, calls.get());
        assertEquals(1, driveClient.createCalls);
        assertEquals(0, dao.getDirtyTaskCount());
    }

    @Test
    public void unchangedRevisionAndNoDirtyTasks_skipsDownloadAndUpload() throws Exception {
        DriveSyncPayload remotePayload = new DriveSyncPayload();
        Task remoteTask = new Task("Synced task", "Desc", 1700000000000L, "NONE", 1);
        remoteTask.setSyncUuid("uuid-synced-1");
        remoteTask.setUpdatedAt(5000L);
        remotePayload.tasks.add(TaskSyncMapper.toDto(remoteTask));
        driveClient.seedRemoteFile("file-1", "rev-42", remotePayload);

        // First sync downloads and caches headRevisionId = "rev-42"
        syncEngine.synchronize();
        assertEquals(1, driveClient.downloadCalls);
        assertEquals("rev-42", prefs.getLastSyncedHeadRevisionId());
        assertEquals(0, dao.getDirtyTaskCount());

        // Second sync with unchanged revision and 0 dirty tasks must skip download & upload
        syncEngine.synchronize();
        assertEquals(1, driveClient.downloadCalls);
        assertEquals(0, driveClient.updateCalls);
    }

    @Test
    public void unchangedRevisionWithLocalDirtyTask_downloadsMergesAndUploads() throws Exception {
        DriveSyncPayload remotePayload = new DriveSyncPayload();
        Task remoteTask = new Task("Synced task", "Desc", 1700000000000L, "NONE", 1);
        remoteTask.setSyncUuid("uuid-synced-2");
        remoteTask.setUpdatedAt(5000L);
        remotePayload.tasks.add(TaskSyncMapper.toDto(remoteTask));
        driveClient.seedRemoteFile("file-1", "rev-42", remotePayload);

        // First sync establishes cached revision
        syncEngine.synchronize();
        assertEquals(1, driveClient.downloadCalls);
        assertEquals("rev-42", prefs.getLastSyncedHeadRevisionId());

        // Now user edits the task locally
        Task local = dao.getTaskBySyncUuid("uuid-synced-2");
        assertNotNull(local);
        local.setTitle("Edited locally");
        local.setUpdatedAt(8000L);
        local.setDirty(true);
        dao.update(local);

        // Second sync MUST NOT skip even though remote headRevisionId is still "rev-42"
        syncEngine.synchronize();
        assertEquals(2, driveClient.downloadCalls);
        assertEquals(1, driveClient.updateCalls);
        assertEquals("Edited locally", driveClient.remotePayload.tasks.get(0).title);
        assertEquals("rev-2", prefs.getLastSyncedHeadRevisionId());
        assertEquals(0, dao.getDirtyTaskCount());
    }

    @ParameterizedTest(name = "remoteUpdatedAt={0}, unchangedFile={1}, lastSync={2} -> {3}")
    @CsvSource({
            "5000, true, 1000, false",
            "5000, true, 0, false",
            "5000, false, 0, true",
            "5000, false, 5000, false",
            "4000, false, 5000, false",
            "6000, false, 5000, true"
    })
    void hasConcurrentRemoteModification_detectsOnlyRealRemoteUpdates(
            long remoteUpdatedAt,
            boolean remoteFileUnchangedSinceLastSync,
            long lastSyncTime,
            boolean expected
    ) {
        assertEquals(
                expected,
                SyncEngine.hasConcurrentRemoteModification(
                        remoteUpdatedAt,
                        remoteFileUnchangedSinceLastSync,
                        lastSyncTime
                )
        );
    }

    @Test
    void unmarkingCompletedRecurringOccurrence_persistsActiveStateAfterSync() throws Exception {
        LocalDate targetDay = LocalDate.of(2026, 12, 13);
        long startMillis = RecurrenceUtils.getStartOfDayMillis(targetDay);
        long initialUpdatedAt = System.currentTimeMillis() - 60_000L;

        DriveSyncPayload remotePayload = new DriveSyncPayload();
        Task remoteCompleted = new Task("Daily habit", "Desc", startMillis, TaskConstants.RECURRENCE_DAILY, 1);
        remoteCompleted.setSyncUuid("uuid-unmark-1");
        remoteCompleted.setCompletedDates("2026-12-13");
        remoteCompleted.setUpdatedAt(initialUpdatedAt);
        remotePayload.tasks.add(TaskSyncMapper.toDto(remoteCompleted));
        driveClient.seedRemoteFile("file-1", "rev-1", remotePayload);

        // Sync #1 pulls completed recurring task and caches rev-1
        syncEngine.synchronize();
        Task syncedLocal = dao.getTaskBySyncUuid("uuid-unmark-1");
        assertNotNull(syncedLocal);
        assertTrue(RecurrenceUtils.isOccurrenceCompleted(syncedLocal, targetDay));

        // Reset callback flag and simulate user unchecking the occurrence on this device
        localModifiedCallbackInvoked.set(false);
        syncedLocal.setCompletedDates(RecurrenceUtils.removeDateFromCsv(syncedLocal.getCompletedDates(), startMillis));
        syncedLocal.setUpdatedAt(Math.max(System.currentTimeMillis(), prefs.getLastSyncTime() + 1_000L));
        syncedLocal.setDirty(true);
        dao.update(syncedLocal);

        // Sync #2 runs with remote file still at rev-1 (unchanged remotely)
        syncEngine.synchronize();

        Task afterSecondSync = dao.getTaskBySyncUuid("uuid-unmark-1");
        assertNotNull(afterSecondSync);
        SyncTaskDto uploadedDto = driveClient.remotePayload.tasks.get(0);
        assertAll(
                () -> assertEquals("", afterSecondSync.getCompletedDates()),
                () -> assertFalse(RecurrenceUtils.isOccurrenceCompleted(afterSecondSync, targetDay)),
                () -> assertEquals("", uploadedDto.completedDates),
                () -> assertFalse(localModifiedCallbackInvoked.get()),
                () -> assertEquals(0, dao.getDirtyTaskCount()),
                () -> assertEquals(1, driveClient.updateCalls)
        );
    }

    @Test
    void unmarkingCompletedRecurringOccurrence_whenAnotherTaskChangedRemotely_doesNotResurrectCompletion()
            throws Exception {
        LocalDate targetDay = LocalDate.of(2026, 12, 13);
        long startMillis = RecurrenceUtils.getStartOfDayMillis(targetDay);
        long initialUpdatedAt = System.currentTimeMillis() - 60_000L;

        DriveSyncPayload payload1 = new DriveSyncPayload();
        Task remoteA = new Task("Task A", "", startMillis, TaskConstants.RECURRENCE_DAILY, 1);
        remoteA.setSyncUuid("uuid-task-a");
        remoteA.setCompletedDates("2026-12-13");
        remoteA.setUpdatedAt(initialUpdatedAt);

        Task remoteB = new Task("Task B", "", startMillis, TaskConstants.RECURRENCE_NONE, 1);
        remoteB.setSyncUuid("uuid-task-b");
        remoteB.setUpdatedAt(initialUpdatedAt);

        payload1.tasks.add(TaskSyncMapper.toDto(remoteA));
        payload1.tasks.add(TaskSyncMapper.toDto(remoteB));
        driveClient.seedRemoteFile("file-1", "rev-1", payload1);

        // Sync #1 pulls both tasks at rev-1
        syncEngine.synchronize();
        long afterSync1Time = prefs.getLastSyncTime();

        // Device 2 edits ONLY Task B and uploads rev-2; Task A keeps old updatedAt <= afterSync1Time
        DriveSyncPayload payload2 = new DriveSyncPayload();
        Task remoteAUnchanged = new Task("Task A", "", startMillis, TaskConstants.RECURRENCE_DAILY, 1);
        remoteAUnchanged.setSyncUuid("uuid-task-a");
        remoteAUnchanged.setCompletedDates("2026-12-13");
        remoteAUnchanged.setUpdatedAt(initialUpdatedAt);

        Task remoteBEdited = new Task("Task B edited remotely", "", startMillis, TaskConstants.RECURRENCE_NONE, 1);
        remoteBEdited.setSyncUuid("uuid-task-b");
        remoteBEdited.setUpdatedAt(afterSync1Time + 2_000L);

        payload2.tasks.add(TaskSyncMapper.toDto(remoteAUnchanged));
        payload2.tasks.add(TaskSyncMapper.toDto(remoteBEdited));
        driveClient.seedRemoteFile("file-1", "rev-2", payload2);

        // Locally user marks Task A as active (uncompleted)
        Task localA = dao.getTaskBySyncUuid("uuid-task-a");
        assertNotNull(localA);
        localA.setCompletedDates("");
        localA.setUpdatedAt(afterSync1Time + 3_000L);
        localA.setDirty(true);
        dao.update(localA);

        syncEngine.synchronize();

        Task afterA = dao.getTaskBySyncUuid("uuid-task-a");
        Task afterB = dao.getTaskBySyncUuid("uuid-task-b");
        assertNotNull(afterA);
        assertNotNull(afterB);

        SyncTaskDto uploadedA = driveClient.remotePayload.tasks.stream()
                .filter(dto -> "uuid-task-a".equals(dto.syncUuid))
                .findFirst()
                .orElseThrow();

        assertAll(
                () -> assertEquals("", afterA.getCompletedDates()),
                () -> assertFalse(RecurrenceUtils.isOccurrenceCompleted(afterA, targetDay)),
                () -> assertEquals("", uploadedA.completedDates),
                () -> assertEquals("Task B edited remotely", afterB.getTitle()),
                () -> assertEquals(0, dao.getDirtyTaskCount())
        );
    }

    @Test
    void recurringConflictAfterPriorSync_mergesUnionWhenRemoteAlsoModifiedSameTask() throws Exception {
        LocalDate day1 = LocalDate.of(2026, 12, 13);
        long startMillis = RecurrenceUtils.getStartOfDayMillis(day1);
        long initialUpdatedAt = System.currentTimeMillis() - 60_000L;

        DriveSyncPayload payload1 = new DriveSyncPayload();
        Task baseRemote = new Task("Habit", "", startMillis, TaskConstants.RECURRENCE_DAILY, 1);
        baseRemote.setSyncUuid("uuid-true-conflict");
        baseRemote.setCompletedDates("");
        baseRemote.setUpdatedAt(initialUpdatedAt);
        payload1.tasks.add(TaskSyncMapper.toDto(baseRemote));
        driveClient.seedRemoteFile("file-1", "rev-1", payload1);

        // Sync #1 establishes baseline
        syncEngine.synchronize();
        long afterSync1Time = prefs.getLastSyncTime();

        // Both devices modify the SAME task concurrently after Sync #1
        DriveSyncPayload payload2 = new DriveSyncPayload();
        Task remoteEdited = new Task("Habit", "", startMillis, TaskConstants.RECURRENCE_DAILY, 1);
        remoteEdited.setSyncUuid("uuid-true-conflict");
        remoteEdited.setCompletedDates("2026-12-13");
        remoteEdited.setUpdatedAt(afterSync1Time + 2_000L);
        payload2.tasks.add(TaskSyncMapper.toDto(remoteEdited));
        driveClient.seedRemoteFile("file-1", "rev-2", payload2);

        Task localEdited = dao.getTaskBySyncUuid("uuid-true-conflict");
        assertNotNull(localEdited);
        localEdited.setCompletedDates("2026-12-14");
        localEdited.setUpdatedAt(afterSync1Time + 3_000L);
        localEdited.setDirty(true);
        dao.update(localEdited);

        syncEngine.synchronize();

        Task merged = dao.getTaskBySyncUuid("uuid-true-conflict");
        assertNotNull(merged);
        SyncTaskDto uploaded = driveClient.remotePayload.tasks.get(0);
        assertAll(
                () -> assertEquals("2026-12-13,2026-12-14", merged.getCompletedDates()),
                () -> assertEquals("2026-12-13,2026-12-14", uploaded.completedDates),
                () -> assertEquals(0, dao.getDirtyTaskCount())
        );
    }

    // --- Fakes for unit testing ---

    private static class FakeDriveSyncClient extends DriveSyncClient {
        String remoteFileId;
        String remoteHeadRevisionId;
        DriveSyncPayload remotePayload;
        final List<GoogleDriveApi.DriveFileMetadata> extraDuplicateMetas = new ArrayList<>();
        final Map<String, DriveSyncPayload> extraDuplicatePayloads = new HashMap<>();
        final List<String> deletedFileIds = new ArrayList<>();
        Runnable onBeforeUpdate;
        String rejectTokenWith401;
        int findCalls = 0;
        int downloadCalls = 0;
        int createCalls = 0;
        int updateCalls = 0;

        void seedRemoteFile(String fileId, String revisionId, DriveSyncPayload payload) {
            this.remoteFileId = fileId;
            this.remoteHeadRevisionId = revisionId;
            this.remotePayload = payload;
        }

        void addDuplicateRemoteFile(String fileId, String revisionId, DriveSyncPayload payload) {
            GoogleDriveApi.DriveFileMetadata meta = new GoogleDriveApi.DriveFileMetadata();
            meta.id = fileId;
            meta.headRevisionId = revisionId;
            extraDuplicateMetas.add(meta);
            extraDuplicatePayloads.put(fileId, payload);
        }

        private void checkToken(String accessToken) throws AuthRequiredException {
            if (rejectTokenWith401 != null && rejectTokenWith401.equals(accessToken)) {
                throw new AuthRequiredException(401, "Simulated 401 for stale token");
            }
        }

        @Override
        public List<GoogleDriveApi.DriveFileMetadata> findAllSyncFiles(String accessToken)
                throws AuthRequiredException {
            checkToken(accessToken);
            findCalls++;
            List<GoogleDriveApi.DriveFileMetadata> list = new ArrayList<>();
            if (remoteFileId != null) {
                GoogleDriveApi.DriveFileMetadata meta = new GoogleDriveApi.DriveFileMetadata();
                meta.id = remoteFileId;
                meta.headRevisionId = remoteHeadRevisionId;
                list.add(meta);
            }
            list.addAll(extraDuplicateMetas);
            return list;
        }

        @Override
        public GoogleDriveApi.DriveFileMetadata findSyncFile(String accessToken)
                throws AuthRequiredException {
            List<GoogleDriveApi.DriveFileMetadata> all = findAllSyncFiles(accessToken);
            return all.isEmpty() ? null : all.get(0);
        }

        @Override
        public RemoteFileResult downloadSyncFile(String accessToken, String fileId)
                throws AuthRequiredException {
            checkToken(accessToken);
            downloadCalls++;
            if (remoteFileId != null && remoteFileId.equals(fileId)) {
                GoogleDriveApi.DriveFileMetadata meta = new GoogleDriveApi.DriveFileMetadata();
                meta.id = remoteFileId;
                meta.headRevisionId = remoteHeadRevisionId;
                return new RemoteFileResult(meta, remotePayload);
            }
            if (extraDuplicatePayloads.containsKey(fileId)) {
                GoogleDriveApi.DriveFileMetadata meta = new GoogleDriveApi.DriveFileMetadata();
                meta.id = fileId;
                meta.headRevisionId = "dup-rev";
                return new RemoteFileResult(meta, extraDuplicatePayloads.get(fileId));
            }
            return null;
        }

        @Override
        public GoogleDriveApi.DriveFileMetadata createSyncFile(String accessToken, DriveSyncPayload payload)
                throws AuthRequiredException {
            checkToken(accessToken);
            createCalls++;
            remoteFileId = "file-1";
            remoteHeadRevisionId = "rev-1";
            remotePayload = payload;
            GoogleDriveApi.DriveFileMetadata meta = new GoogleDriveApi.DriveFileMetadata();
            meta.id = remoteFileId;
            meta.headRevisionId = remoteHeadRevisionId;
            return meta;
        }

        @Override
        public GoogleDriveApi.DriveFileMetadata updateSyncFile(
                String accessToken,
                String fileId,
                DriveSyncPayload payload,
                String expectedHeadRevisionId) throws IOException, AuthRequiredException {
            checkToken(accessToken);
            if (onBeforeUpdate != null) {
                onBeforeUpdate.run();
            }
            updateCalls++;
            if (expectedHeadRevisionId != null
                    && remoteHeadRevisionId != null
                    && !expectedHeadRevisionId.equals(remoteHeadRevisionId)) {
                throw new RevisionConflictException("Revision mismatch");
            }
            remotePayload = payload;
            remoteHeadRevisionId = "rev-" + (updateCalls + 1);
            GoogleDriveApi.DriveFileMetadata meta = new GoogleDriveApi.DriveFileMetadata();
            meta.id = fileId;
            meta.headRevisionId = remoteHeadRevisionId;
            return meta;
        }

        @Override
        public void deleteSyncFile(String accessToken, String fileId) throws AuthRequiredException {
            checkToken(accessToken);
            deletedFileIds.add(fileId);
            extraDuplicateMetas.removeIf(m -> fileId.equals(m.id));
            extraDuplicatePayloads.remove(fileId);
        }
    }
}
