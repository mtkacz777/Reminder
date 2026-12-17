package app.mtkacz.reminder.adapter;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.YearMonth;
import java.util.List;
import java.util.stream.Stream;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;

class ListItemDiffTest {

    private static Task makeTask(
            int id,
            long dateTime,
            String title,
            String description,
            boolean completed,
            int backgroundColor,
            String recurrenceType
    ) {
        Task task = new Task(title, description, dateTime, recurrenceType, 1);
        task.setId(id);
        task.setCompleted(completed);
        task.setBackgroundColor(backgroundColor);
        return task;
    }

    @Nested
    class TaskListItemTests {

        @Test
        void buildDayRows_createsEmptyDayWhenNoTasksAndMarksOnlyFirstRowWithDayInfo() {
            long emptyTs = 1_700_000_000_000L;
            Task first = makeTask(1, emptyTs + 3_600_000L, "First", "", false, 0, TaskConstants.RECURRENCE_NONE);
            Task second = makeTask(2, emptyTs + 7_200_000L, "Second", "", false, 0, TaskConstants.RECURRENCE_NONE);

            List<TaskListItem> emptyRows = TaskListItem.buildDayRows(List.of(), emptyTs);
            List<TaskListItem> populatedRows = TaskListItem.buildDayRows(List.of(first, second), emptyTs);

            assertAll(
                    () -> assertEquals(List.of(new TaskListItem.EmptyDay(emptyTs)), emptyRows),
                    () -> assertEquals(2, populatedRows.size()),
                    () -> assertTrue(((TaskListItem.TaskRow) populatedRows.get(0)).showDayInfo()),
                    () -> assertFalse(((TaskListItem.TaskRow) populatedRows.get(1)).showDayInfo())
            );
        }

        static Stream<Arguments> diffCases() {
            long t1 = 1_700_000_000_000L;
            long t2 = 1_700_086_400_000L;

            Task base = makeTask(10, t1, "Call", "Notes", false, 0, TaskConstants.RECURRENCE_DAILY);
            Task identicalCopy = makeTask(10, t1, "Call", "Notes", false, 0, TaskConstants.RECURRENCE_DAILY);
            Task completedCopy = makeTask(10, t1, "Call", "Notes", true, 0, TaskConstants.RECURRENCE_DAILY);
            Task recoloredCopy = makeTask(10, t1, "Call", "Notes", false, 0xFF123456, TaskConstants.RECURRENCE_DAILY);
            Task renamedCopy = makeTask(10, t1, "Renamed", "Notes", false, 0, TaskConstants.RECURRENCE_DAILY);
            Task nextDayOccurrence = makeTask(10, t2, "Call", "Notes", false, 0, TaskConstants.RECURRENCE_DAILY);

            return Stream.of(
                    Arguments.of("Identical row matches item and contents",
                            new TaskListItem.TaskRow(base, true),
                            new TaskListItem.TaskRow(identicalCopy, true),
                            true, true),
                    Arguments.of("Changing showDayInfo keeps same item identity but invalidates contents",
                            new TaskListItem.TaskRow(base, false),
                            new TaskListItem.TaskRow(identicalCopy, true),
                            true, false),
                    Arguments.of("Completion toggle keeps same item identity but invalidates contents",
                            new TaskListItem.TaskRow(base, true),
                            new TaskListItem.TaskRow(completedCopy, true),
                            true, false),
                    Arguments.of("Color change keeps same item identity but invalidates contents",
                            new TaskListItem.TaskRow(base, true),
                            new TaskListItem.TaskRow(recoloredCopy, true),
                            true, false),
                    Arguments.of("Title edit keeps same item identity but invalidates contents",
                            new TaskListItem.TaskRow(base, true),
                            new TaskListItem.TaskRow(renamedCopy, true),
                            true, false),
                    Arguments.of("Different occurrence timestamp of same recurring task is a distinct item",
                            new TaskListItem.TaskRow(base, true),
                            new TaskListItem.TaskRow(nextDayOccurrence, true),
                            false, false),
                    Arguments.of("EmptyDay with same timestamp matches item and contents",
                            new TaskListItem.EmptyDay(t1),
                            new TaskListItem.EmptyDay(t1),
                            true, true),
                    Arguments.of("EmptyDay with different timestamp is a distinct item",
                            new TaskListItem.EmptyDay(t1),
                            new TaskListItem.EmptyDay(t2),
                            false, false),
                    Arguments.of("EmptyDay vs TaskRow are distinct items",
                            new TaskListItem.EmptyDay(t1),
                            new TaskListItem.TaskRow(base, true),
                            false, false)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("diffCases")
        void diffCallback_evaluatesItemIdentityAndVisualEquality(
                String scenario,
                TaskListItem oldItem,
                TaskListItem newItem,
                boolean expectedSameItem,
                boolean expectedSameContent
        ) {
            assertAll(
                    scenario,
                    () -> assertEquals(expectedSameItem,
                            TaskListItem.DIFF_CALLBACK.areItemsTheSame(oldItem, newItem)),
                    () -> assertEquals(expectedSameContent,
                            TaskListItem.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem))
            );
        }
    }

    @Nested
    class ScheduleListItemTests {

