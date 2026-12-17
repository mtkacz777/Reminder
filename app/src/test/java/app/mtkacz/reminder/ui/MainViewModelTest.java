package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.WorkInfo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import app.mtkacz.reminder.data.CsvTaskSerializer;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.FakeAppDatabase;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemoryTaskDao;
import app.mtkacz.reminder.testutil.InstantTaskExecutorExtension;
import app.mtkacz.reminder.ui.MainViewModel.MainUiEvent;
import app.mtkacz.reminder.ui.MainViewModel.UndoPromptInfo;
import app.mtkacz.reminder.util.PreferencesManager;

@ExtendWith(InstantTaskExecutorExtension.class)
class MainViewModelTest {

    private InMemoryTaskDao dao;
    private PreferencesManager prefs;
    private RecordingPlatformActions platformActions;
    private long currentTimeMillis;
    private boolean pendingExactAlarmWarning;
    private MainViewModel viewModel;

    @BeforeEach
    void setUp() {
        TaskRepository.consumePendingDeleteUndo();
        dao = new InMemoryTaskDao();
        FakeAppDatabase db = new FakeAppDatabase(dao);
        prefs = new PreferencesManager(new InMemorySharedPreferences());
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
        platformActions = new RecordingPlatformActions();
        currentTimeMillis = 1_700_000_000_000L;
        pendingExactAlarmWarning = false;
        viewModel = new MainViewModel(
                repository,
                prefs,
                Runnable::run,
                platformActions,
                () -> currentTimeMillis,
                () -> {
                    boolean current = pendingExactAlarmWarning;
                    pendingExactAlarmWarning = false;
                    return current;
                }
        );
    }

    @AfterEach
    void tearDown() {
        TaskRepository.consumePendingDeleteUndo();
    }

    @Nullable
    private MainUiEvent takeEvent() {
        OneTimeEvent<MainUiEvent> wrapper = viewModel.getUiEvent().getValue();
        return wrapper != null ? wrapper.getContentIfNotHandled() : null;
    }

    @Nested
    class StartupAndExactAlarmsTests {

        @Test
        void initialStartupExecutesOnceAcrossConfigChanges() {
            viewModel.onInitialStartup(42);
            viewModel.onInitialStartup(42);

            assertAll(
                    () -> assertEquals(1, platformActions.rescheduleIfNeededCalls),
                    () -> assertEquals(42, platformActions.lastVersionCode),
                    () -> assertEquals(1, platformActions.updatePeriodicSyncCalls)
            );
        }

        @Test
        void permissionGrantTransitionReschedulesAllAndEmitsEvent() {
            viewModel.initializeExactAlarmState(false);
            viewModel.onExactAlarmPermissionChecked(false);
            assertNull(takeEvent());

            viewModel.onExactAlarmPermissionChecked(true);
            assertInstanceOf(MainUiEvent.ExactAlarmsGranted.class, takeEvent());
            assertEquals(1, platformActions.rescheduleAllCalls);
        }

        @ParameterizedTest
        @CsvSource({
                "true, false, true",
                "false, false, false",
                "true, true, false"
        })
        void missingExactAlarmWarningConsumesFlagAndChecksCurrentPermission(
                boolean initialFlag,
                boolean grantedNow,
                boolean expectedWarning
        ) {
            pendingExactAlarmWarning = initialFlag;
            assertEquals(expectedWarning, viewModel.consumeMissingExactAlarmWarning(grantedNow));
            assertFalse(pendingExactAlarmWarning);
        }
    }

    @Nested
    class CsvExportImportTests {

        @Test
        void exportWritesSerializedCsvAndEmitsCompletedEvent() {
            dao.insert(new Task("Buy coffee", "Beans", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1));
            ByteArrayOutputStream baos = new ByteArrayOutputStream();

            viewModel.exportTasksToCsv(() -> baos);

            assertInstanceOf(MainUiEvent.ExportCompleted.class, takeEvent());
            String csv = baos.toString(StandardCharsets.UTF_8);
            assertTrue(csv.contains("Buy coffee"));
        }

        @Test
        void exportNullStreamEmitsExportFailedEvent() {
            viewModel.exportTasksToCsv(() -> null);

            assertInstanceOf(MainUiEvent.ExportFailed.class, takeEvent());
        }

        @Test
        void importMergesSkipsDuplicatesAndEmitsCounts() {
            dao.insert(new Task("Existing", "", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1));
            String csv = CsvTaskSerializer.CSV_HEADER
                    + "\nExisting;;1700000000000;false;NONE;1;;;;FOREVER;0;0;0;NONE;0;DAYS"
                    + "\nNew task;;1700086400000;false;NONE;1;;;;FOREVER;0;0;0;NONE;0;DAYS";

            viewModel.importTasksFromCsv(
                    () -> new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
                    false
            );

            MainUiEvent event = takeEvent();
            MainUiEvent.ImportCompleted completed = assertInstanceOf(MainUiEvent.ImportCompleted.class, event);
            assertNotNull(completed);
            assertAll(
                    () -> assertEquals(1, completed.importedCount()),
                    () -> assertEquals(1, completed.skippedCount()),
                    () -> assertEquals(2, dao.getAllTasks().size())
            );
        }

