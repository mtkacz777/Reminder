package app.mtkacz.reminder.ui;

import android.content.Context;
import android.graphics.Color;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.work.WorkInfo;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.sync.CloudDataRepository;
import app.mtkacz.reminder.sync.CloudDataRepository.CloudPreviewResult;
import app.mtkacz.reminder.sync.GoogleAuthManager;
import app.mtkacz.reminder.sync.SyncScheduler;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.LocaleHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.ThemeHelper;

/**
 * ViewModel for {@link SettingsActivity} managing preference updates, sync status,
 * Google account disconnection, and Google Drive cloud preview/cleanup state.
 */
public class SettingsViewModel extends ViewModel {

    public record SettingsUiState(
            int defaultHour,
            int defaultMinute,
            int appTextColor,
            int savedAppTextColor,
            boolean dynamicColorEnabled,
            @NonNull String themeMode,
            boolean isGoogleDriveMode,
            @Nullable String googleAccountEmail,
            boolean autoSyncEnabled,
            boolean syncWifiOnly,
            boolean isSyncRunning,
            long lastSyncTime,
            @Nullable String lastSyncError
    ) {
    }

    public enum CloudPreviewStatus {
        IDLE,
        LOADING,
        EMPTY,
        CONTENT,
        ERROR
    }

    public record CloudPreviewUiState(
            @NonNull CloudPreviewStatus status,
            @Nullable CloudPreviewResult data,
            @Nullable String errorMessage,
            boolean isDeleteError
    ) {
    }

    public enum SyncNowAction {
        IGNORED,
        REQUIRE_REAUTH,
        STARTED_SYNC
    }

    public interface SyncActions {
        void updatePeriodicSync();

        void scheduleImmediateSync();

        void cancelAllSync();

        void signOut(@NonNull Runnable onComplete);

        void rescheduleAllAlarms();
    }

    private final PreferencesManager prefs;
    private final TaskRepository taskRepository;
    private final CloudDataRepository cloudDataRepository;
    private final Executor dbExecutor;
    private final Executor cloudExecutor;
    @Nullable
    private final ExecutorService ownedCloudExecutor;
    private final SyncActions syncActions;

    private final MutableLiveData<SettingsUiState> uiState = new MutableLiveData<>();
    private final MutableLiveData<CloudPreviewUiState> cloudPreviewState = new MutableLiveData<>(
            new CloudPreviewUiState(CloudPreviewStatus.IDLE, null, null, false)
    );
    private final MutableLiveData<OneTimeEvent<Boolean>> accountDisconnectedEvent =
            new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<Boolean>> cloudDataDeletedEvent =
            new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<Boolean>> exactAlarmGrantedSnackbarEvent =
            new MutableLiveData<>();

    private boolean isSyncRunning = false;
    private boolean exactAlarmInitialized = false;
    private boolean lastExactAlarmGranted = false;

