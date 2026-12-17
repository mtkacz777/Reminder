package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.stream.Stream;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;

class RecurrenceUtilsTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final ZoneId UTC = ZoneId.of("UTC");

    private static long millis(int year, int month, int day, int hour, int minute, int second) {
        return millis(year, month, day, hour, minute, second, ZoneId.systemDefault());
    }

    private static long millis(
            int year,
            int month,
            int day,
            int hour,
            int minute,
            int second,
            ZoneId zoneId
    ) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, zoneId)
                .toInstant()
                .toEpochMilli();
    }

    private static long dayNoonMillis(LocalDate date, ZoneId zoneId) {
        return ZonedDateTime.of(date.getYear(), date.getMonthValue(), date.getDayOfMonth(), 12, 0, 0, 0, zoneId)
                .toInstant()
                .toEpochMilli();
    }

    private static Task buildTask(
            LocalDate startDate,
            String recurrenceType,
            int interval,
            String recurrenceDays,
            String endType,
            LocalDate endDate,
            int endOccurrences,
            LocalDate excludedDate
    ) {
        long startMillis = dayNoonMillis(startDate, ZoneId.systemDefault());
        Task task = new Task("Test", "", startMillis, recurrenceType, interval);
        task.setRecurrenceDays(recurrenceDays);
        task.setEndType(endType);
        if (endDate != null) {
            task.setEndDate(dayNoonMillis(endDate, ZoneId.systemDefault()));
        }
        task.setEndOccurrences(endOccurrences);
        if (excludedDate != null) {
            task.setExcludedDates(RecurrenceUtils.addDateToCsv("", excludedDate));
        }
        return task;
    }

    private static long findNextOccurrenceByDayScan(Task task, long fromMillis, ZoneId zoneId, int maxDays) {
        if (task == null || task.isCompleted()) {
            return -1L;
        }
        ZonedDateTime startZdt = java.time.Instant.ofEpochMilli(task.getDateTime()).atZone(zoneId);
        int hour = startZdt.getHour();
        int minute = startZdt.getMinute();
        LocalDate startDate = startZdt.toLocalDate();
        LocalDate fromDate = RecurrenceUtils.toLocalDate(fromMillis, zoneId);
        LocalDate cursor = fromDate.isAfter(startDate) ? fromDate : startDate;

        for (int i = 0; i <= maxDays; i++) {
            LocalDate candidate = cursor.plusDays(i);
            long candidateMillis = LocalDateTime.of(candidate.getYear(), candidate.getMonthValue(),
                    candidate.getDayOfMonth(), hour, minute).atZone(zoneId).toInstant().toEpochMilli();
            if (candidateMillis > fromMillis
                    && RecurrenceUtils.isTaskOccurringOn(task, candidate, zoneId)
                    && !RecurrenceUtils.isOccurrenceCompleted(task, candidate, zoneId)) {
                return candidateMillis;
            }
        }
        return -1L;
    }

    @Nested
    class OccurrenceMatchingTests {

        static Stream<Arguments> isTaskOccurringOnCases() {
            String monFri = RecurrenceUtils.DAY_MONDAY + "," + RecurrenceUtils.DAY_FRIDAY;
            String monWedFri = RecurrenceUtils.DAY_MONDAY + ","
                    + RecurrenceUtils.DAY_WEDNESDAY + ","
                    + RecurrenceUtils.DAY_FRIDAY;
            String sunday = String.valueOf(RecurrenceUtils.DAY_SUNDAY);

            return Stream.of(
                    // One-time (NONE)
                    Arguments.of("NONE before start day",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_NONE, 1, null,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 7), false),
                    Arguments.of("NONE on start day",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_NONE, 1, null,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 8), true),
                    Arguments.of("NONE after start day",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_NONE, 1, null,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 9), false),

                    // DAILY with interval=2 and AFTER_OCCURRENCES=3
                    Arguments.of("DAILY #1 on start day",
                            buildTask(LocalDate.of(2026, 4, 1), TaskConstants.RECURRENCE_DAILY, 2, null,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 3, null),
                            LocalDate.of(2026, 4, 1), true),
                    Arguments.of("DAILY off-day",
                            buildTask(LocalDate.of(2026, 4, 1), TaskConstants.RECURRENCE_DAILY, 2, null,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 3, null),
                            LocalDate.of(2026, 4, 2), false),
                    Arguments.of("DAILY #2",
                            buildTask(LocalDate.of(2026, 4, 1), TaskConstants.RECURRENCE_DAILY, 2, null,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 3, null),
                            LocalDate.of(2026, 4, 3), true),
                    Arguments.of("DAILY #3 (last allowed)",
                            buildTask(LocalDate.of(2026, 4, 1), TaskConstants.RECURRENCE_DAILY, 2, null,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 3, null),
                            LocalDate.of(2026, 4, 5), true),
                    Arguments.of("DAILY #4 (exceeds limit)",
                            buildTask(LocalDate.of(2026, 4, 1), TaskConstants.RECURRENCE_DAILY, 2, null,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 3, null),
                            LocalDate.of(2026, 4, 7), false),

                    // WEEKLY bi-weekly (interval=2) starting mid-week (Wed 2026-04-08) on Mon & Fri
                    Arguments.of("WEEKLY bi-weekly: Monday before start date in week 0",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monFri,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 6), false),
                    Arguments.of("WEEKLY bi-weekly: start Wednesday not in selected days",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monFri,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 8), false),
                    Arguments.of("WEEKLY bi-weekly: Friday in start week 0",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monFri,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 10), true),
                    Arguments.of("WEEKLY bi-weekly: Monday in off-week +1",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monFri,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 13), false),
                    Arguments.of("WEEKLY bi-weekly: Friday in off-week +1",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monFri,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 17), false),
                    Arguments.of("WEEKLY bi-weekly: Monday in active week +2",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monFri,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 20), true),
                    Arguments.of("WEEKLY bi-weekly: Friday in active week +2",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monFri,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 24), true),

                    // WEEKLY multi-day with AFTER_OCCURRENCES=4
                    Arguments.of("WEEKLY AFTER_OCCURRENCES=4: #1 Wed Apr 8",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monWedFri,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 4, null),
                            LocalDate.of(2026, 4, 8), true),
                    Arguments.of("WEEKLY AFTER_OCCURRENCES=4: #2 Fri Apr 10",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monWedFri,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 4, null),
                            LocalDate.of(2026, 4, 10), true),
                    Arguments.of("WEEKLY AFTER_OCCURRENCES=4: off-week Mon Apr 13",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monWedFri,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 4, null),
                            LocalDate.of(2026, 4, 13), false),
                    Arguments.of("WEEKLY AFTER_OCCURRENCES=4: #3 Mon Apr 20",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monWedFri,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 4, null),
                            LocalDate.of(2026, 4, 20), true),
                    Arguments.of("WEEKLY AFTER_OCCURRENCES=4: #4 Wed Apr 22",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monWedFri,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 4, null),
                            LocalDate.of(2026, 4, 22), true),
                    Arguments.of("WEEKLY AFTER_OCCURRENCES=4: #5 Fri Apr 24 (stopped)",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, monWedFri,
                                    TaskConstants.END_AFTER_OCCURRENCES, null, 4, null),
                            LocalDate.of(2026, 4, 24), false),

                    // WEEKLY Sunday alignment (DAY_SUNDAY = 1 belongs to end of Monday-based week)
                    Arguments.of("WEEKLY Sunday: week 0 Sunday Apr 12",
                            buildTask(LocalDate.of(2026, 4, 7), TaskConstants.RECURRENCE_WEEKLY, 2, sunday,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 12), true),
                    Arguments.of("WEEKLY Sunday: off-week +1 Sunday Apr 19",
                            buildTask(LocalDate.of(2026, 4, 7), TaskConstants.RECURRENCE_WEEKLY, 2, sunday,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 19), false),
                    Arguments.of("WEEKLY Sunday: active week +2 Sunday Apr 26",
                            buildTask(LocalDate.of(2026, 4, 7), TaskConstants.RECURRENCE_WEEKLY, 2, sunday,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 26), true),

                    // WEEKLY default day (empty recurrenceDays falls back to start day of week)
                    Arguments.of("WEEKLY default day: matches start weekday",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, "",
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 22), true),
                    Arguments.of("WEEKLY default day: skips off-week",
                            buildTask(LocalDate.of(2026, 4, 8), TaskConstants.RECURRENCE_WEEKLY, 2, "",
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 4, 15), false),

                    // MONTHLY with UNTIL_DATE & month-end
                    Arguments.of("MONTHLY interval=2 on start month",
                            buildTask(LocalDate.of(2026, 1, 15), TaskConstants.RECURRENCE_MONTHLY, 2, null,
                                    TaskConstants.END_UNTIL_DATE, LocalDate.of(2026, 5, 15), 0, null),
                            LocalDate.of(2026, 1, 15), true),
                    Arguments.of("MONTHLY interval=2 off-month",
                            buildTask(LocalDate.of(2026, 1, 15), TaskConstants.RECURRENCE_MONTHLY, 2, null,
                                    TaskConstants.END_UNTIL_DATE, LocalDate.of(2026, 5, 15), 0, null),
                            LocalDate.of(2026, 2, 15), false),
                    Arguments.of("MONTHLY interval=2 on UNTIL_DATE boundary",
                            buildTask(LocalDate.of(2026, 1, 15), TaskConstants.RECURRENCE_MONTHLY, 2, null,
                                    TaskConstants.END_UNTIL_DATE, LocalDate.of(2026, 5, 15), 0, null),
                            LocalDate.of(2026, 5, 15), true),
                    Arguments.of("MONTHLY interval=2 past UNTIL_DATE",
                            buildTask(LocalDate.of(2026, 1, 15), TaskConstants.RECURRENCE_MONTHLY, 2, null,
                                    TaskConstants.END_UNTIL_DATE, LocalDate.of(2026, 5, 15), 0, null),
                            LocalDate.of(2026, 7, 15), false),
                    Arguments.of("MONTHLY day 31 matches March 31",
                            buildTask(LocalDate.of(2026, 1, 31), TaskConstants.RECURRENCE_MONTHLY, 1, null,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2026, 3, 31), true),

                    // YEARLY & leap day
                    Arguments.of("YEARLY interval=2 active year",
                            buildTask(LocalDate.of(2026, 3, 10), TaskConstants.RECURRENCE_YEARLY, 2, null,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2028, 3, 10), true),
                    Arguments.of("YEARLY interval=2 off-year",
                            buildTask(LocalDate.of(2026, 3, 10), TaskConstants.RECURRENCE_YEARLY, 2, null,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2027, 3, 10), false),
                    Arguments.of("YEARLY leap day matches next leap year",
                            buildTask(LocalDate.of(2024, 2, 29), TaskConstants.RECURRENCE_YEARLY, 1, null,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2028, 2, 29), true),
                    Arguments.of("YEARLY leap day does not fall back to Feb 28",
                            buildTask(LocalDate.of(2024, 2, 29), TaskConstants.RECURRENCE_YEARLY, 1, null,
                                    TaskConstants.END_FOREVER, null, 0, null),
                            LocalDate.of(2025, 2, 28), false),

                    // Excluded date suppression
                    Arguments.of("Excluded date suppresses matching occurrence",
                            buildTask(LocalDate.of(2026, 5, 10), TaskConstants.RECURRENCE_DAILY, 1, null,
                                    TaskConstants.END_FOREVER, null, 0, LocalDate.of(2026, 5, 11)),
                            LocalDate.of(2026, 5, 11), false)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("isTaskOccurringOnCases")
        void isTaskOccurringOn_matchesExpected(String scenario, Task task, LocalDate targetDate, boolean expected) {
            assertEquals(expected, RecurrenceUtils.isTaskOccurringOn(task, targetDate), scenario);
        }

        @Test
        void nullSafety_handlesNullInputsGracefully() {
            assertAll(
                    () -> assertFalse(RecurrenceUtils.isTaskOccurringOn(null, LocalDate.of(2026, 5, 10))),
                    () -> assertFalse(RecurrenceUtils.isTaskOccurringOn(
                            new Task("T", "", 0L, TaskConstants.RECURRENCE_NONE, 1), null)),
                    () -> assertEquals(-1L, RecurrenceUtils.getNextOccurrence(null, 0L)),
                    () -> assertFalse(RecurrenceUtils.isOccurrenceCompleted(null, 0L)),
                    () -> assertFalse(RecurrenceUtils.isOccurrenceCompleted(null, LocalDate.of(2026, 5, 10)))
            );
        }
    }

    @Nested
    class NextOccurrenceArithmeticTests {

        static Stream<Arguments> getNextOccurrenceCases() {
            Task futureOneTime = new Task("Call", "", millis(2026, 5, 10, 14, 30, 42), TaskConstants.RECURRENCE_NONE, 1);

            Task completedOneTime = new Task("Done", "", millis(2026, 5, 10, 14, 0, 0), TaskConstants.RECURRENCE_NONE, 1);
            completedOneTime.setCompleted(true);

            Task excludedOneTime = new Task("Excluded", "", millis(2026, 5, 10, 14, 0, 0), TaskConstants.RECURRENCE_NONE, 1);
            excludedOneTime.setExcludedDates("2026-05-10");

            Task dailySkippingDoneAndExcluded = new Task("Meds", "", millis(2026, 5, 10, 14, 0, 0), TaskConstants.RECURRENCE_DAILY, 1);
            dailySkippingDoneAndExcluded.setCompletedDates(RecurrenceUtils.addDateToCsv("", millis(2026, 5, 10, 12, 0, 0)));
            dailySkippingDoneAndExcluded.setExcludedDates(RecurrenceUtils.addDateToCsv("", millis(2026, 5, 11, 12, 0, 0)));

            Task dailyNonZeroSeconds = new Task("Standup", "", millis(2026, 5, 10, 14, 0, 45), TaskConstants.RECURRENCE_DAILY, 1);

            Task dailyIntervalJump = new Task("Every 3 days", "", millis(2026, 1, 1, 9, 15, 0), TaskConstants.RECURRENCE_DAILY, 3);

            Task weeklyBiWeekly = new Task("Bi-weekly", "", millis(2026, 4, 8, 10, 0, 0), TaskConstants.RECURRENCE_WEEKLY, 2);
            weeklyBiWeekly.setRecurrenceDays(RecurrenceUtils.DAY_MONDAY + "," + RecurrenceUtils.DAY_FRIDAY);
            weeklyBiWeekly.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            weeklyBiWeekly.setEndOccurrences(4); // Apr 10, Apr 20, Apr 24, May 4

            Task monthlyDay31 = new Task("Month end", "", millis(2026, 1, 31, 18, 0, 0), TaskConstants.RECURRENCE_MONTHLY, 1);
            Task monthlyInterval2 = new Task("Bi-monthly", "", millis(2026, 1, 15, 8, 30, 0), TaskConstants.RECURRENCE_MONTHLY, 2);

            Task yearlyLeapDay = new Task("Leap day", "", millis(2024, 2, 29, 12, 0, 0), TaskConstants.RECURRENCE_YEARLY, 1);
            Task yearlyLongInterval = new Task("Decade review", "", millis(2026, 6, 1, 9, 0, 0), TaskConstants.RECURRENCE_YEARLY, 10);

            Task expiredUntilDate = new Task("Expired", "", millis(2026, 5, 1, 9, 0, 0), TaskConstants.RECURRENCE_DAILY, 1);
            expiredUntilDate.setEndType(TaskConstants.END_UNTIL_DATE);
            expiredUntilDate.setEndDate(millis(2026, 5, 5, 12, 0, 0));

            Task exhaustedCount = new Task("Exhausted", "", millis(2026, 5, 1, 9, 0, 0), TaskConstants.RECURRENCE_DAILY, 1);
            exhaustedCount.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            exhaustedCount.setEndOccurrences(2);

            return Stream.of(
                    Arguments.of(
                            "One-time future task normalizes seconds to 0",
                            futureOneTime,
                            millis(2026, 5, 10, 13, 0, 0),
                            millis(2026, 5, 10, 14, 30, 0)
                    ),
                    Arguments.of(
                            "One-time task at exact same minute returns -1",
                            futureOneTime,
                            millis(2026, 5, 10, 14, 30, 10),
                            -1L
                    ),
                    Arguments.of(
                            "Completed one-time task returns -1",
                            completedOneTime,
                            millis(2026, 5, 10, 8, 0, 0),
                            -1L
                    ),
                    Arguments.of(
                            "Excluded one-time task returns -1",
                            excludedOneTime,
                            millis(2026, 5, 10, 8, 0, 0),
                            -1L
                    ),
                    Arguments.of(
                            "Daily task skips completed May 10 and excluded May 11 -> May 12",
                            dailySkippingDoneAndExcluded,
                            millis(2026, 5, 10, 8, 0, 0),
                            millis(2026, 5, 12, 14, 0, 0)
                    ),
                    Arguments.of(
                            "Daily task with non-zero seconds advances to next day when alarm fires at 14:00:01",
                            dailyNonZeroSeconds,
                            millis(2026, 5, 10, 14, 0, 1),
                            millis(2026, 5, 11, 14, 0, 0)
                    ),
                    Arguments.of(
                            "Daily interval=3 computes direct arithmetic jump from 2027-01-01",
                            dailyIntervalJump,
                            millis(2027, 1, 1, 10, 0, 0), // 365 days after 2026-01-01; 366 % 3 == 0 -> 2027-01-02
                            millis(2027, 1, 2, 9, 15, 0)
                    ),
                    Arguments.of(
                            "Weekly bi-weekly skips off-week and jumps to active week Monday",
                            weeklyBiWeekly,
                            millis(2026, 4, 14, 8, 0, 0),
                            millis(2026, 4, 20, 10, 0, 0)
                    ),
                    Arguments.of(
                            "Weekly bi-weekly stops after 4th occurrence",
                            weeklyBiWeekly,
                            millis(2026, 5, 4, 10, 0, 0),
                            -1L
                    ),
                    Arguments.of(
                            "Monthly day 31 skips February (28 days) and lands on March 31",
                            monthlyDay31,
                            millis(2026, 2, 1, 8, 0, 0),
                            millis(2026, 3, 31, 18, 0, 0)
                    ),
                    Arguments.of(
                            "Monthly interval=2 skips off-month Feb 15 and lands on Mar 15",
                            monthlyInterval2,
                            millis(2026, 2, 10, 9, 0, 0),
                            millis(2026, 3, 15, 8, 30, 0)
                    ),
                    Arguments.of(
                            "Yearly leap day jumps from 2024 to 2028-02-29",
                            yearlyLeapDay,
                            millis(2024, 3, 1, 8, 0, 0),
                            millis(2028, 2, 29, 12, 0, 0)
                    ),
                    Arguments.of(
                            "Yearly interval=10 succeeds beyond old 5-year limit",
                            yearlyLongInterval,
                            millis(2026, 6, 2, 8, 0, 0),
                            millis(2036, 6, 1, 9, 0, 0)
                    ),
                    Arguments.of(
                            "Recurring task past UNTIL_DATE returns -1",
                            expiredUntilDate,
                            millis(2026, 5, 6, 8, 0, 0),
                            -1L
                    ),
                    Arguments.of(
                            "Recurring task after exhausting AFTER_OCCURRENCES returns -1",
                            exhaustedCount,
                            millis(2026, 5, 3, 8, 0, 0),
                            -1L
                    )
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("getNextOccurrenceCases")
        void getNextOccurrence_returnsExpectedTimestamp(
                String scenario,
                Task task,
                long fromMillis,
                long expectedMillis
        ) {
            assertEquals(expectedMillis, RecurrenceUtils.getNextOccurrence(task, fromMillis), scenario);
        }

        static Stream<Arguments> arithmeticOracleEquivalenceCases() {
            String wedSun = RecurrenceUtils.DAY_WEDNESDAY + "," + RecurrenceUtils.DAY_SUNDAY;
            ZoneId nyZone = ZoneId.of("America/New_York");

            Task dailyCompleted = buildTask(LocalDate.of(2026, 3, 1), TaskConstants.RECURRENCE_DAILY, 3, null,
                    TaskConstants.END_UNTIL_DATE, LocalDate.of(2026, 6, 30), 0, LocalDate.of(2026, 4, 15));
            dailyCompleted.setCompletedDates("2026-04-12");

            Task weeklyMulti = buildTask(LocalDate.of(2026, 3, 2), TaskConstants.RECURRENCE_WEEKLY, 2, wedSun,
                    TaskConstants.END_AFTER_OCCURRENCES, null, 7, LocalDate.of(2026, 4, 1));
            weeklyMulti.setCompletedDates("2026-03-22");

            Task monthlyLimited = buildTask(LocalDate.of(2026, 1, 31), TaskConstants.RECURRENCE_MONTHLY, 1, null,
                    TaskConstants.END_AFTER_OCCURRENCES, null, 6, null);

            Task yearlyTask = buildTask(LocalDate.of(2024, 2, 29), TaskConstants.RECURRENCE_YEARLY, 1, null,
                    TaskConstants.END_FOREVER, null, 0, null);

            return Stream.of(
                    Arguments.of("DAILY interval=3 + completed + excluded + UNTIL_DATE (Warsaw)",
                            dailyCompleted, millis(2026, 4, 12, 8, 0, 0, WARSAW), WARSAW, 180),
                    Arguments.of("WEEKLY interval=2 Wed/Sun + AFTER_OCCURRENCES=7 (New York)",
                            weeklyMulti, millis(2026, 3, 22, 12, 0, 0, nyZone), nyZone, 180),
                    Arguments.of("MONTHLY day 31 + AFTER_OCCURRENCES=6 (Warsaw)",
                            monthlyLimited, millis(2026, 2, 15, 10, 0, 0, WARSAW), WARSAW, 365),
                    Arguments.of("YEARLY Feb 29 leap year (UTC)",
                            yearlyTask, millis(2025, 1, 1, 0, 0, 0, UTC), UTC, 1600)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("arithmeticOracleEquivalenceCases")
        void arithmeticNextOccurrence_matchesDayByDayOracle(
                String scenario,
                Task task,
                long fromMillis,
                ZoneId zoneId,
                int oracleHorizonDays
        ) {
            long arithmeticResult = RecurrenceUtils.getNextOccurrence(task, fromMillis, zoneId);
            long oracleResult = findNextOccurrenceByDayScan(task, fromMillis, zoneId, oracleHorizonDays);
            assertEquals(oracleResult, arithmeticResult, scenario);
        }

        static Stream<Arguments> dstTransitionCases() {
            // 2026-03-29: Europe/Warsaw springs forward 02:00 -> 03:00 (+01:00 -> +02:00)
            // 2026-10-25: Europe/Warsaw falls back 03:00 -> 02:00 (+02:00 -> +01:00)
            Task morningDaily = new Task("Morning", "", millis(2026, 3, 28, 9, 0, 0, WARSAW),
                    TaskConstants.RECURRENCE_DAILY, 1);
            Task autumnDaily = new Task("Evening", "", millis(2026, 10, 24, 9, 0, 0, WARSAW),
                    TaskConstants.RECURRENCE_DAILY, 1);
            Task springGapTimeDaily = new Task("Night job", "", millis(2026, 3, 28, 2, 30, 0, WARSAW),
                    TaskConstants.RECURRENCE_DAILY, 1);
            Task autumnOverlapTimeDaily = new Task("Night job", "", millis(2026, 10, 24, 2, 30, 0, WARSAW),
                    TaskConstants.RECURRENCE_DAILY, 1);

            return Stream.of(
                    Arguments.of(
                            "Spring forward preserves 09:00 wall-clock time on DST day",
                            morningDaily,
                            millis(2026, 3, 28, 9, 0, 1, WARSAW),
                            millis(2026, 3, 29, 9, 0, 0, WARSAW)
                    ),
                    Arguments.of(
                            "Fall back preserves 09:00 wall-clock time on DST day",
                            autumnDaily,
                            millis(2026, 10, 24, 9, 0, 1, WARSAW),
                            millis(2026, 10, 25, 9, 0, 0, WARSAW)
                    ),
                    Arguments.of(
                            "Spring gap 02:30 recovers back to 02:30 on next normal day without permanent drift",
                            springGapTimeDaily,
                            millis(2026, 3, 29, 12, 0, 0, WARSAW),
                            millis(2026, 3, 30, 2, 30, 0, WARSAW)
                    ),
                    Arguments.of(
                            "Autumn overlap 02:30 advances to next day after first 02:30 triggers (no duplicate same-day alarm)",
                            autumnOverlapTimeDaily,
                            ZonedDateTime.of(2026, 10, 25, 2, 30, 1, 0, WARSAW)
                                    .withEarlierOffsetAtOverlap().toInstant().toEpochMilli(),
                            millis(2026, 10, 26, 2, 30, 0, WARSAW)
                    )
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("dstTransitionCases")
        void getNextOccurrence_preservesWallClockAcrossDstTransitions(
                String scenario,
                Task task,
                long fromMillis,
                long expectedMillis
        ) {
            assertEquals(expectedMillis, RecurrenceUtils.getNextOccurrence(task, fromMillis, WARSAW), scenario);
        }
    }

    @Nested
    class DateCsvAndTimezoneResilienceTests {

        static Stream<Arguments> dateCsvNormalizationCases() {
            LocalDate may10 = LocalDate.of(2026, 5, 10);
            LocalDate may11 = LocalDate.of(2026, 5, 11);
            String may10Legacy = String.valueOf(RecurrenceUtils.getStartOfDayMillis(may10, WARSAW));
            String may11Legacy = String.valueOf(RecurrenceUtils.getStartOfDayMillis(may11, WARSAW));

            return Stream.of(
                    Arguments.of(null, ""),
                    Arguments.of("", ""),
                    Arguments.of(" , , ", ""),
                    Arguments.of("invalid-token, , 2026-99-99", ""),
                    Arguments.of("2026-05-12,2026-05-10,2026-05-12", "2026-05-10,2026-05-12"),
                    Arguments.of(" " + may11Legacy + " , " + may10Legacy + " , " + may10Legacy + " ",
                            "2026-05-10,2026-05-11"),
                    Arguments.of("2026-05-10," + may10Legacy + "," + may11Legacy,
                            "2026-05-10,2026-05-11")
            );
        }

        @ParameterizedTest(name = "{index}: normalize({0}) -> {1}")
        @MethodSource("dateCsvNormalizationCases")
        void normalizeDateCsv_cleansDuplicatesInvalidTokensAndSortsIso(String inputCsv, String expectedNormalized) {
            assertEquals(expectedNormalized, RecurrenceUtils.normalizeDateCsv(inputCsv, WARSAW));
        }

        @ParameterizedTest(name = "Timezone travel to {0}")
        @ValueSource(strings = {"UTC", "Europe/Warsaw", "America/New_York", "Asia/Tokyo", "Pacific/Auckland"})
        void isoCompletionAndExclusionDates_remainConsistentAfterTimezoneChange(String destinationZoneId) {
            LocalDate completedDate = LocalDate.of(2026, 5, 10);
            LocalDate excludedDate = LocalDate.of(2026, 5, 11);
            LocalDate nextActiveDate = LocalDate.of(2026, 5, 12);

            String completedCsv = RecurrenceUtils.addDateToCsv("", completedDate, WARSAW);
            String excludedCsv = RecurrenceUtils.addDateToCsv("", excludedDate, WARSAW);

            ZoneId destinationZone = ZoneId.of(destinationZoneId);
            Task task = new Task("Habit", "", dayNoonMillis(completedDate, WARSAW),
                    TaskConstants.RECURRENCE_DAILY, 1);
            task.setCompletedDates(completedCsv);
            task.setExcludedDates(excludedCsv);

            long nextOccurrence = RecurrenceUtils.getNextOccurrence(
                    task,
                    millis(2026, 5, 10, 6, 0, 0, destinationZone),
                    destinationZone
            );

            assertAll(
                    () -> assertEquals("2026-05-10", completedCsv),
                    () -> assertEquals("2026-05-11", excludedCsv),
                    () -> assertTrue(RecurrenceUtils.isOccurrenceCompleted(task, completedDate, destinationZone)),
                    () -> assertFalse(RecurrenceUtils.isTaskOccurringOn(task, excludedDate, destinationZone)),
                    () -> assertTrue(RecurrenceUtils.isTaskOccurringOn(task, nextActiveDate, destinationZone)),
                    () -> assertEquals(nextActiveDate, RecurrenceUtils.toLocalDate(nextOccurrence, destinationZone))
            );
        }

        @Test
        void legacyMillisAndIsoDates_areInteroperableInReadAddRemoveAndMerge() {
            LocalDate d1 = LocalDate.of(2026, 5, 10);
            LocalDate d2 = LocalDate.of(2026, 5, 11);
            long d1Legacy = RecurrenceUtils.getStartOfDayMillis(d1, WARSAW);
            long d2Legacy = RecurrenceUtils.getStartOfDayMillis(d2, WARSAW);

            Task legacyTask = new Task("Legacy", "", d1Legacy, TaskConstants.RECURRENCE_DAILY, 1);
            legacyTask.setCompletedDates(String.valueOf(d1Legacy));
            legacyTask.setExcludedDates(String.valueOf(d2Legacy));

            assertAll(
                    () -> assertTrue(RecurrenceUtils.isOccurrenceCompleted(legacyTask, d1, WARSAW)),
                    () -> assertFalse(RecurrenceUtils.isTaskOccurringOn(legacyTask, d2, WARSAW))
            );

            String merged = RecurrenceUtils.mergeDateCsvUnion(
                    String.valueOf(d1Legacy),
                    "2026-05-10, 2026-05-11"
            );
            // Note: using explicit zone merge for determinism across any host timezone
            String mergedWarsaw = RecurrenceUtils.mergeDateCsvUnion(
                    String.valueOf(d1Legacy),
                    "2026-05-10, 2026-05-11",
                    WARSAW
            );
            assertEquals("2026-05-10,2026-05-11", mergedWarsaw);
            assertTrue(merged.contains("2026-05-11"));

            String afterRemoval = RecurrenceUtils.removeDateFromCsv(String.valueOf(d1Legacy), d1, WARSAW);
            assertEquals("", afterRemoval);

            String canonicalAdded = RecurrenceUtils.addDateToCsv(String.valueOf(d1Legacy), d2, WARSAW);
            assertEquals("2026-05-10,2026-05-11", canonicalAdded);
        }

        @Test
        void endOfDayMillis_accountsFor23HourAnd25HourDstDays() {
            LocalDate springDstDay = LocalDate.of(2026, 3, 29);
            LocalDate autumnDstDay = LocalDate.of(2026, 10, 25);

            long springDurationMs = RecurrenceUtils.getEndOfDayMillis(springDstDay, WARSAW)
                    - RecurrenceUtils.getStartOfDayMillis(springDstDay, WARSAW) + 1L;
            long autumnDurationMs = RecurrenceUtils.getEndOfDayMillis(autumnDstDay, WARSAW)
                    - RecurrenceUtils.getStartOfDayMillis(autumnDstDay, WARSAW) + 1L;
            long utcDurationMs = RecurrenceUtils.getEndOfDayMillis(springDstDay, UTC)
                    - RecurrenceUtils.getStartOfDayMillis(springDstDay, UTC) + 1L;

            assertAll(
                    () -> assertEquals(23 * 3_600_000L, springDurationMs),
                    () -> assertEquals(25 * 3_600_000L, autumnDurationMs),
                    () -> assertEquals(24 * 3_600_000L, utcDurationMs)
            );
        }

        @Test
        void defaultZoneDateCsvAndBoundsHelpers_behaveConsistently() {
            LocalDate d1 = LocalDate.of(2026, 5, 10);
            LocalDate d2 = LocalDate.of(2026, 5, 11);

            String csv = RecurrenceUtils.addDateToCsv("", d1);
            csv = RecurrenceUtils.addDateToCsv(csv, d2);
            final String finalCsv = RecurrenceUtils.removeDateFromCsv(csv, d1);

            assertAll(
                    () -> assertEquals(java.util.Set.of(d2), RecurrenceUtils.parseDateSet(finalCsv)),
                    () -> assertTrue(RecurrenceUtils.getEndOfDayMillis(d1)
                            >= RecurrenceUtils.getStartOfDayMillis(d1))
            );
        }
    }

    @Nested
    class TaskCreateOccurrenceTests {

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("createOccurrenceDstCases")
        void createOccurrence_preservesWallClockTimeAndCopiesMetadata(
                String scenario,
                LocalDate targetDate,
                String completionCsv,
                boolean expectedCompleted
        ) {
            Task parent = new Task("Habit", "Details", millis(2026, 3, 28, 9, 15, 42, WARSAW),
                    TaskConstants.RECURRENCE_DAILY, 1);
            parent.setId(77);
            parent.setRecurrenceDays(RecurrenceUtils.DAY_MONDAY + "," + RecurrenceUtils.DAY_SATURDAY);
            parent.setExcludedDates("2026-04-01");
            parent.setCompletedDates(completionCsv);
            parent.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            parent.setEndOccurrences(10);
            parent.setBackgroundColor(0xFF112233);
            parent.setReminderType(TaskConstants.REMINDER_CUSTOM);
            parent.setReminderInterval(2);
            parent.setReminderUnit(TaskConstants.UNIT_HOURS);
            parent.setSyncUuid("sync-77");
            parent.setUpdatedAt(123456L);
            parent.setDirty(false);

            Task occ = parent.createOccurrence(targetDate, WARSAW);
            ZonedDateTime occZdt = java.time.Instant.ofEpochMilli(occ.getDateTime()).atZone(WARSAW);

            assertAll(
                    scenario,
                    () -> assertEquals(77, occ.getId()),
                    () -> assertEquals(targetDate, occZdt.toLocalDate()),
                    () -> assertEquals(9, occZdt.getHour()),
                    () -> assertEquals(15, occZdt.getMinute()),
                    () -> assertEquals(0, occZdt.getSecond()),
                    () -> assertEquals(expectedCompleted, occ.isCompleted()),
                    () -> assertEquals(parent.getReminderType(), occ.getReminderType()),
                    () -> assertEquals(parent.getReminderInterval(), occ.getReminderInterval()),
                    () -> assertEquals(parent.getReminderUnit(), occ.getReminderUnit()),
                    () -> assertEquals(parent.getSyncUuid(), occ.getSyncUuid()),
                    () -> assertEquals(parent.getBackgroundColor(), occ.getBackgroundColor())
            );
        }

        static Stream<Arguments> createOccurrenceDstCases() {
            LocalDate springDst = LocalDate.of(2026, 3, 29);
            LocalDate autumnDst = LocalDate.of(2026, 10, 25);
            String legacySpringMs = String.valueOf(RecurrenceUtils.getStartOfDayMillis(springDst, WARSAW));

            return Stream.of(
                    Arguments.of("Spring DST target completed via ISO token", springDst, "2026-03-29", true),
                    Arguments.of("Spring DST target completed via legacy millis token", springDst, legacySpringMs, true),
                    Arguments.of("Autumn DST target uncompleted", autumnDst, "2026-03-29", false)
            );
        }
    }

    @Nested
    class PreparedRecurringTaskTests {

        static Stream<Arguments> preparedEquivalenceCases() {
            String monThu = RecurrenceUtils.DAY_MONDAY + "," + RecurrenceUtils.DAY_THURSDAY;

            Task daily = new Task("Daily", "D", millis(2026, 3, 28, 9, 15, 45, WARSAW),
                    TaskConstants.RECURRENCE_DAILY, 2);
            daily.setId(11);
            daily.setCompletedDates("2026-03-30");
            daily.setExcludedDates("2026-04-01");
            daily.setEndType(TaskConstants.END_UNTIL_DATE);
            daily.setEndDate(dayNoonMillis(LocalDate.of(2026, 4, 10), WARSAW));

            Task weekly = new Task("Weekly", "W", millis(2026, 4, 6, 14, 30, 0, WARSAW),
                    TaskConstants.RECURRENCE_WEEKLY, 2);
            weekly.setId(12);
            weekly.setRecurrenceDays(monThu);
            weekly.setCompletedDates("2026-04-09");
            weekly.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            weekly.setEndOccurrences(4);

            Task monthly = new Task("Monthly", "M", millis(2026, 1, 31, 18, 0, 0, WARSAW),
                    TaskConstants.RECURRENCE_MONTHLY, 1);
            monthly.setId(13);

            Task yearly = new Task("Yearly", "Y", millis(2024, 2, 29, 8, 0, 0, WARSAW),
                    TaskConstants.RECURRENCE_YEARLY, 1);
            yearly.setId(14);

            return Stream.of(
                    Arguments.of("DAILY interval=2 with completed, excluded & UNTIL_DATE across spring DST",
                            daily, LocalDate.of(2026, 3, 27), LocalDate.of(2026, 4, 12)),
                    Arguments.of("WEEKLY bi-weekly Mon/Thu with AFTER_OCCURRENCES=4",
                            weekly, LocalDate.of(2026, 4, 5), LocalDate.of(2026, 5, 5)),
                    Arguments.of("MONTHLY day 31 skips short months",
                            monthly, LocalDate.of(2026, 1, 30), LocalDate.of(2026, 6, 1)),
                    Arguments.of("YEARLY leap day matches leap year only",
                            yearly, LocalDate.of(2028, 2, 27), LocalDate.of(2028, 3, 2))
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("preparedEquivalenceCases")
        void preparedRecurringTask_matchesStaticOccurrenceAndCreateOccurrenceSemantics(
                String scenario,
                Task sourceTask,
                LocalDate rangeStart,
                LocalDate rangeEndInclusive
        ) {
            RecurrenceUtils.PreparedRecurringTask prepared =
                    RecurrenceUtils.prepareRecurringTask(sourceTask, WARSAW);

            for (LocalDate d = rangeStart; !d.isAfter(rangeEndInclusive); d = d.plusDays(1)) {
                boolean expectedOccurs = RecurrenceUtils.isTaskOccurringOn(sourceTask, d, WARSAW);
                boolean actualOccurs = prepared.occursOn(d);

                assertEquals(expectedOccurs, actualOccurs, scenario + " on " + d);
                if (actualOccurs) {
                    Task expectedOcc = sourceTask.createOccurrence(d, WARSAW);
                    Task actualOcc = prepared.createOccurrence(d, WARSAW);
                    Task defaultZoneOcc = prepared.createOccurrence(d);
                    assertAll(
                            scenario + " occurrence on " + d,
                            () -> assertEquals(expectedOcc.getId(), actualOcc.getId()),
                            () -> assertEquals(expectedOcc.getDateTime(), actualOcc.getDateTime()),
                            () -> assertEquals(expectedOcc.isCompleted(), actualOcc.isCompleted()),
                            () -> assertEquals(expectedOcc.getDateTime(), defaultZoneOcc.getDateTime())
                    );
                }
            }
        }
    }

    @Nested
    class PluralsResourceMappingTests {

        static Stream<Arguments> recurrencePluralsCases() {
            return Stream.of(
                    Arguments.of(TaskConstants.RECURRENCE_DAILY, R.plurals.recurrence_every_days),
                    Arguments.of(TaskConstants.RECURRENCE_WEEKLY, R.plurals.recurrence_every_weeks),
                    Arguments.of(TaskConstants.RECURRENCE_MONTHLY, R.plurals.recurrence_every_months),
                    Arguments.of(TaskConstants.RECURRENCE_YEARLY, R.plurals.recurrence_every_years),
                    Arguments.of(TaskConstants.RECURRENCE_NONE, R.plurals.recurrence_every_years),
                    Arguments.of(null, R.plurals.recurrence_every_years),
                    Arguments.of("UNKNOWN", R.plurals.recurrence_every_years)
            );
        }

        @ParameterizedTest
        @MethodSource("recurrencePluralsCases")
        void getRecurrencePluralsResId_mapsTypesWithYearlyFallback(
                String recurrenceType,
                int expectedPluralsResId
        ) {
            assertEquals(expectedPluralsResId, RecurrenceUtils.getRecurrencePluralsResId(recurrenceType));
        }

        static Stream<Arguments> reminderPluralsCases() {
            return Stream.of(
                    Arguments.of(TaskConstants.UNIT_MINUTES, R.plurals.notify_custom_minutes_before),
                    Arguments.of(TaskConstants.UNIT_HOURS, R.plurals.notify_custom_hours_before),
                    Arguments.of(TaskConstants.UNIT_WEEKS, R.plurals.notify_custom_weeks_before),
                    Arguments.of(TaskConstants.UNIT_DAYS, R.plurals.notify_custom_days_before),
                    Arguments.of(TaskConstants.RECURRENCE_NONE, R.plurals.notify_custom_days_before),
                    Arguments.of(null, R.plurals.notify_custom_days_before),
                    Arguments.of("UNKNOWN", R.plurals.notify_custom_days_before)
            );
        }

        @ParameterizedTest
        @MethodSource("reminderPluralsCases")
        void getReminderPluralsResId_mapsUnitsWithDaysFallback(
                String reminderUnit,
                int expectedPluralsResId
        ) {
            assertEquals(expectedPluralsResId, RecurrenceUtils.getReminderPluralsResId(reminderUnit));
        }
    }
}
