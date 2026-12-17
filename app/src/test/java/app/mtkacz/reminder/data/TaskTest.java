package app.mtkacz.reminder.data;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

class TaskTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

    private static Task buildRichTask(long dateTimeMillis) {
        Task task = new Task("Standup", "Daily sync", dateTimeMillis, TaskConstants.RECURRENCE_DAILY, 2);
        task.setId(99);
        task.setCompleted(false);
        task.setRecurrenceDays("2,4,6");
        task.setExcludedDates("2026-04-02");
        task.setCompletedDates("2026-04-01,2026-04-05");
        task.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
        task.setEndDate(1_790_000_000_000L);
        task.setEndOccurrences(15);
        task.setBackgroundColor(0xFF1565C0);
        task.setReminderType(TaskConstants.REMINDER_CUSTOM);
        task.setReminderInterval(3);
        task.setReminderUnit(TaskConstants.UNIT_DAYS);
        task.setSyncUuid("sync-uuid-99");
        task.setUpdatedAt(1_760_123_456_000L);
        task.setDeleted(false);
        task.setDirty(true);
        return task;
    }

    @Nested
    class CreateOccurrenceTests {

        @Test
        void createOccurrence_truncatesSecondsAndMillisAndCopiesAllMetadata() {
            ZonedDateTime source = ZonedDateTime.of(2026, 3, 15, 9, 45, 37, 890_000_000, WARSAW);
            Task master = buildRichTask(source.toInstant().toEpochMilli());

            LocalDate targetDate = LocalDate.of(2026, 4, 1);
            Task occurrence = master.createOccurrence(targetDate, WARSAW);

            ZonedDateTime actualZdt = Instant.ofEpochMilli(occurrence.getDateTime()).atZone(WARSAW);
            assertAll(
                    () -> assertNotSame(master, occurrence),
                    () -> assertEquals(LocalDate.of(2026, 4, 1), actualZdt.toLocalDate()),
                    () -> assertEquals(LocalTime.of(9, 45, 0, 0), actualZdt.toLocalTime()),
                    () -> assertTrue(occurrence.isCompleted()),
                    () -> assertEquals(master.getId(), occurrence.getId()),
                    () -> assertEquals(master.getTitle(), occurrence.getTitle()),
                    () -> assertEquals(master.getDescription(), occurrence.getDescription()),
                    () -> assertEquals(master.getRecurrenceType(), occurrence.getRecurrenceType()),
                    () -> assertEquals(master.getRecurrenceInterval(), occurrence.getRecurrenceInterval()),
                    () -> assertEquals(master.getRecurrenceDays(), occurrence.getRecurrenceDays()),
                    () -> assertEquals(master.getExcludedDates(), occurrence.getExcludedDates()),
                    () -> assertEquals(master.getCompletedDates(), occurrence.getCompletedDates()),
                    () -> assertEquals(master.getEndType(), occurrence.getEndType()),
                    () -> assertEquals(master.getEndDate(), occurrence.getEndDate()),
                    () -> assertEquals(master.getEndOccurrences(), occurrence.getEndOccurrences()),
                    () -> assertEquals(master.getBackgroundColor(), occurrence.getBackgroundColor()),
                    () -> assertEquals(master.getReminderType(), occurrence.getReminderType()),
                    () -> assertEquals(master.getReminderInterval(), occurrence.getReminderInterval()),
                    () -> assertEquals(master.getReminderUnit(), occurrence.getReminderUnit()),
                    () -> assertEquals(master.getSyncUuid(), occurrence.getSyncUuid()),
                    () -> assertEquals(master.getUpdatedAt(), occurrence.getUpdatedAt()),
                    () -> assertEquals(master.isDeleted(), occurrence.isDeleted()),
                    () -> assertEquals(master.isDirty(), occurrence.isDirty())
            );
        }

        @ParameterizedTest(name = "date={0} -> completed={1}")
        @CsvSource({
                "2026-04-01, true",
                "2026-04-03, false",
                "2026-04-05, true",
                "2026-04-06, false"
        })
        void createOccurrence_setsCompletedFlagPerTargetDate(String isoDate, boolean expectedCompleted) {
            long baseMillis = ZonedDateTime.of(2026, 3, 1, 8, 30, 0, 0, WARSAW).toInstant().toEpochMilli();
            Task master = buildRichTask(baseMillis);

            Task occurrence = master.createOccurrence(LocalDate.parse(isoDate), WARSAW);

            assertEquals(expectedCompleted, occurrence.isCompleted());
        }

        @ParameterizedTest(name = "source={0} -> target={1} keeps wall-clock time 08:15 across DST")
        @CsvSource({
                "2026-03-28, 2026-03-30", // CET (+01:00) -> CEST (+02:00) spring forward
                "2026-10-24, 2026-10-26"  // CEST (+02:00) -> CET (+01:00) fall back
        })
        void createOccurrence_preservesLocalWallClockTimeAcrossDstTransitions(
                String sourceDateIso,
                String targetDateIso
        ) {
            ZonedDateTime source = ZonedDateTime.of(LocalDate.parse(sourceDateIso), LocalTime.of(8, 15), WARSAW);
            Task master = buildRichTask(source.toInstant().toEpochMilli());

            LocalDate targetDate = LocalDate.parse(targetDateIso);
            Task occurrence = master.createOccurrence(targetDate, WARSAW);
            ZonedDateTime resultZdt = Instant.ofEpochMilli(occurrence.getDateTime()).atZone(WARSAW);

            assertAll(
                    () -> assertEquals(targetDate, resultZdt.toLocalDate()),
                    () -> assertEquals(LocalTime.of(8, 15), resultZdt.toLocalTime())
            );
        }
    }

    @Nested
    class CopyTests {

        @Test
        void copy_duplicatesEveryFieldAndIsolatesSubsequentMutations() {
            long baseMillis = ZonedDateTime.of(2026, 5, 10, 14, 0, 0, 0, WARSAW).toInstant().toEpochMilli();
            Task original = buildRichTask(baseMillis);
            original.setCompleted(true);
            original.setDeleted(true);

            Task copy = original.copy();

            assertAll(
                    () -> assertNotSame(original, copy),
                    () -> assertEquals(original.getId(), copy.getId()),
                    () -> assertEquals(original.getTitle(), copy.getTitle()),
                    () -> assertEquals(original.getDescription(), copy.getDescription()),
                    () -> assertEquals(original.getDateTime(), copy.getDateTime()),
                    () -> assertEquals(original.isCompleted(), copy.isCompleted()),
                    () -> assertEquals(original.getRecurrenceType(), copy.getRecurrenceType()),
                    () -> assertEquals(original.getRecurrenceInterval(), copy.getRecurrenceInterval()),
                    () -> assertEquals(original.getRecurrenceDays(), copy.getRecurrenceDays()),
                    () -> assertEquals(original.getExcludedDates(), copy.getExcludedDates()),
                    () -> assertEquals(original.getCompletedDates(), copy.getCompletedDates()),
                    () -> assertEquals(original.getEndType(), copy.getEndType()),
                    () -> assertEquals(original.getEndDate(), copy.getEndDate()),
                    () -> assertEquals(original.getEndOccurrences(), copy.getEndOccurrences()),
                    () -> assertEquals(original.getBackgroundColor(), copy.getBackgroundColor()),
                    () -> assertEquals(original.getReminderType(), copy.getReminderType()),
                    () -> assertEquals(original.getReminderInterval(), copy.getReminderInterval()),
                    () -> assertEquals(original.getReminderUnit(), copy.getReminderUnit()),
                    () -> assertEquals(original.getSyncUuid(), copy.getSyncUuid()),
                    () -> assertEquals(original.getUpdatedAt(), copy.getUpdatedAt()),
                    () -> assertEquals(original.isDeleted(), copy.isDeleted()),
                    () -> assertEquals(original.isDirty(), copy.isDirty())
            );

            // Mutating copy must not affect original
            copy.setTitle("Mutated");
            copy.setCompleted(false);
            copy.setDeleted(false);
            copy.setDirty(false);
            copy.setSyncUuid("different-uuid");

            assertAll(
                    () -> assertEquals("Standup", original.getTitle()),
                    () -> assertTrue(original.isCompleted()),
                    () -> assertTrue(original.isDeleted()),
                    () -> assertTrue(original.isDirty()),
                    () -> assertEquals("sync-uuid-99", original.getSyncUuid()),
                    () -> assertFalse(copy.isCompleted())
            );
        }
    }
}
