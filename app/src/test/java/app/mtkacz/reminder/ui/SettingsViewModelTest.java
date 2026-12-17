package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.sync.CloudDataRepository;
import app.mtkacz.reminder.sync.DriveSyncClient;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.FakeAppDatabase;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemoryTaskDao;
import app.mtkacz.reminder.testutil.InstantTaskExecutorExtension;
import app.mtkacz.reminder.ui.SettingsViewModel.CloudPreviewStatus;
import app.mtkacz.reminder.ui.SettingsViewModel.CloudPreviewUiState;
import app.mtkacz.reminder.ui.SettingsViewModel.SettingsUiState;
import app.mtkacz.reminder.ui.SettingsViewModel.SyncNowAction;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.ThemeHelper;

@ExtendWith(InstantTaskExecutorExtension.class)
class SettingsViewModelTest {

    private InMemoryTaskDao dao;
    private InMemorySharedPreferences rawPrefs;
    private PreferencesManager prefs;
    private FakeCloudDataRepository cloudDataRepository;
    private RecordingSyncActions syncActions;
    private SettingsViewModel viewModel;

    @BeforeEach
    void setUp() {
        dao = new InMemoryTaskDao();
        FakeAppDatabase db = new FakeAppDatabase(dao);
        rawPrefs = new InMemorySharedPreferences();
        prefs = new PreferencesManager(rawPrefs);
        TaskRepository taskRepository = new TaskRepository(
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
        cloudDataRepository = new FakeCloudDataRepository(prefs);
        syncActions = new RecordingSyncActions(prefs);
        viewModel = new SettingsViewModel(
                prefs,
                taskRepository,
                cloudDataRepository,
                Runnable::run,
                Runnable::run,
                syncActions
        );
    }

    @Nested
    class PreferencesMutationTests {

        @Test
        void updatesTimeColorThemeAndDynamicColorAndEmitsUiState() {
            viewModel.setDefaultTime(21, 15);
            viewModel.setAppTextColor(-16711936);
            String chosenTheme = viewModel.selectThemeByPosition(2); // DARK
            assertTrue(viewModel.setDynamicColorEnabled(true));
            assertFalse(viewModel.setDynamicColorEnabled(false));

            SettingsUiState state = viewModel.getUiState().getValue();
            assertNotNull(state);
            assertAll(
                    () -> assertEquals(21, state.defaultHour()),
                    () -> assertEquals(15, state.defaultMinute()),
                    () -> assertEquals(-16711936, state.savedAppTextColor()),
                    () -> assertEquals(ThemeHelper.THEME_DARK, chosenTheme),
                    () -> assertEquals(ThemeHelper.THEME_DARK, state.themeMode()),
                    () -> assertTrue(rawPrefs.getBoolean("dynamic_color_enabled", false))
            );
        }

        @Test
        void autoSyncAndWifiOnlyUpdatePreferencesAndRescheduleWork() {
            prefs.setAutoSyncEnabled(false);
            viewModel.setAutoSyncEnabled(true);
            viewModel.setSyncWifiOnly(true);

            SettingsUiState state = viewModel.getUiState().getValue();
            assertNotNull(state);
            assertAll(
                    () -> assertTrue(state.autoSyncEnabled()),
                    () -> assertTrue(state.syncWifiOnly()),
                    () -> assertEquals(2, syncActions.updatePeriodicSyncCalls),
                    () -> assertEquals(1, syncActions.scheduleImmediateSyncCalls)
            );
        }
    }

    @Nested
    class SyncAndDisconnectTests {

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "LOCAL_ONLY, false, NULL, IGNORED, 0",
                        "GOOGLE_DRIVE, true, NULL, REQUIRE_REAUTH, 0",
                        "GOOGLE_DRIVE, false, 'HTTP 401 unauthorized', REQUIRE_REAUTH, 0",
                        "GOOGLE_DRIVE, false, 'HTTP 403 forbidden', REQUIRE_REAUTH, 0",
                        "GOOGLE_DRIVE, false, 'Network timeout', STARTED_SYNC, 1",
                        "GOOGLE_DRIVE, false, NULL, STARTED_SYNC, 1"
                }
        )
        void onSyncNowClickedRoutesBetweenIgnoreReauthAndImmediateSync(
                String mode,
                boolean authRequiredFlag,
                String lastError,
                SyncNowAction expectedAction,
                int expectedImmediateSyncCalls
        ) {
            prefs.setSyncMode(mode);
            prefs.setGoogleAccountEmail(
                    PreferencesManager.SYNC_MODE_GOOGLE_DRIVE.equals(mode) ? "user@example.com" : null);
            prefs.setLastSyncError(lastError);
            prefs.setLastSyncAuthRequired(authRequiredFlag);

            SyncNowAction action = viewModel.onSyncNowClicked();

            assertAll(
                    () -> assertEquals(expectedAction, action),
                    () -> assertEquals(expectedImmediateSyncCalls, syncActions.scheduleImmediateSyncCalls)
            );
        }

