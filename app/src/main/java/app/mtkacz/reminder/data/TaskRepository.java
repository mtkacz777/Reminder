package app.mtkacz.reminder.data;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.BufferedReader;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import app.mtkacz.reminder.sync.SyncScheduler;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Central repository mediating all application-level {@link Task} queries and mutations.
 *
 * <p>Guarantees data and synchronization consistency across the entire app by coordinating:
 * <ul>
 *     <li>Room persistence via {@link TaskDao} and {@link AppDatabase#databaseExecutor},</li>
 *     <li>Monotonic {@code updatedAt} timestamps, {@code syncUuid} generation, and {@code isDirty} tracking,</li>
 *     <li>Mode-aware deletion (hard delete in {@code LOCAL_ONLY} mode vs. {@code isDeleted} tombstones
 *     in {@code GOOGLE_DRIVE} mode) and single-step undo snapshots ({@link DeleteUndoSnapshot}),</li>
 *     <li>Exact/fallback notification scheduling via {@link AlarmHelper},</li>
 *     <li>Debounced background cloud sync triggers via {@link SyncScheduler},</li>
 *     <li>CSV export and deduplicated CSV import via {@link CsvTaskSerializer}.</li>
 * </ul>
 *
 * <p>Note: Synchronous ({@code *Sync}) methods perform blocking Room queries and must be invoked
 * off the main thread (typically on {@link AppDatabase#databaseExecutor}).
 */
public class TaskRepository {

    /**
     * Immutable snapshot capturing a deleted task or excluded recurring occurrence so it can be
     * restored via {@link #restoreDeletedTask(DeleteUndoSnapshot, Runnable)}.
     *
     * @param taskSnapshot             deep copy of the task state prior to deletion/exclusion
     * @param deletedWholeTask         {@code true} if the entire task/series was deleted; {@code false} if a single occurrence was excluded
     * @param excludedOccurrenceMillis epoch milliseconds of the excluded occurrence when {@code deletedWholeTask} is {@code false}
     */
    public record DeleteUndoSnapshot(
            @NonNull Task taskSnapshot,
            boolean deletedWholeTask,
            long excludedOccurrenceMillis
    ) {
    }

    private static final AtomicLong DATA_VERSION = new AtomicLong(1L);
    private static final AtomicReference<DeleteUndoSnapshot> PENDING_DELETE_UNDO = new AtomicReference<>();

    public static void setPendingDeleteUndo(@Nullable DeleteUndoSnapshot snapshot) {
        PENDING_DELETE_UNDO.set(snapshot);
    }

    @Nullable
    public static DeleteUndoSnapshot consumePendingDeleteUndo() {
        return PENDING_DELETE_UNDO.getAndSet(null);
    }

    public static long getDataVersion() {
        return DATA_VERSION.get();
    }

    public static void markDataChanged() {
        DATA_VERSION.incrementAndGet();
    }

    @VisibleForTesting
    record ImportDeduplicationKey(
            @Nullable String title,
            long dateTime,
            @NonNull String description,
            @Nullable String recurrenceType
    ) {
        @NonNull
        static ImportDeduplicationKey of(@NonNull Task task) {
            String desc = task.getDescription() != null ? task.getDescription() : "";
            return new ImportDeduplicationKey(
                    task.getTitle(),
                    task.getDateTime(),
                    desc,
                    task.getRecurrenceType()
            );
        }
    }

    /**
     * Snapshot pairing one-time tasks within a queried date range with all active recurring tasks
     * so calendar views can expand recurring occurrences in memory.
     */
    public record RangeTasksSnapshot(
            @NonNull List<Task> oneTimeTasks,
            @NonNull List<Task> recurringTasks
    ) {
    }

    /**
     * Abstraction over system alarm registration allowing pure JVM unit testing of repository mutations.
     */
    public interface AlarmScheduler {
        void schedule(@NonNull Task task);

        void cancel(@NonNull Task task);
    }

    private final AppDatabase db;
    private final TaskDao dao;
    private final PreferencesManager prefs;
    private final AlarmScheduler alarmScheduler;
    private final Runnable autoSyncTrigger;

    public TaskRepository(@NonNull Context context) {
        final Context appContext = context.getApplicationContext();
        this.db = AppDatabase.getInstance(appContext);
        this.dao = this.db.taskDao();
        this.prefs = new PreferencesManager(appContext);
        this.alarmScheduler = new AlarmScheduler() {
            @Override
            public void schedule(@NonNull Task task) {
                AlarmHelper.scheduleNotification(appContext, task);
            }

            @Override
            public void cancel(@NonNull Task task) {
                AlarmHelper.cancelNotification(appContext, task);
            }
        };
        this.autoSyncTrigger = () -> SyncScheduler.scheduleDebouncedSync(appContext);
    }

    @VisibleForTesting
    public TaskRepository(
            @NonNull AppDatabase db,
            @NonNull PreferencesManager prefs,
            @NonNull AlarmScheduler alarmScheduler,
            @NonNull Runnable autoSyncTrigger
    ) {
        this.db = db;
        this.dao = db.taskDao();
        this.prefs = prefs;
        this.alarmScheduler = alarmScheduler;
        this.autoSyncTrigger = autoSyncTrigger;
    }

    @Nullable
    public Task getTaskByIdSync(int id) {
        return dao.getTaskById(id);
    }

    public List<Task> getAllTasksSync() {
        return dao.getAllTasks();
    }

    @NonNull
    public RangeTasksSnapshot getTasksForRangeSync(long startMillis, long endMillis) {
        return new RangeTasksSnapshot(
                dao.getOneTimeTasksForDay(startMillis, endMillis),
                dao.getRecurringTasks()
        );
    }

    /**
     * Checks whether the given active task list contains any uncompleted one-time task or
     * recurring occurrence within the 60 days preceding {@code referenceDayMillis}.
     */
    public static boolean hasOverdueUncompletedTasks(@NonNull List<Task> tasks, long referenceDayMillis) {
        LocalDate today = RecurrenceUtils.toLocalDate(referenceDayMillis);
        long todayStartMillis = RecurrenceUtils.getStartOfDayMillis(today);
        for (Task t : tasks) {
            if (t.getDateTime() < todayStartMillis) {
                if (!TaskConstants.isRecurring(t.getRecurrenceType())) {
                    if (!t.isCompleted()) {
                        return true;
                    }
                } else {
                    for (int i = 1; i <= 60; i++) {
                        LocalDate checkDate = today.minusDays(i);
                        if (RecurrenceUtils.isTaskOccurringOn(t, checkDate)
                                && !RecurrenceUtils.isOccurrenceCompleted(t, checkDate)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    public void markPastTasksAsCompleted(@Nullable Runnable onComplete) {
        AppDatabase.databaseExecutor.execute(() -> {
            markPastTasksAsCompletedSync(System.currentTimeMillis());
            if (onComplete != null) {
                onComplete.run();
            }
        });
    }

    /**
     * Marks all uncompleted one-time tasks and recurring occurrences prior to the day of
     * {@code referenceDayMillis} as completed within a single Room transaction, updating alarms
     * and triggering auto-sync if any rows changed.
     *
     * @param referenceDayMillis epoch milliseconds representing "today"
     * @return number of tasks modified
     */
    public int markPastTasksAsCompletedSync(long referenceDayMillis) {
        final LocalDate today = RecurrenceUtils.toLocalDate(referenceDayMillis);
        final long todayStartMillis = RecurrenceUtils.getStartOfDayMillis(today);
        final long now = System.currentTimeMillis();
        final List<Task> completedOneTimeTasks = new ArrayList<>();
        final List<Task> updatedRecurringTasks = new ArrayList<>();
        final int[] updatedCount = {0};

        db.runInTransaction(() -> {
            List<Task> allTasks = dao.getAllTasks();
            for (Task t : allTasks) {
                if (t.getDateTime() >= todayStartMillis) {
                    continue;
                }
                if (!TaskConstants.isRecurring(t.getRecurrenceType())) {
                    if (!t.isCompleted()) {
                        t.setCompleted(true);
                        t.setUpdatedAt(Math.max(now, t.getUpdatedAt() + 1L));
                        t.setDirty(true);
                        dao.update(t);
                        completedOneTimeTasks.add(t);
                        updatedCount[0]++;
                    }
                } else {
                    String completedDates = t.getCompletedDates();
                    boolean changed = false;

                    LocalDate checkDate = RecurrenceUtils.toLocalDate(t.getDateTime());
                    while (checkDate.isBefore(today)) {
                        if (RecurrenceUtils.isTaskOccurringOn(t, checkDate)
                                && !RecurrenceUtils.isOccurrenceCompleted(t, checkDate)) {
                            completedDates = RecurrenceUtils.addDateToCsv(completedDates, checkDate);
                            t.setCompletedDates(completedDates);
                            changed = true;
                        }
                        checkDate = checkDate.plusDays(1);
                    }

                    if (changed) {
                        t.setUpdatedAt(Math.max(now, t.getUpdatedAt() + 1L));
                        t.setDirty(true);
                        dao.update(t);
                        updatedRecurringTasks.add(t);
                        updatedCount[0]++;
                    }
                }
            }
        });

        for (Task t : completedOneTimeTasks) {
            alarmScheduler.cancel(t);
        }
        for (Task t : updatedRecurringTasks) {
            alarmScheduler.schedule(t);
        }
        if (updatedCount[0] > 0) {
            markDataChanged();
            triggerAutoSyncIfNeeded();
        }
        return updatedCount[0];
    }

    public void cleanupAfterAccountDisconnect(boolean deleteLocalTasks, @Nullable Runnable onComplete) {
        AppDatabase.databaseExecutor.execute(() -> {
            cleanupAfterAccountDisconnectSync(deleteLocalTasks);
            if (onComplete != null) {
                onComplete.run();
            }
        });
    }

    public void cleanupAfterAccountDisconnectSync(boolean deleteLocalTasks) {
        if (deleteLocalTasks) {
            List<Task> allTasks = dao.getAllTasks();
            for (Task t : allTasks) {
                alarmScheduler.cancel(t);
            }
            dao.deleteAll();
            markDataChanged();
        } else {
            dao.purgeAllDeletedTasks();
        }
    }

    @NonNull
    public String exportTasksToCsvSync() {
        return CsvTaskSerializer.serialize(dao.getAllTasks());
    }

    @NonNull
    public int[] importTasksFromCsvSync(@NonNull BufferedReader reader, boolean replaceExisting)
            throws IOException {
        return importTasksSync(CsvTaskSerializer.parse(reader), replaceExisting);
    }

    /**
     * Inserts a new task, assigning a {@code syncUuid} if missing, marking it dirty, scheduling
     * its alarm, and triggering debounced auto-sync when Google Drive mode is active.
     */
    public void insertTaskSync(@NonNull Task task) {
        if (task.getSyncUuid() == null || task.getSyncUuid().isEmpty()) {
            task.setSyncUuid(UUID.randomUUID().toString());
        }
        task.setUpdatedAt(System.currentTimeMillis());
        task.setDeleted(false);
        task.setDirty(true);

        long id = dao.insert(task);
        task.setId((int) id);

        markDataChanged();
        alarmScheduler.schedule(task);
        triggerAutoSyncIfNeeded();
    }

    @VisibleForTesting
    static long nextUpdatedAt(long previousUpdatedAt) {
        return Math.max(System.currentTimeMillis(), previousUpdatedAt + 1L);
    }

    /**
     * Updates an existing task with a strictly monotonic {@code updatedAt} timestamp, marks it
     * dirty, reschedules its alarm, and triggers debounced auto-sync if enabled.
     */
    public void updateTaskSync(@NonNull Task task) {
        if (task.getSyncUuid() == null || task.getSyncUuid().isEmpty()) {
            task.setSyncUuid(UUID.randomUUID().toString());
        }
        task.setUpdatedAt(nextUpdatedAt(task.getUpdatedAt()));
        task.setDirty(true);

        dao.update(task);
        markDataChanged();
        alarmScheduler.schedule(task);
        triggerAutoSyncIfNeeded();
    }

    /**
     * Deletes a task and cancels its scheduled alarms. Performs a soft-delete ({@code isDeleted = true},
     * {@code isDirty = true}) when {@code GOOGLE_DRIVE} sync mode is enabled, or permanently removes
     * the row from Room in {@code LOCAL_ONLY} mode.
     */
    public void deleteTaskSync(@NonNull Task task) {
        alarmScheduler.cancel(task);
        Task dbTask = dao.getTaskById(task.getId());
        Task target = dbTask != null ? dbTask : task;

        if (prefs.isGoogleDriveMode()) {
            if (target.getSyncUuid() == null || target.getSyncUuid().isEmpty()) {
                target.setSyncUuid(UUID.randomUUID().toString());
            }
            target.setDeleted(true);
            target.setDirty(true);
            target.setUpdatedAt(nextUpdatedAt(target.getUpdatedAt()));
            dao.update(target);
            markDataChanged();
            triggerAutoSyncIfNeeded();
        } else {
            dao.delete(target);
            markDataChanged();
        }
    }

    public void excludeOccurrenceSync(int taskId, long occurrenceMillis) {
        Task dbTask = dao.getTaskById(taskId);
        if (dbTask != null) {
            dbTask.setExcludedDates(RecurrenceUtils.addDateToCsv(dbTask.getExcludedDates(), occurrenceMillis));
            dbTask.setUpdatedAt(nextUpdatedAt(dbTask.getUpdatedAt()));
            dbTask.setDirty(true);
            dao.update(dbTask);
            markDataChanged();
            alarmScheduler.schedule(dbTask);
            triggerAutoSyncIfNeeded();
        }
    }

    public void deleteTaskByIdWithUndo(
            int taskId,
            @Nullable Consumer<DeleteUndoSnapshot> onComplete
    ) {
        AppDatabase.databaseExecutor.execute(() -> {
            DeleteUndoSnapshot snapshot = deleteTaskByIdWithUndoSync(taskId);
            if (onComplete != null) {
                onComplete.accept(snapshot);
            }
        });
    }

    @Nullable
    public DeleteUndoSnapshot deleteTaskByIdWithUndoSync(int taskId) {
        Task dbTask = dao.getTaskById(taskId);
        if (dbTask == null) {
            return null;
        }
        Task snapshot = dbTask.copy();
        deleteTaskSync(dbTask);
        return new DeleteUndoSnapshot(snapshot, true, 0L);
    }

    public void excludeOccurrenceWithUndo(
            int taskId,
            long occurrenceMillis,
            @Nullable Consumer<DeleteUndoSnapshot> onComplete
    ) {
        AppDatabase.databaseExecutor.execute(() -> {
            DeleteUndoSnapshot snapshot = excludeOccurrenceWithUndoSync(taskId, occurrenceMillis);
            if (onComplete != null) {
                onComplete.accept(snapshot);
            }
        });
    }

    @Nullable
    public DeleteUndoSnapshot excludeOccurrenceWithUndoSync(int taskId, long occurrenceMillis) {
        Task dbTask = dao.getTaskById(taskId);
        if (dbTask == null) {
            return null;
        }
        Task snapshot = dbTask.copy();
        excludeOccurrenceSync(taskId, occurrenceMillis);
        return new DeleteUndoSnapshot(snapshot, false, occurrenceMillis);
    }

    public void restoreDeletedTask(@NonNull DeleteUndoSnapshot snapshot, @Nullable Runnable onComplete) {
        AppDatabase.databaseExecutor.execute(() -> {
            restoreDeletedTaskSync(snapshot);
            if (onComplete != null) {
                onComplete.run();
            }
        });
    }

    /**
     * Restores a previously deleted task or re-includes an excluded recurring occurrence from
     * {@code snapshot}, rescheduling alarms and marking the record dirty for cloud sync.
     *
     * @param snapshot undo snapshot captured prior to deletion
     * @return {@code true} if the task or occurrence was restored; {@code false} if no longer applicable
     */
    public boolean restoreDeletedTaskSync(@NonNull DeleteUndoSnapshot snapshot) {
        Task captured = snapshot.taskSnapshot();
        if (snapshot.deletedWholeTask()) {
            String uuid = captured.getSyncUuid();
            Task existing = (uuid != null && !uuid.isEmpty()) ? dao.getTaskBySyncUuid(uuid) : null;
            if (existing != null) {
                if (!existing.isDeleted()) {
                    return false;
                }
                existing.setDeleted(false);
                existing.setDirty(true);
                existing.setUpdatedAt(nextUpdatedAt(Math.max(existing.getUpdatedAt(), captured.getUpdatedAt())));
                dao.update(existing);
                markDataChanged();
                alarmScheduler.schedule(existing);
                triggerAutoSyncIfNeeded();
                return true;
            }

            Task restored = captured.copy();
            restored.setId(0);
            if (restored.getSyncUuid() == null || restored.getSyncUuid().isEmpty()) {
                restored.setSyncUuid(UUID.randomUUID().toString());
            }
            restored.setDeleted(false);
            restored.setDirty(true);
            restored.setUpdatedAt(nextUpdatedAt(restored.getUpdatedAt()));
            long newId = dao.insert(restored);
            restored.setId((int) newId);
            markDataChanged();
            alarmScheduler.schedule(restored);
            triggerAutoSyncIfNeeded();
            return true;
        }

        Task dbTask = dao.getTaskById(captured.getId());
        if (dbTask == null) {
            return false;
        }
        String updatedExcluded = RecurrenceUtils.removeDateFromCsv(
                dbTask.getExcludedDates(), snapshot.excludedOccurrenceMillis());
        if (Objects.equals(updatedExcluded, dbTask.getExcludedDates())) {
            return false;
        }
        dbTask.setExcludedDates(updatedExcluded);
        dbTask.setUpdatedAt(nextUpdatedAt(dbTask.getUpdatedAt()));
        dbTask.setDirty(true);
        dao.update(dbTask);
        markDataChanged();
        alarmScheduler.schedule(dbTask);
        triggerAutoSyncIfNeeded();
        return true;
    }

    public void toggleTaskCompletion(@NonNull Task task, boolean isCompleted, @Nullable Runnable onComplete) {
        AppDatabase.databaseExecutor.execute(() -> {
            toggleTaskCompletionSync(task, isCompleted);
            if (onComplete != null) {
                onComplete.run();
            }
        });
    }

    /**
     * Toggles completion for a one-time task or adds/removes the occurrence date in
     * {@code completedDates} for a recurring task, updating alarms and triggering auto-sync.
     */
    public void toggleTaskCompletionSync(@NonNull Task task, boolean isCompleted) {
        toggleTaskCompletionInternalSync(task, isCompleted);
        triggerAutoSyncIfNeeded();
    }

    public void toggleTaskCompletionInternalSync(@NonNull Task task, boolean isCompleted) {
        if (!TaskConstants.isRecurring(task.getRecurrenceType())) {
            Task existing = dao.getTaskById(task.getId());
            Task target = existing != null ? existing : task;
            long updatedAt = nextUpdatedAt(target.getUpdatedAt());
            target.setCompleted(isCompleted);
            target.setUpdatedAt(updatedAt);
            target.setDirty(true);
            dao.update(target);
            markDataChanged();
            task.setCompleted(isCompleted);
            task.setUpdatedAt(updatedAt);
            if (isCompleted) {
                alarmScheduler.cancel(target);
            } else {
                alarmScheduler.schedule(target);
            }
        } else {
            Task original = dao.getTaskById(task.getId());
            if (original != null) {
                String updated = isCompleted
                        ? RecurrenceUtils.addDateToCsv(original.getCompletedDates(), task.getDateTime())
                        : RecurrenceUtils.removeDateFromCsv(original.getCompletedDates(), task.getDateTime());
                original.setCompletedDates(updated);
                original.setUpdatedAt(nextUpdatedAt(original.getUpdatedAt()));
                original.setDirty(true);
                dao.update(original);
                markDataChanged();
                alarmScheduler.schedule(original);
            }
        }
    }

    /**
     * Imports parsed tasks into Room within a transaction, optionally replacing existing tasks
     * (using soft-delete tombstones in Google Drive mode so remote replicas also reflect the replacement)
     * and deduplicating identical entries by title, timestamp, description, and recurrence type.
     *
     * @param parsedTasks     tasks parsed from CSV
     * @param replaceExisting {@code true} to replace current tasks; {@code false} to merge
     * @return two-element array {@code [importedCount, skippedDuplicateCount]}
     */
    public int[] importTasksSync(@NonNull List<Task> parsedTasks, boolean replaceExisting) {
        List<Task> insertedTasks = new ArrayList<>();
        final int[] counts = new int[2]; // [0] = imported, [1] = skipped
        final long now = System.currentTimeMillis();
        final boolean googleMode = prefs.isGoogleDriveMode();

        db.runInTransaction(() -> {
            List<Task> existingTasks = dao.getAllTasks();
            if (replaceExisting) {
                for (Task et : existingTasks) {
                    alarmScheduler.cancel(et);
                }
                if (googleMode) {
                    for (Task et : existingTasks) {
                        if (et.getSyncUuid() == null || et.getSyncUuid().isEmpty()) {
                            et.setSyncUuid(UUID.randomUUID().toString());
                        }
                        et.setDeleted(true);
                        et.setDirty(true);
                        et.setUpdatedAt(now);
                        dao.update(et);
                    }
                } else {
                    dao.deleteAll();
                }
                existingTasks = new ArrayList<>();
            }

            Set<ImportDeduplicationKey> existingKeys = new HashSet<>(Math.max(16, existingTasks.size() * 2));
            for (Task et : existingTasks) {
                existingKeys.add(ImportDeduplicationKey.of(et));
            }

            for (Task t : parsedTasks) {
                if (existingKeys.add(ImportDeduplicationKey.of(t))) {
                    if (t.getSyncUuid() == null || t.getSyncUuid().isEmpty()) {
                        t.setSyncUuid(UUID.randomUUID().toString());
                    }
                    t.setUpdatedAt(now);
                    t.setDeleted(false);
                    t.setDirty(true);
                    long id = dao.insert(t);
                    t.setId((int) id);
                    insertedTasks.add(t);
                    counts[0]++;
                } else {
                    counts[1]++;
                }
            }
        });

        for (Task t : insertedTasks) {
            alarmScheduler.schedule(t);
        }

        if (counts[0] > 0 || replaceExisting) {
            markDataChanged();
            triggerAutoSyncIfNeeded();
        }
        return counts;
    }

    public void notifyTasksMutated() {
        triggerAutoSyncIfNeeded();
    }

    private void triggerAutoSyncIfNeeded() {
        if (prefs.isGoogleDriveMode() && prefs.isAutoSyncEnabled()) {
            autoSyncTrigger.run();
        }
    }
}
