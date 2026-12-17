package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.work.WorkInfo;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import app.mtkacz.reminder.adapter.ScheduleListItem;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.util.RecurrenceUtils;

class ScheduleFragmentLogicTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

    private static long mayMillis(int day, int hour, int minute) {
        return ZonedDateTime.of(2026, 5, day, hour, minute, 0, 0, WARSAW)
                .toInstant()
                .toEpochMilli();
    }

    @Nested
    class ReloadCacheDecisionTests {

        static Stream<Arguments> reloadCases() {
            LocalDate today = LocalDate.of(2026, 12, 13);
            LocalDate yesterday = today.minusDays(1);
            Locale en = Locale.ENGLISH;
            Locale pl = Locale.forLanguageTag("pl");

            return Stream.of(
                    Arguments.of("Initial load always reloads",
                            true, 10L, 10L, today, today, en, en, true),
                    Arguments.of("Uninitialized version (-1) reloads",
                            false, 10L, -1L, today, today, en, en, true),
                    Arguments.of("Same version, date, and locale skips reload",
                            false, 10L, 10L, today, today, en, en, false),
                    Arguments.of("Changed data version triggers reload",
                            false, 11L, 10L, today, today, en, en, true),
                    Arguments.of("Day rollover triggers reload",
                            false, 10L, 10L, today, yesterday, en, en, true),
                    Arguments.of("Locale change triggers reload",
                            false, 10L, 10L, today, today, pl, en, true)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("reloadCases")
        void shouldReloadSchedule_evaluatesCacheInvalidationConditions(
                String scenario,
                boolean isFirstLoad,
                long currentDataVersion,
                long lastLoadedDataVersion,
                LocalDate today,
                LocalDate lastLoadedToday,
                Locale currentLocale,
                Locale lastLoadedLocale,
                boolean expectedReload
        ) {
            assertEquals(
                    expectedReload,
                    ScheduleFragment.shouldReloadSchedule(
                            isFirstLoad,
                            currentDataVersion,
                            lastLoadedDataVersion,
                            today,
                            lastLoadedToday,
                            currentLocale,
                            lastLoadedLocale
                    ),
                    scenario
            );
        }
    }

    @Nested
    class MonthGroupingAndBuildTests {

        @Test
        void groupOneTimeTasksByDate_bucketsTasksByLocalDateInZone() {
            Task t1 = new Task("Morning", "", mayMillis(10, 8, 0), TaskConstants.RECURRENCE_NONE, 1);
            Task t2 = new Task("Evening", "", mayMillis(10, 21, 0), TaskConstants.RECURRENCE_NONE, 1);
            Task t3 = new Task("Next day", "", mayMillis(11, 9, 0), TaskConstants.RECURRENCE_NONE, 1);

            Map<LocalDate, List<Task>> grouped = ScheduleFragment.groupOneTimeTasksByDate(
                    List.of(t1, t2, t3),
                    WARSAW
            );

            assertAll(
                    () -> assertEquals(2, grouped.size()),
                    () -> assertEquals(List.of(t1, t2), grouped.get(LocalDate.of(2026, 5, 10))),
                    () -> assertEquals(List.of(t3), grouped.get(LocalDate.of(2026, 5, 11)))
            );
        }

        @Test
        void buildMonthItems_producesSortedHierarchyAndMarksFirstTaskPerDay() {
            YearMonth may = YearMonth.of(2026, 5);
            Locale en = Locale.ENGLISH;

            Task lateSameDay = new Task("Late", "", mayMillis(4, 18, 0), TaskConstants.RECURRENCE_NONE, 1);
            lateSameDay.setId(1);
            Task earlySameDay = new Task("Early", "", mayMillis(4, 8, 30), TaskConstants.RECURRENCE_NONE, 1);
            earlySameDay.setId(2);
            Task recurringWeekly = new Task("Weekly", "", mayMillis(4, 12, 0),
                    TaskConstants.RECURRENCE_WEEKLY, 1);
            recurringWeekly.setId(3);
            recurringWeekly.setRecurrenceDays(String.valueOf(RecurrenceUtils.DAY_MONDAY));
            recurringWeekly.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            recurringWeekly.setEndOccurrences(2); // May 4 and May 11

            Map<LocalDate, List<Task>> oneTimeByDate = ScheduleFragment.groupOneTimeTasksByDate(
                    List.of(lateSameDay, earlySameDay),
                    WARSAW
            );
            List<RecurrenceUtils.PreparedRecurringTask> preparedRecurring = List.of(
                    RecurrenceUtils.prepareRecurringTask(recurringWeekly, WARSAW)
            );

            List<ScheduleListItem> items = ScheduleFragment.buildMonthItems(
                    may,
                    oneTimeByDate,
                    preparedRecurring,
                    WARSAW,
                    DateTimeFormatter.ofPattern("d", en),
                    DateTimeFormatter.ofPattern("MMMM", en),
                    DateTimeFormatter.ofPattern("LLLL yyyy", en),
                    en
            );

            // Expected: MonthHeader(May), WeekHeader(w19), 3 tasks on May 4 (Early, Weekly, Late),
            // WeekHeader(w20), 1 task on May 11 (Weekly)
            assertAll(
                    () -> assertEquals(7, items.size()),
                    () -> assertInstanceOf(ScheduleListItem.MonthHeader.class, items.get(0)),
                    () -> assertInstanceOf(ScheduleListItem.WeekHeader.class, items.get(1)),
                    () -> assertEquals("Early", ((ScheduleListItem.TaskRow) items.get(2)).task().getTitle()),
                    () -> assertTrue(((ScheduleListItem.TaskRow) items.get(2)).showDayInfo()),
                    () -> assertEquals("Weekly", ((ScheduleListItem.TaskRow) items.get(3)).task().getTitle()),
                    () -> assertFalse(((ScheduleListItem.TaskRow) items.get(3)).showDayInfo()),
                    () -> assertEquals("Late", ((ScheduleListItem.TaskRow) items.get(4)).task().getTitle()),
                    () -> assertFalse(((ScheduleListItem.TaskRow) items.get(4)).showDayInfo()),
                    () -> assertInstanceOf(ScheduleListItem.WeekHeader.class, items.get(5)),
                    () -> assertEquals("Weekly", ((ScheduleListItem.TaskRow) items.get(6)).task().getTitle()),
                    () -> assertTrue(((ScheduleListItem.TaskRow) items.get(6)).showDayInfo())
            );
        }

        @Test
        void buildMonthItems_emptyMonthProducesNoHeaders() {
            Locale en = Locale.ENGLISH;
            List<ScheduleListItem> items = ScheduleFragment.buildMonthItems(
                    YearMonth.of(2026, 8),
                    Map.of(),
                    List.of(),
                    WARSAW,
                    DateTimeFormatter.ofPattern("d", en),
                    DateTimeFormatter.ofPattern("MMMM", en),
                    DateTimeFormatter.ofPattern("LLLL yyyy", en),
                    en
            );

            assertTrue(items.isEmpty());
        }
    }

    @Nested
    class InitialScrollPositionTests {

        @ParameterizedTest(name = "explicit={0}, alreadyScrolled={1}, hasItems={2} -> shouldScroll={3}")
        @CsvSource({
                "false, false, true, true",
                "true, false, true, true",
                "true, true, true, true",
                "false, true, true, false",
                "false, false, false, false",
                "true, false, false, false",
                "true, true, false, false",
                "false, true, false, false"
        })
        void shouldScrollToTodayTarget_scrollsOnFirstNonEmptyLoadAndExplicitTodayRequests(
                boolean explicitScrollToToday,
                boolean hasScrolledToInitialPosition,
                boolean hasItems,
                boolean expectedScroll
        ) {
            assertEquals(
                    expectedScroll,
                    ScheduleFragment.shouldScrollToTodayTarget(
                            explicitScrollToToday,
                            hasScrolledToInitialPosition,
                            hasItems
                    )
            );
        }

        static Stream<Arguments> scrollTargetCases() {
            YearMonth may = YearMonth.of(2026, 5);
            YearMonth june = YearMonth.of(2026, 6);
            long todayStart = RecurrenceUtils.getStartOfDayMillis(LocalDate.of(2026, 5, 10), WARSAW);

            ScheduleListItem mayHeader = new ScheduleListItem.MonthHeader(may, "May 2026");
            ScheduleListItem juneHeader = new ScheduleListItem.MonthHeader(june, "June 2026");
            ScheduleListItem week19 = new ScheduleListItem.WeekHeader(may, 19, "4-10 May");
            ScheduleListItem week20 = new ScheduleListItem.WeekHeader(may, 20, "11-17 May");
            ScheduleListItem week23 = new ScheduleListItem.WeekHeader(june, 23, "1-7 June");

            ScheduleListItem pastTask = new ScheduleListItem.TaskRow(
                    new Task("Past", "", mayMillis(9, 14, 0), TaskConstants.RECURRENCE_NONE, 1), true);
            ScheduleListItem todayMorningTask = new ScheduleListItem.TaskRow(
                    new Task("Today morning", "", mayMillis(10, 8, 0), TaskConstants.RECURRENCE_NONE, 1), true);
            ScheduleListItem todayEveningTask = new ScheduleListItem.TaskRow(
                    new Task("Today evening", "", mayMillis(10, 20, 0), TaskConstants.RECURRENCE_NONE, 1), false);
            ScheduleListItem nextWeekTask = new ScheduleListItem.TaskRow(
                    new Task("Next week", "", mayMillis(12, 9, 0), TaskConstants.RECURRENCE_NONE, 1), true);
            long june2Millis = ZonedDateTime.of(2026, 6, 2, 10, 0, 0, 0, WARSAW)
                    .toInstant()
                    .toEpochMilli();
            ScheduleListItem nextMonthTask = new ScheduleListItem.TaskRow(
                    new Task("Next month", "", june2Millis, TaskConstants.RECURRENCE_NONE, 1), true);

            return Stream.of(
                    Arguments.of(
                            "Task on current day scrolls directly to today's task when mid-week",
                            List.of(mayHeader, week19, pastTask, todayMorningTask, todayEveningTask, week20, nextWeekTask),
                            todayStart,
                            3
                    ),
                    Arguments.of(
                            "No task today scrolls to nearest future task with its preceding week header",
                            List.of(mayHeader, week19, pastTask, week20, nextWeekTask),
                            todayStart,
                            3
                    ),
                    Arguments.of(
                            "Nearest future task in next month includes month and week headers",
                            List.of(mayHeader, week19, pastTask, juneHeader, week23, nextMonthTask),
                            todayStart,
                            3
                    ),
                    Arguments.of(
                            "Only past tasks returns list end position",
                            List.of(mayHeader, week19, pastTask),
                            todayStart,
                            3
                    ),
                    Arguments.of(
                            "Empty list returns 0",
                            List.of(),
                            todayStart,
                            0
                    )
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("scrollTargetCases")
        void resolveTodayScrollTarget_selectsTodayOrNearestFutureTask(
                String scenario,
                List<ScheduleListItem> items,
                long todayStartMillis,
                int expectedIndex
        ) {
            assertEquals(
                    expectedIndex,
                    ScheduleFragment.resolveTodayScrollTarget(items, todayStartMillis),
                    scenario
            );
        }
    }

    @Nested
    class SyncLoadingStateTests {

        @ParameterizedTest(name = "state={0}, driveMode={1} -> active={2}")
        @CsvSource(nullValues = "NULL", value = {
                "ENQUEUED, true, true",
                "RUNNING, true, true",
                "SUCCEEDED, true, false",
                "FAILED, true, false",
                "BLOCKED, true, false",
                "CANCELLED, true, false",
                "NULL, true, false",
                "ENQUEUED, false, false",
                "RUNNING, false, false",
                "NULL, false, false"
        })
        void isManualSyncActive_isTrueOnlyForActiveWorkInGoogleDriveMode(
                WorkInfo.State state,
                boolean isGoogleDriveMode,
                boolean expectedActive
        ) {
            assertEquals(
                    expectedActive,
                    ScheduleFragment.isManualSyncActive(state, isGoogleDriveMode)
            );
        }

        @ParameterizedTest(name = "hasItems={0}, initialPending={1}, syncInProgress={2} -> mode={3}")
        @CsvSource({
                "true, false, false, CONTENT",
                "true, false, true, CONTENT",
                "true, true, false, CONTENT",
                "true, true, true, CONTENT",
                "false, true, true, SYNC_LOADING",
                "false, false, true, SYNC_LOADING",
                "false, true, false, CONTENT",
                "false, false, false, EMPTY"
        })
        void resolveEmptyStateMode_distinguishesContentSyncLoadingAndEmpty(
                boolean hasItems,
                boolean isInitialLoadPending,
                boolean isSyncInProgress,
                ScheduleFragment.EmptyStateMode expectedMode
        ) {
            assertEquals(
                    expectedMode,
                    ScheduleFragment.resolveEmptyStateMode(hasItems, isInitialLoadPending, isSyncInProgress)
            );
        }
    }
}
