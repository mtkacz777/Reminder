package app.mtkacz.reminder.adapter;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import app.mtkacz.reminder.data.Task;

class TaskSelectionKeyTest {

    @Nested
    class KeyEqualityTests {

        @ParameterizedTest
        @CsvSource({
                "1, 1700000000000, 1, 1700000000000, true",
                "7, 1700000000000, 7, 1700086400000, false",
                "7, 1700000000000, 8, 1700000000000, false",
                "0, 0, 0, 0, true"
        })
        void keysMatchByTaskIdAndOccurrenceDateAcrossDistinctTaskInstances(
                int idA,
                long dateA,
                int idB,
                long dateB,
                boolean expectedEqual
        ) {
            Task first = new Task("Task A", "Desc A", dateA, "DAILY", 1);
            first.setId(idA);
            Task second = new Task("Task B", "Desc B", dateB, "DAILY", 1);
            second.setId(idB);

            TaskSelectionKey keyA = TaskSelectionKey.of(first);
            TaskSelectionKey keyB = TaskSelectionKey.of(second);

            if (expectedEqual) {
                assertAll(
                        () -> assertEquals(keyA, keyB),
                        () -> assertEquals(keyA.hashCode(), keyB.hashCode()),
                        () -> assertEquals(idA, keyA.taskId()),
                        () -> assertEquals(dateA, keyA.occurrenceDate())
                );
            } else {
                assertNotEquals(keyA, keyB);
            }
        }
    }

    @Nested
    class BulkToggleSnapshotTests {

        private static Task createTask(int id, long dateTime, boolean completed) {
            Task task = new Task("Title " + id, "", dateTime, "DAILY", 1);
            task.setId(id);
            task.setCompleted(completed);
            return task;
        }

        static Stream<Arguments> bulkToggleCases() {
            long day1 = 1_700_000_000_000L;
            long day2 = 1_700_086_400_000L;

            Task t1Active = createTask(1, day1, false);
            Task t2Done = createTask(2, day1, true);
            Task recurringDay1 = createTask(10, day1, false);
            Task recurringDay2 = createTask(10, day2, false);

            return Stream.of(
                    // Selecting active task -> completes it; keeping completed task selected -> no-op
                    Arguments.of(
                            List.of(t1Active, t2Done),
                            Set.of(TaskSelectionKey.of(t1Active), TaskSelectionKey.of(t2Done)),
                            List.of(1),
                            List.of(true)
                    ),
                    // Deselecting previously completed task -> marks active; active stays unselected -> no-op
                    Arguments.of(
                            List.of(t1Active, t2Done),
                            Set.of(),
                            List.of(2),
                            List.of(false)
                    ),
                    // Non-task items are ignored and recurring occurrences are isolated by date
                    Arguments.of(
                            List.of(
                                    new ScheduleListItem.MonthHeader(YearMonth.of(2026, 1), "January 2026"),
                                    new TaskListItem.EmptyDay(day1),
                                    new ScheduleListItem.PastInfo(),
                                    new ScheduleListItem.WeekHeader(YearMonth.of(2026, 1), 1, "1-7 Jan"),
                                    new ScheduleListItem.TaskRow(recurringDay1, true),
                                    new ScheduleListItem.TaskRow(recurringDay2, true)
                            ),
                            Set.of(new TaskSelectionKey(10, day2)),
                            List.of(10),
                            List.of(true)
                    ),
                    // Typed TaskListItem rows work identically to raw Task entries
                    Arguments.of(
                            List.of(
                                    new TaskListItem.TaskRow(recurringDay1, true),
                                    new TaskListItem.TaskRow(recurringDay2, true)
                            ),
                            Set.of(TaskSelectionKey.of(createTask(10, day1, false))),
                            List.of(10),
                            List.of(true)
                    ),
                    // Typed DayScheduleItem rows extract tasks while ignoring EmptyHour slots
                    Arguments.of(
                            List.of(
                                    new DayScheduleItem.EmptyHour(java.time.LocalDate.of(2026, 6, 8), 5),
                                    new DayScheduleItem.TaskRow(java.time.LocalDate.of(2026, 6, 8), 6, t1Active, true),
                                    new DayScheduleItem.TaskRow(java.time.LocalDate.of(2026, 6, 8), 7, t2Done, true)
                            ),
                            Set.of(TaskSelectionKey.of(t1Active)),
                            List.of(1, 2),
                            List.of(true, false)
                    )
            );
        }

        @ParameterizedTest
        @MethodSource("bulkToggleCases")
        void buildBulkToggleTargetsComputesMinimalChangedSetAndIgnoresNonTasks(
                List<Object> items,
                Set<TaskSelectionKey> selectedKeys,
                List<Integer> expectedIds,
                List<Boolean> expectedCompletedFlags
        ) {
            List<TaskSelectionKey.BulkToggleTarget> targets =
                    TaskSelectionKey.buildBulkToggleTargets(items, selectedKeys);

            assertAll(
                    () -> assertEquals(
                            expectedIds,
                            targets.stream().map(target -> target.task().getId()).toList()
                    ),
                    () -> assertEquals(
                            expectedCompletedFlags,
                            targets.stream().map(TaskSelectionKey.BulkToggleTarget::shouldBeCompleted).toList()
                    )
            );
        }

        @Test
        void snapshotIsUnmodifiableAndIsolatedFromSubsequentCallerMutations() {
            long day1 = 1_700_000_000_000L;
            long day2 = 1_700_086_400_000L;
            Task taskA = createTask(1, day1, false);
            Task taskB = createTask(1, day2, false);

            List<Object> mutableItems = new ArrayList<>(List.of(taskA));
            Set<TaskSelectionKey> mutableKeys = new HashSet<>(Set.of(new TaskSelectionKey(1, day1)));

            List<TaskSelectionKey.BulkToggleTarget> snapshot =
                    TaskSelectionKey.buildBulkToggleTargets(mutableItems, mutableKeys);

            mutableItems.add(taskB);
            mutableKeys.clear();

            assertAll(
                    () -> assertEquals(1, snapshot.size()),
                    () -> assertEquals(day1, snapshot.get(0).task().getDateTime()),
                    () -> assertTrue(snapshot.get(0).shouldBeCompleted()),
                    () -> assertThrows(UnsupportedOperationException.class, snapshot::clear)
            );
        }
    }
}
