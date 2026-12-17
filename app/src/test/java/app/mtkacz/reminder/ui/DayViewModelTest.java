package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.annotation.NonNull;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import app.mtkacz.reminder.adapter.DayScheduleItem;
import app.mtkacz.reminder.adapter.TaskSelectionKey;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.FakeAppDatabase;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemoryTaskDao;
import app.mtkacz.reminder.testutil.InstantTaskExecutorExtension;
import app.mtkacz.reminder.ui.DayViewModel.DayUiState;
import app.mtkacz.reminder.util.PreferencesManager;

@ExtendWith(InstantTaskExecutorExtension.class)
class DayViewModelTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final LocalDate SAMPLE_DATE = LocalDate.of(2026, 6, 8);

    private InMemoryTaskDao dao;
    private PreferencesManager prefs;
    private TaskRepository repository;
    private DayViewModel viewModel;

    private static long millisAt(LocalDate date, int hour, int minute) {
        return ZonedDateTime.of(date.getYear(), date.getMonthValue(), date.getDayOfMonth(), hour, minute, 0, 0, WARSAW)
                .toInstant()
                .toEpochMilli();
    }

    @BeforeEach
    void setUp() {
        dao = new InMemoryTaskDao();
        FakeAppDatabase db = new FakeAppDatabase(dao);
        prefs = new PreferencesManager(new InMemorySharedPreferences());
        repository = new TaskRepository(
                db,
                prefs,
                new TaskRepository.AlarmScheduler() {
                    @Override
                    public void schedule(@NonNull Task task) {
                    }

                    @Override
                    public void cancel(@NonNull Task task) {
                    }
                },
                () -> {
                }
        );
        viewModel = new DayViewModel(repository, prefs, Runnable::run, WARSAW);
    }

    @Nested
    class HourlyTimelineBuilderTests {

        @Test
        void buildHourlyItems_withoutTasks_emits24EmptyHoursFrom00To23AndAnchorsAt06() {
            List<DayScheduleItem> items = DayScheduleItem.buildHourlyItems(SAMPLE_DATE, List.of(), WARSAW);

            assertAll(
                    () -> assertEquals(24, items.size()),
                    () -> assertTrue(items.stream().allMatch(item -> item instanceof DayScheduleItem.EmptyHour)),
                    () -> assertEquals(
                            IntStream.range(0, 24).boxed().toList(),
                            items.stream().map(DayScheduleItem::hour).toList()
                    ),
                    () -> assertEquals(6, DayScheduleItem.findFirstPositionForHour(items, DayScheduleItem.DEFAULT_START_HOUR))
            );
        }

        @Test
        void buildHourlyItems_groupsMultipleTasksInSameHourWithoutEmptyPlaceholdersAndShiftsStartPosition() {
            Task midnight = new Task("Midnight", "", millisAt(SAMPLE_DATE, 0, 15), TaskConstants.RECURRENCE_NONE, 1);
            midnight.setId(1);
            Task earlyFirst = new Task("03:10", "", millisAt(SAMPLE_DATE, 3, 10), TaskConstants.RECURRENCE_NONE, 1);
            earlyFirst.setId(2);
            Task earlySecond = new Task("03:45", "", millisAt(SAMPLE_DATE, 3, 45), TaskConstants.RECURRENCE_NONE, 1);
            earlySecond.setId(3);
            Task morningFirst = new Task("06:00", "", millisAt(SAMPLE_DATE, 6, 0), TaskConstants.RECURRENCE_NONE, 1);
            morningFirst.setId(4);
            Task morningSecond = new Task("06:30", "", millisAt(SAMPLE_DATE, 6, 30), TaskConstants.RECURRENCE_NONE, 1);
            morningSecond.setId(5);
            Task lateNight = new Task("23:59", "", millisAt(SAMPLE_DATE, 23, 59), TaskConstants.RECURRENCE_NONE, 1);
            lateNight.setId(6);

            List<DayScheduleItem> items = DayScheduleItem.buildHourlyItems(
                    SAMPLE_DATE,
                    List.of(midnight, earlyFirst, earlySecond, morningFirst, morningSecond, lateNight),
                    WARSAW
            );

            // 20 empty hours + 6 task rows = 26 items total (hours 0, 3, 6, 23 have tasks; no EmptyHour emitted for them)
            int pos06 = DayScheduleItem.findFirstPositionForHour(items, DayScheduleItem.DEFAULT_START_HOUR);

            assertAll(
                    () -> assertEquals(26, items.size()),
                    // Hour 0 has 1 task at index 0
                    () -> {
                        DayScheduleItem.TaskRow row = assertInstanceOf(DayScheduleItem.TaskRow.class, items.get(0));
                        assertEquals(0, row.hour());
                        assertTrue(row.showHourLabel());
                        assertEquals("Midnight", row.task().getTitle());
                    },
                    // Hours 1 and 2 are EmptyHour at indices 1 and 2
                    () -> assertEquals(new DayScheduleItem.EmptyHour(SAMPLE_DATE, 1), items.get(1)),
                    () -> assertEquals(new DayScheduleItem.EmptyHour(SAMPLE_DATE, 2), items.get(2)),
                    // Hour 3 has two tasks at indices 3 and 4; only first shows hour label
                    () -> {
                        DayScheduleItem.TaskRow firstIn3 = assertInstanceOf(DayScheduleItem.TaskRow.class, items.get(3));
                        DayScheduleItem.TaskRow secondIn3 = assertInstanceOf(DayScheduleItem.TaskRow.class, items.get(4));
                        assertTrue(firstIn3.showHourLabel());
                        assertFalse(secondIn3.showHourLabel());
                    },
                    // Hours 4 and 5 are at indices 5 and 6, so hour 6 starts at index 7 (shifted by +1 from extra task at 03:45)
                    () -> assertEquals(7, pos06),
                    () -> {
                        DayScheduleItem.TaskRow firstIn6 = assertInstanceOf(DayScheduleItem.TaskRow.class, items.get(pos06));
                        DayScheduleItem.TaskRow secondIn6 = assertInstanceOf(DayScheduleItem.TaskRow.class, items.get(pos06 + 1));
                        assertEquals(6, firstIn6.hour());
                        assertTrue(firstIn6.showHourLabel());
                        assertEquals("06:00", firstIn6.task().getTitle());
                        assertEquals(6, secondIn6.hour());
                        assertFalse(secondIn6.showHourLabel());
                        assertEquals("06:30", secondIn6.task().getTitle());
                    },
                    // Last item covers 23:59 in hour 23
                    () -> {
                        DayScheduleItem.TaskRow lastRow = assertInstanceOf(
                                DayScheduleItem.TaskRow.class,
                                items.get(items.size() - 1)
                        );
                        assertEquals(23, lastRow.hour());
                        assertTrue(lastRow.showHourLabel());
                        assertEquals("23:59", lastRow.task().getTitle());
                    }
            );
        }

        @ParameterizedTest(name = "hour {0} -> {1}")
        @CsvSource({
                "0, 00:00",
                "6, 06:00",
                "9, 09:00",
                "12, 12:00",
                "23, 23:00"
        })
        void formatHourLabel_formatsTwoDigit24HourClock(int hour, String expected) {
            assertEquals(expected, DayScheduleItem.formatHourLabel(hour));
        }

        @ParameterizedTest
        @ValueSource(ints = {-1, 24, 100})
        void formatHourLabel_rejectsOutOfRangeHours(int invalidHour) {
            assertThrows(IllegalArgumentException.class, () -> DayScheduleItem.formatHourLabel(invalidHour));
        }

        @ParameterizedTest(name = "targetHour={0} -> expectedIndex={1}")
        @CsvSource({
                "-5, 0",
                "0, 0",
                "6, 6",
                "23, 23",
                "30, 23"
        })
        void findFirstPositionForHour_clampsTargetToFullDayBounds(int targetHour, int expectedIndex) {
            List<DayScheduleItem> items = DayScheduleItem.buildHourlyItems(SAMPLE_DATE, List.of(), WARSAW);
            assertEquals(expectedIndex, DayScheduleItem.findFirstPositionForHour(items, targetHour));
        }
    }

    @Nested
    class ViewModelLoadingAndScrollAnchorTests {

        @Test
        void loadDay_combinesOneTimeAndRecurringTasksAndTriggersScrollOnlyWhenRequestedOrDateChanges() {
            Task morningOneTime = new Task("Dentist", "", millisAt(SAMPLE_DATE, 9, 30), TaskConstants.RECURRENCE_NONE, 1);
            dao.insert(morningOneTime);

            Task dailyStandup = new Task(
                    "Standup",
                    "",
                    millisAt(SAMPLE_DATE.minusDays(3), 6, 15),
                    TaskConstants.RECURRENCE_DAILY,
                    1
            );
            dao.insert(dailyStandup);

            viewModel.loadDay(SAMPLE_DATE, true);
            DayUiState initialState = viewModel.getUiState().getValue();
            assertNotNull(initialState);

            long firstToken = initialState.scrollTriggerToken();

            // Reloading same date with resetScrollToStartHour=false preserves scroll token
            viewModel.loadDay(SAMPLE_DATE, false);
            DayUiState refreshedSameDay = viewModel.getUiState().getValue();
            assertNotNull(refreshedSameDay);

            // Navigating to next day advances scroll token so UI anchors back at 06:00
            LocalDate nextDay = SAMPLE_DATE.plusDays(1);
            viewModel.loadDay(nextDay, false);
            DayUiState nextDayState = viewModel.getUiState().getValue();
            assertNotNull(nextDayState);

            assertAll(
                    () -> assertEquals(SAMPLE_DATE, initialState.date()),
                    () -> assertEquals(6, initialState.initialHourPosition()),
                    () -> assertTrue(firstToken > 0L),
                    () -> {
                        DayScheduleItem itemAt06 = initialState.items().get(6);
                        DayScheduleItem.TaskRow standupRow = assertInstanceOf(DayScheduleItem.TaskRow.class, itemAt06);
                        assertEquals("Standup", standupRow.task().getTitle());
                    },
                    () -> {
                        DayScheduleItem itemAt09 = initialState.items().get(9);
                        DayScheduleItem.TaskRow dentistRow = assertInstanceOf(DayScheduleItem.TaskRow.class, itemAt09);
                        assertEquals("Dentist", dentistRow.task().getTitle());
                    },
                    () -> assertEquals(firstToken, refreshedSameDay.scrollTriggerToken()),
                    () -> assertEquals(nextDay, nextDayState.date()),
                    () -> assertNotEquals(firstToken, nextDayState.scrollTriggerToken())
            );
        }

        @Test
        void applyBulkCompletion_updatesSelectedTasksEmitsFinishEventAndReloadsWithoutResettingScroll() {
            Task taskA = new Task("Task A", "", millisAt(SAMPLE_DATE, 8, 0), TaskConstants.RECURRENCE_NONE, 1);
            long idA = dao.insert(taskA);
            Task taskB = new Task("Task B", "", millisAt(SAMPLE_DATE, 14, 0), TaskConstants.RECURRENCE_NONE, 1);
            taskB.setCompleted(true);
            long idB = dao.insert(taskB);

            viewModel.loadDay(SAMPLE_DATE, true);
            DayUiState before = viewModel.getUiState().getValue();
            assertNotNull(before);
            long tokenBefore = before.scrollTriggerToken();

            // Select taskA (mark completed), unselect taskB (mark uncompleted)
            Set<TaskSelectionKey> selected = Set.of(new TaskSelectionKey((int) idA, taskA.getDateTime()));
            viewModel.applyBulkCompletion(before.items(), selected, SAMPLE_DATE);

            OneTimeEvent<Boolean> finishEvent = viewModel.getBulkCompletionFinishedEvent().getValue();
            DayUiState after = viewModel.getUiState().getValue();

            assertAll(
                    () -> assertNotNull(finishEvent),
                    () -> assertEquals(Boolean.TRUE, finishEvent.getContentIfNotHandled()),
                    () -> assertNotNull(after),
                    () -> assertEquals(tokenBefore, after.scrollTriggerToken()),
                    () -> {
                        DayScheduleItem.TaskRow rowA = assertInstanceOf(DayScheduleItem.TaskRow.class, after.items().get(8));
                        DayScheduleItem.TaskRow rowB = assertInstanceOf(DayScheduleItem.TaskRow.class, after.items().get(14));
                        assertTrue(rowA.task().isCompleted());
                        assertFalse(rowB.task().isCompleted());
                        assertEquals((int) idB, rowB.task().getId());
                    }
            );
        }
    }
}
