package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.annotation.NonNull;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.FakeAppDatabase;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemoryTaskDao;
import app.mtkacz.reminder.testutil.InstantTaskExecutorExtension;
import app.mtkacz.reminder.ui.AddTaskViewModel.CustomRecurrenceParams;
import app.mtkacz.reminder.ui.AddTaskViewModel.EndOption;
import app.mtkacz.reminder.ui.AddTaskViewModel.FormUiState;
import app.mtkacz.reminder.ui.AddTaskViewModel.LoadedTaskFields;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

@ExtendWith(InstantTaskExecutorExtension.class)
class AddTaskViewModelTest {

    private static final ZoneId TEST_ZONE = ZoneId.of("UTC");

    private InMemoryTaskDao dao;
    private PreferencesManager prefs;
    private AtomicInteger rescheduleCount;
    private AtomicInteger exactAlarmPromptMarkedCount;
    private AddTaskViewModel viewModel;

    @BeforeEach
    void setUp() {
        dao = new InMemoryTaskDao();
        FakeAppDatabase db = new FakeAppDatabase(dao);
        prefs = new PreferencesManager(new InMemorySharedPreferences());
        prefs.setDefaultTime(14, 30);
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
        exactAlarmPromptMarkedCount = new AtomicInteger(0);
        viewModel = new AddTaskViewModel(
                repository,
                prefs,
                Runnable::run,
                rescheduleCount::incrementAndGet,
                exactAlarmPromptMarkedCount::incrementAndGet,
                () -> LocalDateTime.of(2026, 6, 10, 9, 0),
                TEST_ZONE
        );
    }

    @Nested
    class InitializationTests {

        @Test
        void newTaskInitializesDefaultTimeFromPreferencesAndIsIdempotent() {
            viewModel.initialize(-1, false);
            viewModel.onDatePicked(LocalDate.of(2026, 7, 1));
            viewModel.initialize(-1, false);

            FormUiState state = viewModel.getFormState().getValue();
            assertNotNull(state);
            assertAll(
                    () -> assertEquals(LocalDateTime.of(2026, 7, 1, 14, 30), state.selectedDateTime()),
                    () -> assertEquals(TaskConstants.RECURRENCE_NONE, state.selectedRecurrenceType()),
                    () -> assertEquals(EndOption.FOREVER, state.selectedEndOption()),
                    () -> assertNull(viewModel.getLoadedTaskFieldsEvent().getValue())
            );
        }

        @Test
        void editTaskLoadsAllFieldsAndEmitsLoadedTaskFieldsEventOnce() {
            long taskMillis = LocalDateTime.of(2026, 8, 5, 16, 45)
                    .atZone(TEST_ZONE).toInstant().toEpochMilli();
            Task existing = new Task("Gym", "Leg day", taskMillis, TaskConstants.RECURRENCE_WEEKLY, 2);
            existing.setRecurrenceDays("1,3");
            existing.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            existing.setEndOccurrences(6);
            existing.setBackgroundColor(-65536);
            existing.setReminderType(TaskConstants.REMINDER_CUSTOM);
            existing.setReminderInterval(2);
            existing.setReminderUnit(TaskConstants.UNIT_HOURS);
            dao.insert(existing);

            viewModel.initialize(existing.getId(), true);

            FormUiState state = viewModel.getFormState().getValue();
            OneTimeEvent<LoadedTaskFields> fieldsEvent = viewModel.getLoadedTaskFieldsEvent().getValue();
            assertNotNull(state);
            assertNotNull(fieldsEvent);
            LoadedTaskFields fields = fieldsEvent.getContentIfNotHandled();
            assertNotNull(fields);
            assertAll(
                    () -> assertEquals("Gym", fields.title()),
                    () -> assertEquals("Leg day", fields.description()),
                    () -> assertEquals("6", fields.initialOccurrencesText()),
                    () -> assertEquals(LocalDateTime.of(2026, 8, 5, 16, 45), state.selectedDateTime()),
                    () -> assertEquals(TaskConstants.RECURRENCE_WEEKLY, state.selectedRecurrenceType()),
                    () -> assertEquals(2, state.recurrenceInterval()),
                    () -> assertEquals("1,3", state.recurrenceDays()),
                    () -> assertEquals(EndOption.AFTER_OCCURRENCES, state.selectedEndOption()),
                    () -> assertEquals(-65536, state.selectedColor()),
                    () -> assertEquals(TaskConstants.REMINDER_CUSTOM, state.selectedReminderType()),
                    () -> assertEquals(2, state.customReminderInterval()),
                    () -> assertEquals(TaskConstants.UNIT_HOURS, state.customReminderUnit()),
                    () -> assertNull(fieldsEvent.getContentIfNotHandled())
            );
        }
    }

    @Nested
    class SaveValidationAndPersistenceTests {

        @Test
        void blankTitleEmitsValidationErrorAndDoesNotInsertTask() {
            viewModel.initialize(-1, true);
            viewModel.saveTask("   ", "Ignored", "", true);

            OneTimeEvent<Boolean> errorEvent = viewModel.getTitleRequiredErrorEvent().getValue();
            assertNotNull(errorEvent);
            assertAll(
                    () -> assertEquals(Boolean.TRUE, errorEvent.getContentIfNotHandled()),
                    () -> assertTrue(dao.getAllTasks().isEmpty()),
                    () -> assertNull(viewModel.getTaskSavedEvent().getValue())
            );
        }