        @Test
        void disconnectKeepingLocalTasksPurgesTombstonesAndEmitsEvent() {
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            prefs.setGoogleAccountEmail("user@example.com");
            Task active = new Task("Keep", "", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1);
            Task deleted = new Task("Tombstone", "", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1);
            deleted.setDeleted(true);
            dao.insert(active);
            dao.insert(deleted);

            viewModel.disconnectGoogleAccount(false);

            SettingsUiState state = viewModel.getUiState().getValue();
            OneTimeEvent<Boolean> event = viewModel.getAccountDisconnectedEvent().getValue();
            assertNotNull(state);
            assertNotNull(event);
            assertAll(
                    () -> assertEquals(1, syncActions.cancelAllSyncCalls),
                    () -> assertEquals(1, syncActions.signOutCalls),
                    () -> assertFalse(state.isGoogleDriveMode()),
                    () -> assertEquals(1, dao.getAllTasksIncludingDeleted().size()),
                    () -> assertEquals("Keep", dao.getAllTasks().get(0).getTitle()),
                    () -> assertEquals(Boolean.TRUE, event.getContentIfNotHandled())
            );
        }

        @Test
        void disconnectDeletingLocalTasksClearsAllLocalTasks() {
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            dao.insert(new Task("Remove", "", 1_700_000_000_000L, TaskConstants.RECURRENCE_NONE, 1));

            viewModel.disconnectGoogleAccount(true);

            assertTrue(dao.getAllTasksIncludingDeleted().isEmpty());
        }
    }

    @Nested
    class CloudPreviewTests {

        @Test
        void loadCloudPreviewTransitionsToEmptyWhenNoRemoteFileExists() {
            cloudDataRepository.resultToReturn = null;

            viewModel.loadCloudPreview();

            CloudPreviewUiState state = viewModel.getCloudPreviewState().getValue();
            assertNotNull(state);
            assertEquals(CloudPreviewStatus.EMPTY, state.status());
        }

        @Test
        void loadCloudPreviewTransitionsToContentWhenRemoteFileExists() {
            cloudDataRepository.resultToReturn = new CloudDataRepository.CloudPreviewResult(
                    DriveSyncClient.SYNC_FILE_NAME,
                    "file-123",
                    "rev-7",
                    "2026-06-10T10:00:00Z",
                    4,
                    1,
                    "{ \"tasks\": [] }"
            );

            viewModel.loadCloudPreview();

            CloudPreviewUiState state = viewModel.getCloudPreviewState().getValue();
            assertNotNull(state);
            CloudDataRepository.CloudPreviewResult data = state.data();
            assertNotNull(data);
            assertAll(
                    () -> assertEquals(CloudPreviewStatus.CONTENT, state.status()),
                    () -> assertEquals("file-123", data.fileId()),
                    () -> assertEquals(4, data.activeCount())
            );
        }

        @Test
        void loadCloudPreviewFailureSetsPreviewError() {
            cloudDataRepository.errorToThrow = new IOException("Drive offline");

            viewModel.loadCloudPreview();

            CloudPreviewUiState state = viewModel.getCloudPreviewState().getValue();
            assertNotNull(state);
            assertAll(
                    () -> assertEquals(CloudPreviewStatus.ERROR, state.status()),
                    () -> assertFalse(state.isDeleteError()),
                    () -> assertEquals("Drive offline", state.errorMessage())
            );
        }

        @Test
        void deleteCloudDataSuccessTransitionsToEmptyAndEmitsDeletedEvent() {
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            prefs.setDriveFileId("file-123");

            viewModel.deleteCloudData();

            CloudPreviewUiState previewState = viewModel.getCloudPreviewState().getValue();
            OneTimeEvent<Boolean> deletedEvent = viewModel.getCloudDataDeletedEvent().getValue();
            assertNotNull(previewState);
            assertNotNull(deletedEvent);
            assertAll(
                    () -> assertEquals(1, cloudDataRepository.deleteCalls),
                    () -> assertEquals(CloudPreviewStatus.EMPTY, previewState.status()),
                    () -> assertNull(prefs.getDriveFileId()),
                    () -> assertEquals(Boolean.TRUE, deletedEvent.getContentIfNotHandled())
            );
        }

        @Test
        void deleteCloudDataFailureSetsDeleteErrorFlag() {
            cloudDataRepository.errorToThrow = new IOException("Delete denied");

            viewModel.deleteCloudData();

            CloudPreviewUiState state = viewModel.getCloudPreviewState().getValue();
            assertNotNull(state);
            assertAll(
                    () -> assertEquals(CloudPreviewStatus.ERROR, state.status()),
                    () -> assertTrue(state.isDeleteError()),
                    () -> assertEquals("Delete denied", state.errorMessage())
            );
        }
    }

    private static final class FakeCloudDataRepository extends CloudDataRepository {
        @Nullable
        CloudPreviewResult resultToReturn;
        @Nullable
        IOException errorToThrow;
        int deleteCalls = 0;
        private final PreferencesManager prefs;

        FakeCloudDataRepository(@NonNull PreferencesManager prefs) {
            super(prefs, () -> "token", new DriveSyncClient(null, new Gson()));
            this.prefs = prefs;
        }

        @Nullable
        @Override
        public CloudPreviewResult fetchCloudPreviewSync() throws IOException {
            if (errorToThrow != null) {
                throw errorToThrow;
            }
            return resultToReturn;
        }

        @Override
        public void deleteAllCloudDataSync() throws IOException {
            if (errorToThrow != null) {
                throw errorToThrow;
            }
            deleteCalls++;
            prefs.setDriveFileId(null);
            prefs.setLastSyncedHeadRevisionId(null);
            prefs.setLastSyncTime(0L);
            prefs.setLastSyncError(null);
        }
    }

    private static final class RecordingSyncActions implements SettingsViewModel.SyncActions {
        private final PreferencesManager prefs;
        int updatePeriodicSyncCalls = 0;
        int scheduleImmediateSyncCalls = 0;
        int cancelAllSyncCalls = 0;
        int signOutCalls = 0;
        int rescheduleAlarmsCalls = 0;

        RecordingSyncActions(@NonNull PreferencesManager prefs) {
            this.prefs = prefs;
        }

        @Override
        public void updatePeriodicSync() {
            updatePeriodicSyncCalls++;
        }

        @Override
        public void scheduleImmediateSync() {
            scheduleImmediateSyncCalls++;
        }

        @Override
        public void cancelAllSync() {
            cancelAllSyncCalls++;
        }

        @Override
        public void signOut(@NonNull Runnable onComplete) {
            signOutCalls++;
            prefs.clearGoogleSyncState();
            onComplete.run();
        }

        @Override
        public void rescheduleAllAlarms() {
            rescheduleAlarmsCalls++;
        }
    }
}
