package app.mtkacz.reminder.data;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import java.util.List;

/**
 * Room Data Access Object providing SQL operations for the {@code tasks} table.
 *
 * <p>Includes active-only queries (filtering {@code isDeleted = 0}) for UI presentation and alarm
 * scheduling, as well as tombstone-aware queries and dirty-flag management used by
 * {@link app.mtkacz.reminder.sync.SyncEngine} during Google Drive synchronization.
 *
 * <p>Direct mutations outside {@link app.mtkacz.reminder.sync.SyncEngine} should go through
 * {@link TaskRepository} to keep sync metadata and system alarms consistent.
 */
@Dao
public interface TaskDao {
    /** Inserts a new task row and returns its generated primary key. */
    @Insert
    long insert(Task task);

    /** Updates an existing task row matched by primary key. */
    @Update
    void update(Task task);

    /** Permanently deletes a task row from Room (used in {@code LOCAL_ONLY} mode). */
    @Delete
    void delete(Task task);

    /** Permanently deletes all rows from the {@code tasks} table. */
    @Query("DELETE FROM tasks")
    void deleteAll();

    /** Returns all active (non-deleted) tasks ordered chronologically by {@code dateTime}. */
    @Query("SELECT * FROM tasks WHERE isDeleted = 0 ORDER BY dateTime ASC")
    List<Task> getAllTasks();

    /**
     * Returns active one-time ({@code recurrenceType = 'NONE'}) tasks whose timestamp falls
     * inclusively between {@code startOfDay} and {@code endOfDay}.
     */
    @Query("SELECT * FROM tasks WHERE isDeleted = 0 AND dateTime >= :startOfDay AND dateTime <= :endOfDay AND recurrenceType = 'NONE' ORDER BY dateTime ASC")
    List<Task> getOneTimeTasksForDay(long startOfDay, long endOfDay);

    /** Returns all active recurring tasks ({@code recurrenceType != 'NONE'}). */
    @Query("SELECT * FROM tasks WHERE isDeleted = 0 AND recurrenceType != 'NONE'")
    List<Task> getRecurringTasks();

    /** Returns the active task with the given local {@code id}, or {@code null} if missing or soft-deleted. */
    @Query("SELECT * FROM tasks WHERE id = :id AND isDeleted = 0")
    Task getTaskById(int id);

    /** Returns all task rows including soft-deleted tombstones for cloud sync merging. */
    @Query("SELECT * FROM tasks")
    List<Task> getAllTasksIncludingDeleted();

    /** Looks up a task (active or soft-deleted) by its cross-device {@code syncUuid}. */
    @Query("SELECT * FROM tasks WHERE syncUuid = :syncUuid LIMIT 1")
    Task getTaskBySyncUuid(String syncUuid);

    /** Returns the number of local rows carrying unsynced modifications ({@code isDirty = 1}). */
    @Query("SELECT COUNT(*) FROM tasks WHERE isDirty = 1")
    int getDirtyTaskCount();

    /**
     * Clears {@code isDirty} on rows whose {@code updatedAt} is older than or equal to
     * {@code snapshotMillis}, preserving dirty flags on rows modified concurrently during upload.
     */
    @Query("UPDATE tasks SET isDirty = 0 WHERE isDirty = 1 AND updatedAt <= :snapshotMillis")
    void clearDirtyFlagsUpTo(long snapshotMillis);

    /** Permanently purges clean soft-deleted tombstones older than {@code olderThanMillis}. */
    @Query("DELETE FROM tasks WHERE isDeleted = 1 AND isDirty = 0 AND updatedAt < :olderThanMillis")
    void purgeSyncedDeletedTasks(long olderThanMillis);

    /** Permanently removes all soft-deleted rows when disconnecting a Google Drive account. */
    @Query("DELETE FROM tasks WHERE isDeleted = 1")
    void purgeAllDeletedTasks();
}