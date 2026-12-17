package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.annotation.NonNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.FakeAppDatabase;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemoryTaskDao;
import app.mtkacz.reminder.testutil.InstantTaskExecutorExtension;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

@ExtendWith(InstantTaskExecutorExtension.class)
class TaskViewViewModelTest {

    private InMemoryTaskDao dao;
    private TaskViewViewModel viewModel;

    @BeforeEach
    void setUp() {
        TaskRepository.consumePendingDeleteUndo();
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
        viewModel = new TaskViewViewModel(repository, Runnable::run);
    }

    @AfterEach
    void tearDown() {
        TaskRepository.consumePendingDeleteUndo();
    }

    @Nested
    class LoadTaskTests {

        @Test
        void invalidTaskIdEmitsNavigateBackEvent() {
            viewModel.setTarget(-1, 0L);

            OneTimeEvent<Boolean> event = viewModel.getNavigateBackEvent().getValue();
            assertNotNull(event);
            assertEquals(Boolean.TRUE, event.getContentIfNotHandled());
            assertNull(viewModel.getTask().getValue());
        }

        @Test
        void missingTaskEmitsNavigateBackEvent() {
            viewModel.setTarget(999, 0L);
            viewModel.loadTask();

            OneTimeEvent<Boolean> event = viewModel.getNavigateBackEvent().getValue();
            assertNotNull(event);
            assertEquals(Boolean.TRUE, event.getContentIfNotHandled());
            assertNull(viewModel.getTask().getValue());
        }

        @Test
        void loadsOneTimeTaskDirectly() {
            Task task = new Task("Dentist", "Room 5", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1);
            dao.insert(task);

            viewModel.setTarget(task.getId(), 0L);
            viewModel.loadTask();

            Task loaded = viewModel.getTask().getValue();
            assertNotNull(loaded);
            assertAll(
                    () -> assertEquals(task.getId(), loaded.getId()),
                    () -> assertEquals("Dentist", loaded.getTitle()),
                    () -> assertEquals(1_700_000_000_000L, loaded.getDateTime())
            );
        }

        @Test
        void projectsRecurringOccurrenceDateAndCompletionState() {
            long baseDate = ZonedDateTime.of(2026, 6, 10, 9, 0, 0, 0, ZoneId.systemDefault())
                    .toInstant().toEpochMilli();
            long occurrenceDate = ZonedDateTime.of(2026, 6, 11, 9, 0, 0, 0, ZoneId.systemDefault())
                    .toInstant().toEpochMilli();
            Task recurring = new Task("Standup", "", baseDate, TaskConstants.RECURRENCE_DAILY, 1);
            recurring.setCompletedDates(RecurrenceUtils.addDateToCsv("", occurrenceDate));
            dao.insert(recurring);

            viewModel.setTarget(recurring.getId(), occurrenceDate);
            viewModel.loadTask();

            Task loaded = viewModel.getTask().getValue();
            assertNotNull(loaded);
            assertAll(
                    () -> assertEquals(occurrenceDate, loaded.getDateTime()),
                    () -> assertTrue(loaded.isCompleted())
            );
        }
    }

    @Nested
    class ToggleCompletionTests {

        @Test
        void togglesOneTimeTaskCompletionAndReloads() {
            Task task = new Task("Submit report", "", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1);
            dao.insert(task);

            viewModel.setTarget(task.getId(), 0L);
            viewModel.loadTask();
            Task initial = viewModel.getTask().getValue();
            assertNotNull(initial);
            assertFalse(initial.isCompleted());

            viewModel.toggleCompletion();
            Task completed = viewModel.getTask().getValue();
            assertNotNull(completed);
            assertAll(
                    () -> assertTrue(completed.isCompleted()),
                    () -> assertTrue(dao.getTaskById(task.getId()).isCompleted())
            );

            viewModel.toggleCompletion();
            Task active = viewModel.getTask().getValue();
            assertNotNull(active);
            assertFalse(active.isCompleted());
        }

        @Test
        void togglesRecurringOccurrenceCompletionAndReloads() {
            long baseDate = 1_700_000_000_000L;
            long occurrenceDate = 1_700_086_400_000L;
            Task recurring = new Task("Workout", "", baseDate, TaskConstants.RECURRENCE_DAILY, 1);
            dao.insert(recurring);

            viewModel.setTarget(recurring.getId(), occurrenceDate);
            viewModel.loadTask();
            Task initial = viewModel.getTask().getValue();
            assertNotNull(initial);
            assertFalse(initial.isCompleted());

            viewModel.toggleCompletion();
            Task completed = viewModel.getTask().getValue();
            assertNotNull(completed);
            assertAll(
                    () -> assertTrue(completed.isCompleted()),
                    () -> assertTrue(RecurrenceUtils.isOccurrenceCompleted(dao.getTaskById(recurring.getId()), occurrenceDate))
            );
        }
    }

    @Nested
    class DeleteTaskTests {

        @Test
        void deletesWholeTaskStoresUndoSnapshotAndNavigatesBack() {
            Task task = new Task("Delete me", "", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1);
            dao.insert(task);

            viewModel.setTarget(task.getId(), 0L);
            viewModel.loadTask();
            viewModel.deleteTask(task.getId(), 0L, true);

            TaskRepository.DeleteUndoSnapshot undo = TaskRepository.consumePendingDeleteUndo();
            OneTimeEvent<Boolean> backEvent = viewModel.getNavigateBackEvent().getValue();
            assertNotNull(undo);
            assertNotNull(backEvent);
            assertAll(
                    () -> assertNull(dao.getTaskById(task.getId())),
                    () -> assertTrue(undo.deletedWholeTask()),
                    () -> assertEquals("Delete me", undo.taskSnapshot().getTitle()),
                    () -> assertEquals(Boolean.TRUE, backEvent.getContentIfNotHandled())
            );
        }

        @Test
        void excludesSingleOccurrenceUsingLoadedTaskDateWhenOccurrenceDateZero() {
            long baseDate = 1_700_000_000_000L;
            Task recurring = new Task("Daily", "", baseDate, TaskConstants.RECURRENCE_DAILY, 1);
            dao.insert(recurring);

            viewModel.setTarget(recurring.getId(), 0L);
            viewModel.loadTask();
            viewModel.deleteTask(recurring.getId(), 0L, false);

            Task updated = dao.getTaskById(recurring.getId());
            TaskRepository.DeleteUndoSnapshot undo = TaskRepository.consumePendingDeleteUndo();
            OneTimeEvent<Boolean> backEvent = viewModel.getNavigateBackEvent().getValue();
            assertNotNull(updated);
            assertNotNull(undo);
            assertNotNull(backEvent);
            assertAll(
                    () -> assertFalse(RecurrenceUtils.isTaskOccurringOn(updated, RecurrenceUtils.toLocalDate(baseDate))),
                    () -> assertFalse(updated.getExcludedDates().isEmpty()),
                    () -> assertFalse(undo.deletedWholeTask()),
                    () -> assertEquals(baseDate, undo.excludedOccurrenceMillis()),
                    () -> assertEquals(Boolean.TRUE, backEvent.getContentIfNotHandled())
            );
        }
    }
}