        static Stream<Arguments> scheduleDiffCases() {
            YearMonth may = YearMonth.of(2026, 5);
            YearMonth june = YearMonth.of(2026, 6);
            Task t1 = makeTask(5, 1_700_000_000_000L, "Sync", "", false, 0, TaskConstants.RECURRENCE_NONE);
            Task t1Done = makeTask(5, 1_700_000_000_000L, "Sync", "", true, 0, TaskConstants.RECURRENCE_NONE);

            return Stream.of(
                    Arguments.of("Same MonthHeader matches",
                            new ScheduleListItem.MonthHeader(may, "Maj 2026"),
                            new ScheduleListItem.MonthHeader(may, "Maj 2026"),
                            true, true),
                    Arguments.of("MonthHeader title change keeps identity and refreshes content",
                            new ScheduleListItem.MonthHeader(may, "May 2026"),
                            new ScheduleListItem.MonthHeader(may, "Maj 2026"),
                            true, false),
                    Arguments.of("Different MonthHeaders are distinct items",
                            new ScheduleListItem.MonthHeader(may, "Maj 2026"),
                            new ScheduleListItem.MonthHeader(june, "Czerwiec 2026"),
                            false, false),
                    Arguments.of("Same weekNumber across month boundary stays distinct by month",
                            new ScheduleListItem.WeekHeader(may, 22, "25-31 May"),
                            new ScheduleListItem.WeekHeader(june, 22, "1-7 June"),
                            false, false),
                    Arguments.of("WeekHeader dateRange update within same month invalidates content only",
                            new ScheduleListItem.WeekHeader(may, 22, "old"),
                            new ScheduleListItem.WeekHeader(may, 22, "new"),
                            true, false),
                    Arguments.of("PastInfo banners always match",
                            new ScheduleListItem.PastInfo(),
                            new ScheduleListItem.PastInfo(),
                            true, true),
                    Arguments.of("Schedule TaskRow detects completion state change",
                            new ScheduleListItem.TaskRow(t1, true),
                            new ScheduleListItem.TaskRow(t1Done, true),
                            true, false)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("scheduleDiffCases")
        void diffCallback_evaluatesScheduleHeadersBannersAndTasks(
                String scenario,
                ScheduleListItem oldItem,
                ScheduleListItem newItem,
                boolean expectedSameItem,
                boolean expectedSameContent
        ) {
            assertAll(
                    scenario,
                    () -> assertEquals(expectedSameItem,
                            ScheduleListItem.DIFF_CALLBACK.areItemsTheSame(oldItem, newItem)),
                    () -> assertEquals(expectedSameContent,
                            ScheduleListItem.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem))
            );
        }
    }

    @Nested
    class DayScheduleItemTests {

        static Stream<Arguments> dayScheduleDiffCases() {
            java.time.LocalDate d1 = java.time.LocalDate.of(2026, 6, 8);
            java.time.LocalDate d2 = java.time.LocalDate.of(2026, 6, 9);
            long t1 = 1_700_000_000_000L;
            long t2 = 1_700_086_400_000L;
            Task base = makeTask(11, t1, "Workout", "", false, 0, TaskConstants.RECURRENCE_NONE);
            Task sameCopy = makeTask(11, t1, "Workout", "", false, 0, TaskConstants.RECURRENCE_NONE);
            Task doneCopy = makeTask(11, t1, "Workout", "", true, 0, TaskConstants.RECURRENCE_NONE);
            Task otherOccurrence = makeTask(11, t2, "Workout", "", false, 0, TaskConstants.RECURRENCE_DAILY);

            return Stream.of(
                    Arguments.of("Same EmptyHour on same date matches item and contents",
                            new DayScheduleItem.EmptyHour(d1, 6),
                            new DayScheduleItem.EmptyHour(d1, 6),
                            true, true),
                    Arguments.of("EmptyHour with different hour is a distinct item",
                            new DayScheduleItem.EmptyHour(d1, 6),
                            new DayScheduleItem.EmptyHour(d1, 7),
                            false, false),
                    Arguments.of("EmptyHour on different date is a distinct item",
                            new DayScheduleItem.EmptyHour(d1, 6),
                            new DayScheduleItem.EmptyHour(d2, 6),
                            false, false),
                    Arguments.of("Identical DayScheduleItem.TaskRow matches item and contents",
                            new DayScheduleItem.TaskRow(d1, 8, base, true),
                            new DayScheduleItem.TaskRow(d1, 8, sameCopy, true),
                            true, true),
                    Arguments.of("Changing showHourLabel keeps identity and invalidates contents",
                            new DayScheduleItem.TaskRow(d1, 8, base, true),
                            new DayScheduleItem.TaskRow(d1, 8, sameCopy, false),
                            true, false),
                    Arguments.of("Completing task keeps identity and invalidates contents",
                            new DayScheduleItem.TaskRow(d1, 8, base, true),
                            new DayScheduleItem.TaskRow(d1, 8, doneCopy, true),
                            true, false),
                    Arguments.of("Different occurrence timestamp is a distinct item",
                            new DayScheduleItem.TaskRow(d1, 8, base, true),
                            new DayScheduleItem.TaskRow(d2, 8, otherOccurrence, true),
                            false, false),
                    Arguments.of("EmptyHour vs TaskRow are distinct items",
                            new DayScheduleItem.EmptyHour(d1, 8),
                            new DayScheduleItem.TaskRow(d1, 8, base, true),
                            false, false)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("dayScheduleDiffCases")
        void diffCallback_evaluatesDayScheduleItems(
                String scenario,
                DayScheduleItem oldItem,
                DayScheduleItem newItem,
                boolean expectedSameItem,
                boolean expectedSameContent
        ) {
            assertAll(
                    scenario,
                    () -> assertEquals(expectedSameItem,
                            DayScheduleItem.DIFF_CALLBACK.areItemsTheSame(oldItem, newItem)),
                    () -> assertEquals(expectedSameContent,
                            DayScheduleItem.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem))
            );
        }
    }
}
