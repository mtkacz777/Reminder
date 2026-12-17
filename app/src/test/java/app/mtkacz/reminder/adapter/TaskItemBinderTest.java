package app.mtkacz.reminder.adapter;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import android.graphics.Paint;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.stream.Stream;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;

class TaskItemBinderTest {

    private static long localEpochMillis(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
    }

    private static Task createTask(int id, long dateTime) {
        Task task = new Task("Task " + id, "", dateTime, TaskConstants.RECURRENCE_NONE, 1);
        task.setId(id);
        return task;
    }

    @Nested
    class RecurrenceLabelResTests {

        static Stream<Arguments> recurrenceLabelCases() {
            return Stream.of(
                    Arguments.of(TaskConstants.RECURRENCE_DAILY, R.string.recurrence_daily_lower),
                    Arguments.of(TaskConstants.RECURRENCE_WEEKLY, R.string.recurrence_weekly_lower),
                    Arguments.of(TaskConstants.RECURRENCE_MONTHLY, R.string.recurrence_monthly_lower),
                    Arguments.of(TaskConstants.RECURRENCE_YEARLY, R.string.recurrence_yearly_lower),
                    Arguments.of(TaskConstants.RECURRENCE_NONE, 0),
                    Arguments.of(null, 0),
                    Arguments.of("", 0),
                    Arguments.of("UNKNOWN", 0)
            );
        }

        @ParameterizedTest
        @MethodSource("recurrenceLabelCases")
        void recurrenceLabelResMapsSupportedTypesAndReturnsZeroOtherwise(
                String recurrenceType,
                int expectedStringRes
        ) {
            assertEquals(expectedStringRes, TaskItemBinder.recurrenceLabelRes(recurrenceType));
        }
    }

    @Nested
    class DayInfoGroupingTests {

