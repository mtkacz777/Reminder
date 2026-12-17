package app.mtkacz.reminder.sync;

import com.google.gson.annotations.SerializedName;

/**
 * Gson data transfer object representing a single task record (active or soft-deleted tombstone)
 * inside {@link DriveSyncPayload}. Excludes local Room primary keys ({@code id}) and local-only
 * {@code isDirty} flags.
 */
public class SyncTaskDto {
    @SerializedName("syncUuid")
    public String syncUuid;

    @SerializedName("updatedAt")
    public long updatedAt;

    @SerializedName("isDeleted")
    public boolean isDeleted;

    @SerializedName("title")
    public String title;

    @SerializedName("description")
    public String description;

    @SerializedName("dateTime")
    public long dateTime;

    @SerializedName("isCompleted")
    public boolean isCompleted;

    @SerializedName("recurrenceType")
    public String recurrenceType;

    @SerializedName("recurrenceInterval")
    public int recurrenceInterval;

    @SerializedName("recurrenceDays")
    public String recurrenceDays;

    @SerializedName("excludedDates")
    public String excludedDates;

    @SerializedName("completedDates")
    public String completedDates;

    @SerializedName("endType")
    public String endType;

    @SerializedName("endDate")
    public long endDate;

    @SerializedName("endOccurrences")
    public int endOccurrences;

    @SerializedName("backgroundColor")
    public int backgroundColor;

    @SerializedName("reminderType")
    public String reminderType;

    @SerializedName("reminderInterval")
    public int reminderInterval;

    @SerializedName("reminderUnit")
    public String reminderUnit;

    public SyncTaskDto() {
    }
}
