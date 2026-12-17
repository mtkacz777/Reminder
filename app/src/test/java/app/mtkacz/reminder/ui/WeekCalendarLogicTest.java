package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import app.mtkacz.reminder.adapter.TaskListItem;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;

class WeekCalendarLogicTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

    private static long millisAt(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, WARSAW)
                .toInstant()
                .toEpochMilli();
    }

    @Nested
    class WeekAlignmentAndHeaderFormattingTests {

        @ParameterizedTest(name = "{0} -> Monday {1}")
        @CsvSource({
                "2026-06-08, 2026-06-08", // Monday
                "2026-06-10, 2026-06-08", // Wednesday
                "2026-06-14, 2026-06-08", // Sunday
                "2026-01-01, 2025-12-29"  // Cross-year Thursday
        })
        void alignToStartOfWeek_alwaysReturnsPreviousOrSameMonday(String inputIso, String expectedMondayIso) {
            LocalDate aligned = WeekFragment.alignToStartOfWeek(LocalDate.parse(inputIso));
            assertAll(
                    () -> assertEquals(LocalDate.parse(expectedMondayIso), aligned),
                    () -> assertEquals(DayOfWeek.MONDAY, aligned.getDayOfWeek())
            );
        }

        @Test
        void formatWeekDateRange_formatsSameMonthAndCrossMonthWeeksDistinctly() {
            DateTimeFormatter dayFmt = DateTimeFormatter.ofPattern("d", Locale.ENGLISH);
            DateTimeFormatter monthFmt = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH);

            String sameMonth = WeekFragment.formatWeekDateRange(LocalDate.of(2026, 6, 8), dayFmt, monthFmt);
            String crossMonth = WeekFragment.formatWeekDateRange(LocalDate.of(2026, 6, 29), dayFmt, monthFmt);

            assertAll(
                    () -> assertEquals("8-14 June", sameMonth),
                    () -> assertEquals("29 June - 5 July", crossMonth)
            );
        }
    }

    @Nested
    class WeekDisplayItemsBuilderTests {

        @Test
        void buildWeekDisplayItems_sortsTasksWithinEachDayAndDeduplicatesById() {
            LocalDate weekStart = LocalDate.of(2026, 6, 8); // Mon June 8 .. Sun June 14

            Task lateOneTime = new Task("Late", "", millisAt(2026, 6, 8, 18, 0), TaskConstants.RECURRENCE_NONE, 1);
            lateOneTime.setId(1);

            Task earlyOneTime = new Task("Early", "", millisAt(2026, 6, 8, 8, 0), TaskConstants.RECURRENCE_NONE, 1);
            earlyOneTime.setId(2);

            // Recurring task with same ID as earlyOneTime should not be duplicated on June 8,
            // but should still appear on remaining days of the week.
            Task dailyRecurring = new Task("Daily", "", millisAt(2026, 6, 8, 10, 0), TaskConstants.RECURRENCE_DAILY, 1);
            dailyRecurring.setId(2);

            List<TaskListItem> items = WeekFragment.buildWeekDisplayItems(
                    weekStart,
                    List.of(lateOneTime, earlyOneTime),
                    List.of(dailyRecurring),
                    WARSAW
            );

            // Day 1 (June 8): 2 TaskRows (Early 08:00 showDayInfo=true, Late 18:00 showDayInfo=false; recurring id=2 deduplicated)
            // Days 2..7 (June 9..14): 6 TaskRows (Daily showDayInfo=true)
            // Total = 8 items
            assertAll(
                    () -> assertEquals(8, items.size()),
                    () -> {
                        TaskListItem.TaskRow first = (TaskListItem.TaskRow) items.get(0);
                        assertEquals("Early", first.task().getTitle());
                        assertTrue(first.showDayInfo());
                    },
                    () -> {
                        TaskListItem.TaskRow second = (TaskListItem.TaskRow) items.get(1);
                        assertEquals("Late", second.task().getTitle());
                        assertFalse(second.showDayInfo());
                    },
                    () -> {
                        TaskListItem.TaskRow third = (TaskListItem.TaskRow) items.get(2);
                        assertEquals("Daily", third.task().getTitle());
                        assertTrue(third.showDayInfo());
                    }
            );
        }

        @Test
        void buildWeekDisplayItems_emitsSevenEmptyDaysWhenNoTasksMatch() {
            List<TaskListItem> items = WeekFragment.buildWeekDisplayItems(
                    LocalDate.of(2026, 6, 8),
                    List.of(),
                    List.of(),
                    WARSAW
            );

            assertAll(
                    () -> assertEquals(7, items.size()),
                    () -> assertTrue(items.stream().allMatch(item -> item instanceof TaskListItem.EmptyDay))
            );
        }
    }
}