        static Stream<Arguments> timestampComparisonCases() {
            long may10Morning = localEpochMillis(2026, 5, 10, 8, 0);
            long may10Late = localEpochMillis(2026, 5, 10, 23, 59);
            long may11Midnight = localEpochMillis(2026, 5, 11, 0, 1);
            long nextYearMay10 = localEpochMillis(2027, 5, 10, 8, 0);

            return Stream.of(
                    Arguments.of("Null previous timestamp shows header", may10Morning, null, true),
                    Arguments.of("Same day different hours hides header", may10Late, may10Morning, false),
                    Arguments.of("Consecutive days across midnight shows header", may11Midnight, may10Late, true),
                    Arguments.of("Same calendar day in different year shows header", nextYearMay10, may10Morning, true)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("timestampComparisonCases")
        void shouldShowDayInfoComparesCalendarDaysInSystemZone(
                String scenario,
                long currentTimestamp,
                Long previousTimestamp,
                boolean expectedShow
        ) {
            assertEquals(expectedShow, TaskItemBinder.shouldShowDayInfo(currentTimestamp, previousTimestamp), scenario);
        }

        static Stream<Arguments> adapterPositionCases() {
            long day1Early = localEpochMillis(2026, 6, 1, 9, 0);
            long day1Evening = localEpochMillis(2026, 6, 1, 20, 30);
            long day2Morning = localEpochMillis(2026, 6, 2, 8, 0);

            Task day1Task1 = createTask(1, day1Early);
            Task day1Task2 = createTask(2, day1Evening);
            Task day2Task = createTask(3, day2Morning);
            YearMonth june = YearMonth.of(2026, 6);

            return Stream.of(
                    Arguments.of("Position 0 always shows day info", List.of(day1Task1), 0, true),
                    Arguments.of("Negative index safely returns true", List.of(day1Task1), -1, true),
                    Arguments.of("Index out of bounds safely returns true", List.of(day1Task1), 1, true),
                    Arguments.of("Task after Task on same day hides day info",
                            List.of(day1Task1, day1Task2), 1, false),
                    Arguments.of("Task after Task on different day shows day info",
                            List.of(day1Task1, day2Task), 1, true),
                    Arguments.of("TaskRow after EmptyDay on same day hides day info",
                            List.of(new TaskListItem.EmptyDay(day1Early),
                                    new TaskListItem.TaskRow(day1Task2, false)), 1, false),
                    Arguments.of("TaskRow after EmptyDay on different day shows day info",
                            List.of(new TaskListItem.EmptyDay(day1Early),
                                    new TaskListItem.TaskRow(day2Task, true)), 1, true),
                    Arguments.of("Schedule TaskRow after MonthHeader shows day info",
                            List.of(new ScheduleListItem.MonthHeader(june, "June 2026"),
                                    new ScheduleListItem.TaskRow(day1Task1, true)), 1, true),
                    Arguments.of("Schedule TaskRow after WeekHeader shows day info",
                            List.of(new ScheduleListItem.WeekHeader(june, 23, "1-7 June"),
                                    new ScheduleListItem.TaskRow(day1Task1, true)), 1, true),
                    Arguments.of("Schedule TaskRow after PastInfo shows day info",
                            List.of(new ScheduleListItem.PastInfo(),
                                    new ScheduleListItem.TaskRow(day1Task1, true)), 1, true),
                    Arguments.of("EmptyDay after TaskRow on same day hides day info",
                            List.of(new TaskListItem.TaskRow(day1Task1, true),
                                    new TaskListItem.EmptyDay(day1Evening)), 1, false),
                    Arguments.of("EmptyDay after TaskRow on different day shows day info",
                            List.of(new TaskListItem.TaskRow(day1Task1, true),
                                    new TaskListItem.EmptyDay(day2Morning)), 1, true)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("adapterPositionCases")
        void shouldShowDayInfoHandlesMixedAdapterItemsAndBounds(
                String scenario,
                List<Object> items,
                int position,
                boolean expectedShow
        ) {
            assertEquals(expectedShow, TaskItemBinder.shouldShowDayInfo(items, position), scenario);
        }
    }

    @Nested
    class CompletionVisualStateTests {

        @ParameterizedTest(name = "completed={0} -> alpha={1}")
        @CsvSource({
                "true, 0.5",
                "false, 1.0"
        })
        void resolveTaskContentAlphaReturnsExpectedAlpha(boolean completed, float expectedAlpha) {
            assertEquals(expectedAlpha, TaskItemBinder.resolveTaskContentAlpha(completed), 0.0001f);
        }

        static Stream<Arguments> paintFlagsCases() {
            int baseFlags = Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG;
            int struckFlags = baseFlags | Paint.STRIKE_THRU_TEXT_FLAG;
            return Stream.of(
                    Arguments.of("Active to completed adds strike-through while preserving flags",
                            baseFlags, true, struckFlags),
                    Arguments.of("Completed to completed is idempotent",
                            struckFlags, true, struckFlags),
                    Arguments.of("Completed to active clears strike-through while preserving flags",
                            struckFlags, false, baseFlags),
                    Arguments.of("Active to active leaves flags unchanged",
                            baseFlags, false, baseFlags),
                    Arguments.of("Zero flags to completed sets only strike-through",
                            0, true, Paint.STRIKE_THRU_TEXT_FLAG),
                    Arguments.of("Only strike-through to active resets to zero",
                            Paint.STRIKE_THRU_TEXT_FLAG, false, 0)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("paintFlagsCases")
        void resolveTitlePaintFlagsTogglesStrikeThroughWithoutAffectingOtherFlags(
                String scenario,
                int initialFlags,
                boolean completed,
                int expectedFlags
        ) {
            int actual = TaskItemBinder.resolveTitlePaintFlags(initialFlags, completed);
            assertAll(scenario,
                    () -> assertEquals(expectedFlags, actual),
                    () -> assertEquals(
                            completed,
                            (actual & Paint.STRIKE_THRU_TEXT_FLAG) != 0,
                            "Strike-through bit state"
                    ));
        }
    }
}
