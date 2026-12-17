package app.mtkacz.reminder.data;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Room entity representing a single one-time or recurring reminder task in the {@code tasks} table.
 *
 * <p>Stores core task attributes (title, description, timestamp, completion state, card color),
 * recurrence rules ({@link TaskConstants.RecurrenceType}, interval, weekday mask, end conditions,
 * per-occurrence completed/excluded ISO dates), early reminder offsets, and Google Drive synchronization
 * metadata ({@code syncUuid}, {@code updatedAt}, soft-delete {@code isDeleted}, and {@code isDirty}).
 *
 * <p>Note: The auto-generated local {@link #getId()} serves as the {@code PendingIntent} request code in
 * {@link app.mtkacz.reminder.util.AlarmHelper} and must be preserved across cloud sync merges, while
 * {@link #getSyncUuid()} identifies the task across devices.
 */
@Entity(tableName = "tasks", indices = {@Index(value = {"syncUuid"})})
public class Task {
    @PrimaryKey(autoGenerate = true)
    private int id;
    
    private String title;
    private String description;
    private long dateTime; // Timestamp
    private boolean isCompleted;
    
    // Recurrence fields
    private String recurrenceType; // NONE, DAILY, WEEKLY, MONTHLY, YEARLY
    private int recurrenceInterval; // e.g., every X days
    private String recurrenceDays; // e.g., "2,3,4" for Mon,Tue,Wed (RecurrenceUtils.DAY_MONDAY = 2)
    private String excludedDates; // Comma-separated ISO dates (YYYY-MM-DD); legacy epoch millis accepted on read
    private String completedDates; // Comma-separated ISO dates (YYYY-MM-DD); legacy epoch millis accepted on read
    
    private String endType; // FOREVER, UNTIL_DATE, AFTER_OCCURRENCES
    private long endDate; // Timestamp for UNTIL_DATE
    private int endOccurrences; // Number for AFTER_OCCURRENCES
    private int backgroundColor; // Color int

    // Reminder fields
    private String reminderType; // NONE, DAY_BEFORE, WEEK_BEFORE, CUSTOM
    private int reminderInterval; // for CUSTOM
    private String reminderUnit; // DAYS, WEEKS for CUSTOM

    // Sync fields
    private String syncUuid;
    private long updatedAt;
    private boolean isDeleted;
    private boolean isDirty;

    /**
     * Creates a new active, dirty {@link Task} initialized with a random {@code syncUuid},
     * current {@code updatedAt} timestamp, and {@link TaskConstants#END_FOREVER} end policy.
     *
     * @param title              task title displayed in lists and notifications
     * @param description        optional task notes/details
     * @param dateTime           base start timestamp in epoch milliseconds
     * @param recurrenceType     recurrence mode from {@link TaskConstants.RecurrenceType}
     * @param recurrenceInterval step interval between occurrences (e.g., every {@code N} days/weeks)
     */
    public Task(String title, String description, long dateTime, String recurrenceType, int recurrenceInterval) {
        this.title = title;
        this.description = description;
        this.dateTime = dateTime;
        this.isCompleted = false;
        this.recurrenceType = recurrenceType;
        this.recurrenceInterval = recurrenceInterval;
        this.endType = TaskConstants.END_FOREVER;
        this.backgroundColor = 0; // Default: no specific color (transparent/surface)
        this.syncUuid = UUID.randomUUID().toString();
        this.updatedAt = System.currentTimeMillis();
        this.isDeleted = false;
        this.isDirty = true;
    }

    // Getters and Setters
    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public long getDateTime() { return dateTime; }
    public void setDateTime(long dateTime) { this.dateTime = dateTime; }
    public boolean isCompleted() { return isCompleted; }
    public void setCompleted(boolean completed) { isCompleted = completed; }
    public String getRecurrenceType() { return recurrenceType; }
    public void setRecurrenceType(String recurrenceType) { this.recurrenceType = recurrenceType; }
    public int getRecurrenceInterval() { return recurrenceInterval; }
    public void setRecurrenceInterval(int recurrenceInterval) { this.recurrenceInterval = recurrenceInterval; }
    public String getRecurrenceDays() { return recurrenceDays; }
    public void setRecurrenceDays(String recurrenceDays) { this.recurrenceDays = recurrenceDays; }
    public String getExcludedDates() { return excludedDates; }
    public void setExcludedDates(String excludedDates) { this.excludedDates = excludedDates; }
    public String getCompletedDates() { return completedDates; }
    public void setCompletedDates(String completedDates) { this.completedDates = completedDates; }
    public String getEndType() { return endType; }
    public void setEndType(String endType) { this.endType = endType; }
    public long getEndDate() { return endDate; }
    public void setEndDate(long endDate) { this.endDate = endDate; }
    public int getEndOccurrences() { return endOccurrences; }
    public void setEndOccurrences(int endOccurrences) { this.endOccurrences = endOccurrences; }
    public int getBackgroundColor() { return backgroundColor; }
    public void setBackgroundColor(int backgroundColor) { this.backgroundColor = backgroundColor; }

    public String getReminderType() { return reminderType; }
    public void setReminderType(String reminderType) { this.reminderType = reminderType; }
    public int getReminderInterval() { return reminderInterval; }
    public void setReminderInterval(int reminderInterval) { this.reminderInterval = reminderInterval; }
    public String getReminderUnit() { return reminderUnit; }
    public void setReminderUnit(String reminderUnit) { this.reminderUnit = reminderUnit; }

    public String getSyncUuid() { return syncUuid; }
    public void setSyncUuid(String syncUuid) { this.syncUuid = syncUuid; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public boolean isDeleted() { return isDeleted; }
    public void setDeleted(boolean deleted) { isDeleted = deleted; }
    public boolean isDirty() { return isDirty; }
    public void setDirty(boolean dirty) { isDirty = dirty; }

    /**
     * Projects this recurring task onto a specific occurrence date (given in epoch milliseconds)
     * in the system default time zone, preserving the original local time-of-day and resolving
     * per-occurrence completion status from {@link #getCompletedDates()}.
     *
     * @param targetDateMillis epoch milliseconds identifying the target calendar day
     * @return a detached {@link Task} instance representing the occurrence on that date
     */
    @NonNull
    public Task createOccurrence(long targetDateMillis) {
        return createOccurrence(RecurrenceUtils.toLocalDate(targetDateMillis), ZoneId.systemDefault());
    }

    /**
     * Projects this recurring task onto {@code targetDate} in the system default time zone.
     *
     * @param targetDate calendar date of the occurrence
     * @return a detached {@link Task} instance representing the occurrence on {@code targetDate}
     */
    @NonNull
    public Task createOccurrence(@NonNull LocalDate targetDate) {
        return createOccurrence(targetDate, ZoneId.systemDefault());
    }

    @VisibleForTesting
    @NonNull
    public Task createOccurrence(@NonNull LocalDate targetDate, @NonNull ZoneId zoneId) {
        ZonedDateTime sourceZdt = Instant.ofEpochMilli(this.dateTime).atZone(zoneId);
        LocalTime targetTime = sourceZdt.toLocalTime().truncatedTo(ChronoUnit.MINUTES);
        boolean isDone = RecurrenceUtils.isOccurrenceCompleted(this, targetDate, zoneId);
        return createOccurrence(targetDate, targetTime, zoneId, isDone);
    }

    /**
     * Creates a projected occurrence instance with pre-resolved time-of-day and completion state,
     * preserving the parent task's {@code id} and {@code syncUuid}.
     *
     * @param targetDate calendar date of the occurrence
     * @param targetTime wall-clock time of the occurrence
     * @param zoneId     time zone used to compute the occurrence epoch timestamp
     * @param isDone     whether this specific occurrence is marked completed
     * @return a detached {@link Task} instance for UI display or occurrence actions
     */
    @NonNull
    public Task createOccurrence(
            @NonNull LocalDate targetDate,
            @NonNull LocalTime targetTime,
            @NonNull ZoneId zoneId,
            boolean isDone
    ) {
        long occurrenceMillis = ZonedDateTime.of(targetDate, targetTime, zoneId).toInstant().toEpochMilli();

        Task copy = new Task(
                this.title,
                this.description,
                occurrenceMillis,
                this.recurrenceType,
                this.recurrenceInterval
        );
        copy.setId(this.id);
        copy.setCompleted(isDone);
        copy.setRecurrenceDays(this.recurrenceDays);
        copy.setExcludedDates(this.excludedDates);
        copy.setCompletedDates(this.completedDates);
        copy.setEndType(this.endType);
        copy.setEndDate(this.endDate);
        copy.setEndOccurrences(this.endOccurrences);
        copy.setBackgroundColor(this.backgroundColor);

        copy.setReminderType(this.reminderType);
        copy.setReminderInterval(this.reminderInterval);
        copy.setReminderUnit(this.reminderUnit);

        copy.setSyncUuid(this.syncUuid);
        copy.setUpdatedAt(this.updatedAt);
        copy.setDeleted(this.isDeleted);
        copy.setDirty(this.isDirty);

        return copy;
    }

    /**
     * Creates a deep field-for-field copy of this task for safe undo snapshots and thread-safe handoffs.
     */
    @NonNull
    public Task copy() {
        Task copy = new Task(
                this.title,
                this.description,
                this.dateTime,
                this.recurrenceType,
                this.recurrenceInterval
        );
        copy.setId(this.id);
        copy.setCompleted(this.isCompleted);
        copy.setRecurrenceDays(this.recurrenceDays);
        copy.setExcludedDates(this.excludedDates);
        copy.setCompletedDates(this.completedDates);
        copy.setEndType(this.endType);
        copy.setEndDate(this.endDate);
        copy.setEndOccurrences(this.endOccurrences);
        copy.setBackgroundColor(this.backgroundColor);

        copy.setReminderType(this.reminderType);
        copy.setReminderInterval(this.reminderInterval);
        copy.setReminderUnit(this.reminderUnit);

        copy.setSyncUuid(this.syncUuid);
        copy.setUpdatedAt(this.updatedAt);
        copy.setDeleted(this.isDeleted);
        copy.setDirty(this.isDirty);
        return copy;
    }
}