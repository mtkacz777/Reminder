package app.mtkacz.reminder.sync;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import app.mtkacz.reminder.data.Task;

/**
 * Stateless mapper converting between local Room {@link Task} entities and cloud JSON DTOs
 * ({@link SyncTaskDto} / {@link DriveSyncPayload}) without leaking local Room primary keys to the cloud.
 */
public class TaskSyncMapper {

    /**
     * Maps a local {@link Task} entity to its wire representation {@link SyncTaskDto}, normalizing
     * nullable enum-like strings and ensuring a non-empty {@code syncUuid}.
     */
    public static SyncTaskDto toDto(Task task) {
        SyncTaskDto dto = new SyncTaskDto();
        dto.syncUuid = (task.getSyncUuid() != null && !task.getSyncUuid().isEmpty())
                ? task.getSyncUuid()
                : UUID.randomUUID().toString();
        dto.updatedAt = task.getUpdatedAt();
        dto.isDeleted = task.isDeleted();
        dto.title = task.getTitle();
        dto.description = task.getDescription();
        dto.dateTime = task.getDateTime();
        dto.isCompleted = task.isCompleted();
        dto.recurrenceType = task.getRecurrenceType() != null ? task.getRecurrenceType() : "NONE";
        dto.recurrenceInterval = Math.max(1, task.getRecurrenceInterval());
        dto.recurrenceDays = task.getRecurrenceDays();
        dto.excludedDates = task.getExcludedDates();
        dto.completedDates = task.getCompletedDates();
        dto.endType = task.getEndType() != null ? task.getEndType() : "FOREVER";
        dto.endDate = task.getEndDate();
        dto.endOccurrences = task.getEndOccurrences();
        dto.backgroundColor = task.getBackgroundColor();
        dto.reminderType = task.getReminderType() != null ? task.getReminderType() : "NONE";
        dto.reminderInterval = task.getReminderInterval();
        dto.reminderUnit = task.getReminderUnit() != null ? task.getReminderUnit() : "DAYS";
        return dto;
    }

    /**
     * Creates a new clean ({@code isDirty = false}) Room {@link Task} entity from a remote {@link SyncTaskDto}.
     */
    public static Task toNewEntity(SyncTaskDto dto) {
        String title = dto.title != null ? dto.title : "";
        String recurrenceType = dto.recurrenceType != null ? dto.recurrenceType : "NONE";
        int recurrenceInterval = Math.max(1, dto.recurrenceInterval);
        Task task = new Task(title, dto.description, dto.dateTime, recurrenceType, recurrenceInterval);
        applyToExistingEntity(dto, task);
        return task;
    }

    /**
     * Copies all domain and sync fields from {@code dto} into {@code target} while preserving
     * {@code target.getId()} so that local Room IDs and AlarmHelper PendingIntent requestCodes remain intact.
     */
    public static void applyToExistingEntity(SyncTaskDto dto, Task target) {
        int preservedId = target.getId();
        target.setSyncUuid((dto.syncUuid != null && !dto.syncUuid.isEmpty())
                ? dto.syncUuid
                : UUID.randomUUID().toString());
        target.setUpdatedAt(dto.updatedAt);
        target.setDeleted(dto.isDeleted);
        target.setDirty(false);
        target.setTitle(dto.title != null ? dto.title : "");
        target.setDescription(dto.description);
        target.setDateTime(dto.dateTime);
        target.setCompleted(dto.isCompleted);
        target.setRecurrenceType(dto.recurrenceType != null ? dto.recurrenceType : "NONE");
        target.setRecurrenceInterval(Math.max(1, dto.recurrenceInterval));
        target.setRecurrenceDays(dto.recurrenceDays);
        target.setExcludedDates(dto.excludedDates);
        target.setCompletedDates(dto.completedDates);
        target.setEndType(dto.endType != null ? dto.endType : "FOREVER");
        target.setEndDate(dto.endDate);
        target.setEndOccurrences(dto.endOccurrences);
        target.setBackgroundColor(dto.backgroundColor);
        target.setReminderType(dto.reminderType != null ? dto.reminderType : "NONE");
        target.setReminderInterval(dto.reminderInterval);
        target.setReminderUnit(dto.reminderUnit != null ? dto.reminderUnit : "DAYS");
        target.setId(preservedId);
    }

    /**
     * Wraps a full list of local tasks (including soft-deleted tombstones) into a versioned
     * {@link DriveSyncPayload} stamped with {@code exportedAtMillis}.
     */
    public static DriveSyncPayload toPayload(List<Task> tasks, long exportedAtMillis) {
        List<SyncTaskDto> dtos = new ArrayList<>();
        if (tasks != null) {
            for (Task t : tasks) {
                dtos.add(toDto(t));
            }
        }
        return new DriveSyncPayload(exportedAtMillis, dtos);
    }
}
