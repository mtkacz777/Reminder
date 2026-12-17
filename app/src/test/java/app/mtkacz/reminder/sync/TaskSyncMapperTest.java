package app.mtkacz.reminder.sync;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;

class TaskSyncMapperTest {

    @Nested
    class EntityToDtoTests {

        @Test
        void toDto_copiesAllDomainAndSyncFieldsAccurately() {
            Task task = new Task("Dentist", "Annual checkup", 1_760_000_000_000L,
                    TaskConstants.RECURRENCE_MONTHLY, 3);
            task.setId(42);
            task.setSyncUuid("fixed-uuid-42");
            task.setUpdatedAt(1_760_000_555_000L);
            task.setDeleted(true);
            task.setCompleted(true);
            task.setRecurrenceDays("2,4,6");
            task.setExcludedDates("2026-05-10");
            task.setCompletedDates("2026-04-10");
            task.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            task.setEndDate(1_770_000_000_000L);
            task.setEndOccurrences(12);
            task.setBackgroundColor(0xFF1E88E5);
            task.setReminderType(TaskConstants.REMINDER_CUSTOM);
            task.setReminderInterval(2);
            task.setReminderUnit(TaskConstants.UNIT_WEEKS);

            SyncTaskDto dto = TaskSyncMapper.toDto(task);

            assertAll(
                    () -> assertEquals("fixed-uuid-42", dto.syncUuid),
                    () -> assertEquals(1_760_000_555_000L, dto.updatedAt),
                    () -> assertTrue(dto.isDeleted),
                    () -> assertEquals("Dentist", dto.title),
                    () -> assertEquals("Annual checkup", dto.description),
                    () -> assertEquals(1_760_000_000_000L, dto.dateTime),
                    () -> assertTrue(dto.isCompleted),
                    () -> assertEquals(TaskConstants.RECURRENCE_MONTHLY, dto.recurrenceType),
                    () -> assertEquals(3, dto.recurrenceInterval),
                    () -> assertEquals("2,4,6", dto.recurrenceDays),
                    () -> assertEquals("2026-05-10", dto.excludedDates),
                    () -> assertEquals("2026-04-10", dto.completedDates),
                    () -> assertEquals(TaskConstants.END_AFTER_OCCURRENCES, dto.endType),
                    () -> assertEquals(1_770_000_000_000L, dto.endDate),
                    () -> assertEquals(12, dto.endOccurrences),
                    () -> assertEquals(0xFF1E88E5, dto.backgroundColor),
                    () -> assertEquals(TaskConstants.REMINDER_CUSTOM, dto.reminderType),
                    () -> assertEquals(2, dto.reminderInterval),
                    () -> assertEquals(TaskConstants.UNIT_WEEKS, dto.reminderUnit)
            );
        }

        @ParameterizedTest
        @NullAndEmptySource
        void toDto_generatesValidUuidAndAppliesSafeDefaultsWhenFieldsAreMissing(String missingUuid) {
            Task task = new Task("Title", null, 1_000L, null, 0);
            task.setSyncUuid(missingUuid);
            task.setEndType(null);
            task.setReminderType(null);
            task.setReminderUnit(null);

            SyncTaskDto dto = TaskSyncMapper.toDto(task);

            assertAll(
                    () -> assertNotNull(dto.syncUuid),
                    () -> assertDoesNotThrow(() -> UUID.fromString(dto.syncUuid)),
                    () -> assertEquals(TaskConstants.RECURRENCE_NONE, dto.recurrenceType),
                    () -> assertEquals(1, dto.recurrenceInterval),
                    () -> assertEquals(TaskConstants.END_FOREVER, dto.endType),
                    () -> assertEquals(TaskConstants.REMINDER_NONE, dto.reminderType),
                    () -> assertEquals(TaskConstants.UNIT_DAYS, dto.reminderUnit)
            );
        }
    }

    @Nested
    class DtoToEntityTests {

        @ParameterizedTest
        @ValueSource(ints = {-5, 0, 1})
        void toNewEntity_normalizesMissingDtoFieldsAndMarksEntityClean(int rawInterval) {
            SyncTaskDto dto = new SyncTaskDto();
            dto.syncUuid = null;
            dto.title = null;
            dto.recurrenceType = null;
            dto.recurrenceInterval = rawInterval;
            dto.endType = null;
            dto.reminderType = null;
            dto.reminderUnit = null;
            dto.updatedAt = 9_999L;

            Task entity = TaskSyncMapper.toNewEntity(dto);

            assertAll(
                    () -> assertNotNull(entity.getSyncUuid()),
                    () -> assertDoesNotThrow(() -> UUID.fromString(entity.getSyncUuid())),
                    () -> assertEquals("", entity.getTitle()),
                    () -> assertEquals(TaskConstants.RECURRENCE_NONE, entity.getRecurrenceType()),
                    () -> assertEquals(1, entity.getRecurrenceInterval()),
                    () -> assertEquals(TaskConstants.END_FOREVER, entity.getEndType()),
                    () -> assertEquals(TaskConstants.REMINDER_NONE, entity.getReminderType()),
                    () -> assertEquals(TaskConstants.UNIT_DAYS, entity.getReminderUnit()),
                    () -> assertEquals(9_999L, entity.getUpdatedAt()),
                    () -> assertFalse(entity.isDirty())
            );
        }

