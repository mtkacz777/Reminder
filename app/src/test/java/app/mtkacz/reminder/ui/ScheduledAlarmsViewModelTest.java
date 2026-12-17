package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.annotation.NonNull;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.FakeAppDatabase;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemoryTaskDao;
import app.mtkacz.reminder.testutil.InstantTaskExecutorExtension;
import app.mtkacz.reminder.ui.ScheduledAlarmsViewModel.AlarmInfo;
import app.mtkacz.reminder.util.PreferencesManager;

@ExtendWith(InstantTaskExecutorExtension.class)
class ScheduledAlarmsViewModelTest {

    private InMemoryTaskDao dao;
    private AtomicInteger rescheduleCount;
    private long fixedNowMillis;
    private ScheduledAlarmsViewModel viewModel;

    private static long localMillis(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
    }

    @BeforeEach
    void setUp() {
        dao = new InMemoryTaskDao();
        FakeAppDatabase db = new FakeAppDatabase(dao);
        PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
        TaskRepository repository = new TaskRepository(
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
        rescheduleCount = new AtomicInteger(0);
        fixedNowMillis = localMillis(2026, 6, 10, 12, 0);
        viewModel = new ScheduledAlarmsViewModel(
                repository,
                Runnable::run,
                rescheduleCount::incrementAndGet,
                () -> fixedNowMillis
        );
    }

    @Nested
    class LoadScheduledAlarmsTests {

        @Test
        void postsEmptyListWhenNoActiveReminderTasksExist() {
            viewModel.loadScheduledAlarms("MAIN", "EARLY");

            List<AlarmInfo> loaded = viewModel.getAlarms().getValue();
            assertNotNull(loaded);
            assertTrue(loaded.isEmpty());
        }

        @Test
        void loadsAndSortsUpcomingMainAndEarlyAlarmsFromRepository() {
            Task taskA = new Task("Flight", "", localMillis(2026, 6, 15, 9, 0), TaskConstants.RECURRENCE_NONE, 1);
            taskA.setReminderType(TaskConstants.REMINDER_DAY_BEFORE);
            dao.insert(taskA);

            Task taskB = new Task("Call", "", localMillis(2026, 6, 11, 10, 0), TaskConstants.RECURRENCE_NONE, 1);
            taskB.setReminderType(TaskConstants.REMINDER_AT_TIME);
            dao.insert(taskB);

            viewModel.loadScheduledAlarms("MAIN", "EARLY");

            List<AlarmInfo> loaded = viewModel.getAlarms().getValue();
            assertNotNull(loaded);
            assertAll(
                    () -> assertEquals(3, loaded.size()),
                    () -> assertEquals(new AlarmInfo("Call", localMillis(2026, 6, 11, 10, 0), "MAIN"), loaded.get(0)),
                    () -> assertEquals(new AlarmInfo("Flight", localMillis(2026, 6, 14, 9, 0), "EARLY"), loaded.get(1)),
                    () -> assertEquals(new AlarmInfo("Flight", localMillis(2026, 6, 15, 9, 0), "MAIN"), loaded.get(2))
            );
        }
    }

    @Nested
    class ExactAlarmPermissionTests {

        @ParameterizedTest
        @CsvSource({
                "false, true, 1, true",
                "false, false, 0, false",
                "true, true, 0, false",
                "true, false, 0, false"
        })
        void permissionCheckReschedulesAndEmitsSnackbarOnlyOnDeniedToGrantedTransition(
                boolean initialGranted,
                boolean resumedGranted,
                int expectedReschedules,
                boolean expectSnackbarEvent
        ) {
            viewModel.initializeExactAlarmState(initialGranted);
            viewModel.onExactAlarmPermissionChecked(resumedGranted);

            OneTimeEvent<Boolean> event = viewModel.getExactAlarmGrantedSnackbarEvent().getValue();
            assertAll(
                    () -> assertEquals(expectedReschedules, rescheduleCount.get()),
                    () -> assertEquals(resumedGranted, viewModel.getExactAlarmGranted().getValue()),
                    () -> {
                        if (expectSnackbarEvent) {
                            assertNotNull(event);
                            assertEquals(Boolean.TRUE, event.getContentIfNotHandled());
                            assertNull(event.getContentIfNotHandled());
                        } else {
                            assertNull(event);
                        }
                    }
            );
        }

        @Test
        void repeatedInitializeExactAlarmStateDoesNotOverwriteTrackedState() {
            viewModel.initializeExactAlarmState(false);
            viewModel.initializeExactAlarmState(true);

            viewModel.onExactAlarmPermissionChecked(true);

            assertEquals(1, rescheduleCount.get());
        }
    }
}