        @Test
        void importReplaceExistingClearsPreviousTasks() {
            dao.insert(new Task("Old task", "", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1));
            String csv = CsvTaskSerializer.CSV_HEADER
                    + "\nFresh task;;1700086400000;false;NONE;1;;;;FOREVER;0;0;0;NONE;0;DAYS";

            viewModel.importTasksFromCsv(
                    () -> new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
                    true
            );

            MainUiEvent.ImportCompleted completed = assertInstanceOf(
                    MainUiEvent.ImportCompleted.class, takeEvent());
            List<Task> all = dao.getAllTasks();
            assertAll(
                    () -> assertEquals(1, completed.importedCount()),
                    () -> assertEquals(1, all.size()),
                    () -> assertEquals("Fresh task", all.get(0).getTitle())
            );
        }

        @Test
        void importFailureEmitsImportFailedEvent() {
            viewModel.importTasksFromCsv(() -> {
                throw new IOException("Read error");
            }, false);

            assertInstanceOf(MainUiEvent.ImportFailed.class, takeEvent());
        }
    }

    @Nested
    class UndoDeleteTests {

        @Test
        void consumesUndoSnapshotAndRestoresDeletedTaskOnce() {
            Task deletedTask = new Task("Restore me", "", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1);
            deletedTask.setSyncUuid("uuid-restore");
            TaskRepository.setPendingDeleteUndo(
                    new TaskRepository.DeleteUndoSnapshot(deletedTask, true, 0L)
            );

            UndoPromptInfo prompt = viewModel.consumePendingDeleteUndo();
            assertNotNull(prompt);
            assertTrue(prompt.deletedWholeTask());
            assertNull(viewModel.consumePendingDeleteUndo());

            viewModel.undoLastDelete();
            assertInstanceOf(MainUiEvent.TaskRestored.class, takeEvent());
            assertEquals(1, dao.getAllTasks().size());
            assertEquals("Restore me", dao.getAllTasks().get(0).getTitle());

            viewModel.undoLastDelete();
            assertEquals(1, dao.getAllTasks().size());
        }
    }

    @Nested
    class SyncRulesTests {

        @ParameterizedTest
        @CsvSource({
                "LOCAL_ONLY, true, 0, false",
                "GOOGLE_DRIVE, false, 0, false",
                "GOOGLE_DRIVE, true, 300000, false",
                "GOOGLE_DRIVE, true, 300001, true"
        })
        void autoSyncOnResumeRespectsModeFlagAndFiveMinuteCooldown(
                String mode,
                boolean autoSyncEnabled,
                long elapsedMillis,
                boolean expectImmediateSync
        ) {
            prefs.setSyncMode(mode);
            prefs.setGoogleAccountEmail(
                    PreferencesManager.SYNC_MODE_GOOGLE_DRIVE.equals(mode) ? "user@example.com" : null);
            prefs.setAutoSyncEnabled(autoSyncEnabled);
            long lastSync = 1_700_000_000_000L;
            prefs.setLastSyncTime(lastSync);
            currentTimeMillis = lastSync + elapsedMillis;

            viewModel.triggerAutoSyncOnResumeIfDue();

            assertEquals(expectImmediateSync ? 1 : 0, platformActions.scheduleImmediateSyncCalls);
        }

        @Test
        void manualSyncReturnsFalseInLocalModeOrWhenOffline() {
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_LOCAL_ONLY);
            prefs.setGoogleAccountEmail(null);
            assertFalse(viewModel.requestManualSync(true, true));
            assertNull(takeEvent());

            prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            prefs.setGoogleAccountEmail("user@example.com");
            assertFalse(viewModel.requestManualSync(false, true));
            assertInstanceOf(MainUiEvent.SyncNoInternet.class, takeEvent());
        }

        @Test
        void manualSyncTracksWorkInfoAndEmitsSuccessOrErrorFeedback() {
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            prefs.setGoogleAccountEmail("user@example.com");

            assertTrue(viewModel.requestManualSync(true, true));
            assertInstanceOf(MainUiEvent.SyncStarted.class, takeEvent());
            assertEquals(1, platformActions.scheduleImmediateSyncCalls);

            UUID workId1 = UUID.randomUUID();
            viewModel.onManualSyncStateChanged(workId1, WorkInfo.State.RUNNING);
            assertNull(takeEvent());

            viewModel.onManualSyncStateChanged(workId1, WorkInfo.State.SUCCEEDED);
            assertInstanceOf(MainUiEvent.ManualSyncSucceeded.class, takeEvent());

            // Duplicate terminal delivery for same workId is ignored
            viewModel.onManualSyncStateChanged(workId1, WorkInfo.State.SUCCEEDED);
            assertNull(takeEvent());

            prefs.setLastSyncError("Drive timeout");
            assertTrue(viewModel.requestManualSync(true, false));
            UUID workId2 = UUID.randomUUID();
            viewModel.onManualSyncStateChanged(workId2, WorkInfo.State.FAILED);
            MainUiEvent.ManualSyncFailed failed = assertInstanceOf(MainUiEvent.ManualSyncFailed.class, takeEvent());
            assertNotNull(failed);
            assertEquals("Drive timeout", failed.errorDetail());
        }
    }

    private static final class RecordingPlatformActions implements MainViewModel.PlatformActions {
        int rescheduleIfNeededCalls = 0;
        int lastVersionCode = -1;
        int rescheduleAllCalls = 0;
        int updatePeriodicSyncCalls = 0;
        int scheduleImmediateSyncCalls = 0;

        @Override
        public void rescheduleAlarmsIfNeeded(int versionCode) {
            rescheduleIfNeededCalls++;
            lastVersionCode = versionCode;
        }

        @Override
        public void rescheduleAllAlarms() {
            rescheduleAllCalls++;
        }

        @Override
        public void updatePeriodicSync() {
            updatePeriodicSyncCalls++;
        }

        @Override
        public void scheduleImmediateSync() {
            scheduleImmediateSyncCalls++;
        }
    }
}