    @NonNull
    public static ViewModelProvider.Factory factory(@NonNull Context context) {
        final Context appContext = context.getApplicationContext();
        return new ViewModelProvider.Factory() {
            @NonNull
            @Override
            @SuppressWarnings("unchecked")
            public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
                if (modelClass.isAssignableFrom(SettingsViewModel.class)) {
                    ExecutorService previewExecutor = Executors.newSingleThreadExecutor();
                    GoogleAuthManager authManager = new GoogleAuthManager(appContext);
                    return (T) new SettingsViewModel(
                            new PreferencesManager(appContext),
                            new TaskRepository(appContext),
                            new CloudDataRepository(appContext),
                            AppDatabase.databaseExecutor,
                            previewExecutor,
                            previewExecutor,
                            new SyncActions() {
                                @Override
                                public void updatePeriodicSync() {
                                    SyncScheduler.updatePeriodicSync(appContext);
                                }

                                @Override
                                public void scheduleImmediateSync() {
                                    SyncScheduler.scheduleImmediateSync(appContext);
                                }

                                @Override
                                public void cancelAllSync() {
                                    SyncScheduler.cancelAllSync(appContext);
                                }

                                @Override
                                public void signOut(@NonNull Runnable onComplete) {
                                    authManager.signOut(onComplete);
                                }

                                @Override
                                public void rescheduleAllAlarms() {
                                    AlarmHelper.rescheduleAll(appContext);
                                }
                            }
                    );
                }
                throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
            }
        };
    }

    @VisibleForTesting
    public SettingsViewModel(
            @NonNull PreferencesManager prefs,
            @NonNull TaskRepository taskRepository,
            @NonNull CloudDataRepository cloudDataRepository,
            @NonNull Executor dbExecutor,
            @NonNull Executor cloudExecutor,
            @NonNull SyncActions syncActions
    ) {
        this(prefs, taskRepository, cloudDataRepository, dbExecutor, cloudExecutor, null, syncActions);
    }

    private SettingsViewModel(
            @NonNull PreferencesManager prefs,
            @NonNull TaskRepository taskRepository,
            @NonNull CloudDataRepository cloudDataRepository,
            @NonNull Executor dbExecutor,
            @NonNull Executor cloudExecutor,
            @Nullable ExecutorService ownedCloudExecutor,
            @NonNull SyncActions syncActions
    ) {
        this.prefs = prefs;
        this.taskRepository = taskRepository;
        this.cloudDataRepository = cloudDataRepository;
        this.dbExecutor = dbExecutor;
        this.cloudExecutor = cloudExecutor;
        this.ownedCloudExecutor = ownedCloudExecutor;
        this.syncActions = syncActions;
    }

    @Override
    protected void onCleared() {
        if (ownedCloudExecutor != null) {
            ownedCloudExecutor.shutdownNow();
        }
        super.onCleared();
    }

    @NonNull
    public LiveData<SettingsUiState> getUiState() {
        return uiState;
    }

    @NonNull
    public LiveData<CloudPreviewUiState> getCloudPreviewState() {
        return cloudPreviewState;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getAccountDisconnectedEvent() {
        return accountDisconnectedEvent;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getCloudDataDeletedEvent() {
        return cloudDataDeletedEvent;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getExactAlarmGrantedSnackbarEvent() {
        return exactAlarmGrantedSnackbarEvent;
    }

    public void refreshUiState() {
        publishUiState(false);
    }

    public void initializeExactAlarmState(boolean initialGranted) {
        if (exactAlarmInitialized) {
            return;
        }
        exactAlarmInitialized = true;
        lastExactAlarmGranted = initialGranted;
    }

    public void onExactAlarmPermissionChecked(boolean grantedNow) {
        if (!exactAlarmInitialized) {
            initializeExactAlarmState(grantedNow);
            return;
        }
        if (AlarmHelper.shouldRescheduleAfterExactAlarmPermissionChange(lastExactAlarmGranted, grantedNow)) {
            syncActions.rescheduleAllAlarms();
            exactAlarmGrantedSnackbarEvent.setValue(new OneTimeEvent<>(Boolean.TRUE));
        }
        lastExactAlarmGranted = grantedNow;
    }

    public void setDefaultTime(int hourOfDay, int minute) {
        prefs.setDefaultTime(hourOfDay, minute);
        publishUiState(false);
    }

    public void setAppTextColor(int chosenColor) {
        prefs.setAppTextColor(chosenColor);
        publishUiState(false);
    }

    @Nullable
    public String selectThemeByPosition(int position) {
        String chosenMode = ThemeHelper.themeModeForPickerPosition(position);
        if (chosenMode != null && (!prefs.hasThemeMode() || !chosenMode.equals(prefs.getThemeMode()))) {
            prefs.setThemeMode(chosenMode);
            publishUiState(false);
            return chosenMode;
        }
        return null;
    }

    public boolean setDynamicColorEnabled(boolean enabled) {
        if (enabled != prefs.isDynamicColorEnabled()) {
            prefs.setDynamicColorEnabled(enabled);
            publishUiState(false);
            return true;
        }
        return false;
    }

    public void setAutoSyncEnabled(boolean enabled) {
        if (enabled != prefs.isAutoSyncEnabled()) {
            prefs.setAutoSyncEnabled(enabled);
            syncActions.updatePeriodicSync();
            if (enabled) {
                syncActions.scheduleImmediateSync();
            }
            publishUiState(false);
        }
    }

    public void setSyncWifiOnly(boolean wifiOnly) {
        if (wifiOnly != prefs.isSyncWifiOnly()) {
            prefs.setSyncWifiOnly(wifiOnly);
            syncActions.updatePeriodicSync();
            publishUiState(false);
        }
    }

    public void onSyncWorkInfosChanged(@Nullable List<WorkInfo> workInfos) {
        boolean running = false;
        if (workInfos != null) {
            for (WorkInfo info : workInfos) {
                if (info.getState() == WorkInfo.State.RUNNING) {
                    running = true;
                    break;
                }
            }
        }
        setSyncRunning(running);
    }

    @VisibleForTesting
    public void setSyncRunning(boolean running) {
        this.isSyncRunning = running;
        publishUiState(false);
    }

    @NonNull
    public SyncNowAction onSyncNowClicked() {
        if (!prefs.isGoogleDriveMode()) {
            return SyncNowAction.IGNORED;
        }
        if (shouldRequireReauthForSyncNow(prefs.isLastSyncAuthRequired(), prefs.getLastSyncError())) {
            return SyncNowAction.REQUIRE_REAUTH;
        }
        syncActions.scheduleImmediateSync();
        return SyncNowAction.STARTED_SYNC;
    }

    public void onGoogleAuthSucceeded() {
        syncActions.updatePeriodicSync();
        syncActions.scheduleImmediateSync();
        publishUiState(false);
    }

    public void onGoogleAuthCompletedOrFailed() {
        publishUiState(false);
    }

    public void disconnectGoogleAccount(boolean deleteLocalTasks) {
        syncActions.cancelAllSync();
        syncActions.signOut(() -> dbExecutor.execute(() -> {
            taskRepository.cleanupAfterAccountDisconnectSync(deleteLocalTasks);
            publishUiState(true);
            accountDisconnectedEvent.postValue(new OneTimeEvent<>(Boolean.TRUE));
        }));
    }

    public void loadCloudPreview() {
        cloudPreviewState.setValue(new CloudPreviewUiState(CloudPreviewStatus.LOADING, null, null, false));
        cloudExecutor.execute(() -> {
            try {
                CloudPreviewResult result = cloudDataRepository.fetchCloudPreviewSync();
                if (result == null) {
                    cloudPreviewState.postValue(
                            new CloudPreviewUiState(CloudPreviewStatus.EMPTY, null, null, false));
                } else {
                    cloudPreviewState.postValue(
                            new CloudPreviewUiState(CloudPreviewStatus.CONTENT, result, null, false));
                }
            } catch (Exception e) {
                String errMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                cloudPreviewState.postValue(
                        new CloudPreviewUiState(CloudPreviewStatus.ERROR, null, errMsg, false));
            }
        });
    }

    public void deleteCloudData() {
        cloudPreviewState.setValue(new CloudPreviewUiState(CloudPreviewStatus.LOADING, null, null, false));
        cloudExecutor.execute(() -> {
            try {
                cloudDataRepository.deleteAllCloudDataSync();
                publishUiState(true);
                cloudDataDeletedEvent.postValue(new OneTimeEvent<>(Boolean.TRUE));
                cloudPreviewState.postValue(
                        new CloudPreviewUiState(CloudPreviewStatus.EMPTY, null, null, false));
            } catch (Exception e) {
                String errMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                cloudPreviewState.postValue(
                        new CloudPreviewUiState(CloudPreviewStatus.ERROR, null, errMsg, true));
            }
        });
    }

    private void publishUiState(boolean fromBackground) {
        SettingsUiState state = new SettingsUiState(
                prefs.getDefaultHour(),
                prefs.getDefaultMinute(),
                prefs.getAppTextColor(Color.GRAY),
                prefs.getSavedAppTextColor(Color.GRAY),
                prefs.isDynamicColorEnabled(),
                prefs.getThemeMode(),
                prefs.isGoogleDriveMode(),
                prefs.getGoogleAccountEmail(),
                prefs.isAutoSyncEnabled(),
                prefs.isSyncWifiOnly(),
                isSyncRunning,
                prefs.getLastSyncTime(),
                prefs.getLastSyncError()
        );
        if (fromBackground) {
            uiState.postValue(state);
        } else {
            uiState.setValue(state);
        }
    }

    @VisibleForTesting
    static boolean shouldRequireReauthForSyncNow(boolean authRequiredFlag, @Nullable String lastError) {
        return authRequiredFlag
                || (lastError != null && (lastError.contains("401") || lastError.contains("403")));
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    @Nullable
    static String languageTagForPickerPosition(int position) {
        return switch (position) {
            case 0 -> LocaleHelper.LANG_SYSTEM;
            case 1 -> LocaleHelper.LANG_GERMAN;
            case 2 -> LocaleHelper.LANG_ENGLISH;
            case 3 -> LocaleHelper.LANG_SPANISH;
            case 4 -> LocaleHelper.LANG_FRENCH;
            case 5 -> LocaleHelper.LANG_POLISH;
            default -> null;
        };
    }
}