        @Test
        void savesNewTaskWithStandardEndUntilDateAndMarksExactAlarmPromptWhenDenied() {
            viewModel.initialize(-1, false);
            viewModel.onDatePicked(LocalDate.of(2026, 9, 10));
            viewModel.onTimePicked(8, 15);
            viewModel.onStandardRecurrenceSelected(1); // DAILY
            viewModel.onEndOptionSelected(EndOption.UNTIL_DATE);
            LocalDate endDate = LocalDate.of(2026, 9, 30);
            viewModel.onEndDatePicked(endDate);
            viewModel.onColorSelected(-12345);
            viewModel.onStandardReminderSelected(1); // AT_TIME

            viewModel.saveTask("  Morning run  ", "  5km  ", "", false);

            List<Task> saved = dao.getAllTasks();
            OneTimeEvent<Boolean> savedEvent = viewModel.getTaskSavedEvent().getValue();
            assertNotNull(savedEvent);
            assertEquals(1, saved.size());
            Task t = saved.get(0);
            assertAll(
                    () -> assertEquals("Morning run", t.getTitle()),
                    () -> assertEquals("5km", t.getDescription()),
                    () -> assertEquals(TaskConstants.RECURRENCE_DAILY, t.getRecurrenceType()),
                    () -> assertEquals(TaskConstants.END_UNTIL_DATE, t.getEndType()),
                    () -> assertEquals(RecurrenceUtils.getStartOfDayMillis(endDate, TEST_ZONE), t.getEndDate()),
                    () -> assertEquals(0, t.getEndOccurrences()),
                    () -> assertEquals(-12345, t.getBackgroundColor()),
                    () -> assertEquals(TaskConstants.REMINDER_AT_TIME, t.getReminderType()),
                    () -> assertEquals(1, exactAlarmPromptMarkedCount.get()),
                    () -> assertEquals(Boolean.TRUE, savedEvent.getContentIfNotHandled())
            );
        }

        @Test
        void updatesExistingTaskWithCustomRecurrenceAndAfterOccurrences() {
            long initialMillis = LocalDateTime.of(2026, 6, 10, 10, 0)
                    .atZone(TEST_ZONE).toInstant().toEpochMilli();
            Task existing = new Task("Old title", "Old desc", initialMillis, TaskConstants.RECURRENCE_NONE, 1);
            dao.insert(existing);

            viewModel.initialize(existing.getId(), true);
            viewModel.onCustomRecurrenceConfigured(
                    TaskConstants.RECURRENCE_WEEKLY,
                    3,
                    "2,5",
                    TaskConstants.END_AFTER_OCCURRENCES,
                    0L,
                    7
            );
            viewModel.onCustomReminderConfigured(45, TaskConstants.UNIT_MINUTES);
            viewModel.saveTask("Updated title", "New desc", "", true);

            Task updated = dao.getTaskById(existing.getId());
            assertNotNull(updated);
            assertAll(
                    () -> assertEquals("Updated title", updated.getTitle()),
                    () -> assertEquals("New desc", updated.getDescription()),
                    () -> assertEquals(TaskConstants.RECURRENCE_WEEKLY, updated.getRecurrenceType()),
                    () -> assertEquals(3, updated.getRecurrenceInterval()),
                    () -> assertEquals("2,5", updated.getRecurrenceDays()),
                    () -> assertEquals(TaskConstants.END_AFTER_OCCURRENCES, updated.getEndType()),
                    () -> assertEquals(7, updated.getEndOccurrences()),
                    () -> assertEquals(TaskConstants.REMINDER_CUSTOM, updated.getReminderType()),
                    () -> assertEquals(45, updated.getReminderInterval()),
                    () -> assertEquals(TaskConstants.UNIT_MINUTES, updated.getReminderUnit()),
                    () -> assertEquals(0, exactAlarmPromptMarkedCount.get())
            );
        }
    }

    @Nested
    class CustomDialogAndPermissionTests {

        @Test
        void resolveCustomRecurrenceParamsReadsStandardEndOptionsWhenNotYetManagedByDialog() {
            viewModel.initialize(-1, false);
            viewModel.onStandardRecurrenceSelected(2); // WEEKLY
            viewModel.onEndOptionSelected(EndOption.AFTER_OCCURRENCES);

            CustomRecurrenceParams params = viewModel.resolveCustomRecurrenceParams(" 14 ");

            assertAll(
                    () -> assertEquals(TaskConstants.RECURRENCE_WEEKLY, params.recurrenceType()),
                    () -> assertEquals(TaskConstants.END_AFTER_OCCURRENCES, params.effectiveEndType()),
                    () -> assertEquals(14, params.effectiveEndOccurrences())
            );
        }

        @Test
        void firstAlertPromptConsumesPreferenceFlagOnlyWhenShown() {
            viewModel.initialize(-1, false);
            viewModel.onStandardReminderSelected(1); // AT_TIME

            assertFalse(viewModel.consumeFirstAlertExactAlarmPromptIfNeeded(TaskConstants.REMINDER_AT_TIME, true));
            assertFalse(prefs.hasSeenExactAlarmFirstAlertPrompt());

            assertTrue(viewModel.consumeFirstAlertExactAlarmPromptIfNeeded(TaskConstants.REMINDER_AT_TIME, false));
            assertTrue(prefs.hasSeenExactAlarmFirstAlertPrompt());

            assertFalse(viewModel.consumeFirstAlertExactAlarmPromptIfNeeded(TaskConstants.REMINDER_AT_TIME, false));
        }

        @Test
        void onExactAlarmPermissionCheckedReschedulesOnDeniedToGrantedTransition() {
            viewModel.initialize(-1, false);
            viewModel.onExactAlarmPermissionChecked(true);

            OneTimeEvent<Boolean> event = viewModel.getExactAlarmGrantedSnackbarEvent().getValue();
            assertNotNull(event);
            assertEquals(1, rescheduleCount.get());
            assertEquals(Boolean.TRUE, event.getContentIfNotHandled());
        }
    }
}