        @Test
        void applyToExistingEntity_overwritesFieldsClearsDirtyFlagAndPreservesLocalRoomId() {
            Task local = new Task("Old title", "Old desc", 1_000L, TaskConstants.RECURRENCE_NONE, 1);
            local.setId(777);
            local.setDirty(true);

            SyncTaskDto remote = new SyncTaskDto();
            remote.syncUuid = "shared-uuid";
            remote.updatedAt = 5_000L;
            remote.isDeleted = false;
            remote.title = "Updated from Drive";
            remote.description = "Updated desc";
            remote.dateTime = 2_000L;
            remote.isCompleted = true;
            remote.recurrenceType = TaskConstants.RECURRENCE_WEEKLY;
            remote.recurrenceInterval = 2;
            remote.recurrenceDays = "2,6";
            remote.excludedDates = "2026-06-01";
            remote.completedDates = "2026-05-25";
            remote.endType = TaskConstants.END_UNTIL_DATE;
            remote.endDate = 9_000L;
            remote.endOccurrences = 5;
            remote.backgroundColor = 0xFFC62828;
            remote.reminderType = TaskConstants.REMINDER_DAY_BEFORE;
            remote.reminderInterval = 1;
            remote.reminderUnit = TaskConstants.UNIT_DAYS;

            TaskSyncMapper.applyToExistingEntity(remote, local);

            assertAll(
                    () -> assertEquals(777, local.getId()),
                    () -> assertFalse(local.isDirty()),
                    () -> assertEquals("shared-uuid", local.getSyncUuid()),
                    () -> assertEquals(5_000L, local.getUpdatedAt()),
                    () -> assertEquals("Updated from Drive", local.getTitle()),
                    () -> assertEquals("Updated desc", local.getDescription()),
                    () -> assertEquals(2_000L, local.getDateTime()),
                    () -> assertTrue(local.isCompleted()),
                    () -> assertEquals(TaskConstants.RECURRENCE_WEEKLY, local.getRecurrenceType()),
                    () -> assertEquals(2, local.getRecurrenceInterval()),
                    () -> assertEquals("2,6", local.getRecurrenceDays()),
                    () -> assertEquals("2026-06-01", local.getExcludedDates()),
                    () -> assertEquals("2026-05-25", local.getCompletedDates()),
                    () -> assertEquals(TaskConstants.END_UNTIL_DATE, local.getEndType()),
                    () -> assertEquals(9_000L, local.getEndDate()),
                    () -> assertEquals(5, local.getEndOccurrences()),
                    () -> assertEquals(0xFFC62828, local.getBackgroundColor()),
                    () -> assertEquals(TaskConstants.REMINDER_DAY_BEFORE, local.getReminderType())
            );
        }
    }

    @Nested
    class PayloadWrappingTests {

        @Test
        void toPayload_handlesNullAndPopulatedListsWithCurrentSchemaVersion() {
            DriveSyncPayload nullPayload = TaskSyncMapper.toPayload(null, 123_456L);

            Task t1 = new Task("One", "", 10L, TaskConstants.RECURRENCE_NONE, 1);
            t1.setSyncUuid("u-1");
            Task t2 = new Task("Two", "", 20L, TaskConstants.RECURRENCE_DAILY, 1);
            t2.setSyncUuid("u-2");
            DriveSyncPayload populated = TaskSyncMapper.toPayload(List.of(t1, t2), 789_000L);

            assertAll(
                    () -> assertEquals(DriveSyncPayload.CURRENT_SCHEMA_VERSION, nullPayload.schemaVersion),
                    () -> assertEquals(123_456L, nullPayload.exportedAt),
                    () -> assertNotNull(nullPayload.tasks),
                    () -> assertTrue(nullPayload.tasks.isEmpty()),
                    () -> assertEquals(DriveSyncPayload.CURRENT_SCHEMA_VERSION, populated.schemaVersion),
                    () -> assertEquals(789_000L, populated.exportedAt),
                    () -> assertEquals(2, populated.tasks.size()),
                    () -> assertEquals("u-1", populated.tasks.get(0).syncUuid),
                    () -> assertEquals("u-2", populated.tasks.get(1).syncUuid)
            );
        }
    }
}
