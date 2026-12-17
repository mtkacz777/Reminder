package app.mtkacz.reminder.ui;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.work.WorkInfo;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.sync.SyncScheduler;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * ViewModel for {@link MainActivity} encapsulating CSV import/export, undo-delete restoration,
 * sync scheduling/cooldown rules, and exact-alarm prompt state transitions.
 */
public class MainViewModel extends ViewModel {

    private static final String TAG = "MainViewModel";

    @VisibleForTesting
    static final long AUTO_SYNC_COOLDOWN_MILLIS = 5L * 60 * 1000L;

    @FunctionalInterface
    public interface OutputStreamOpener {
        @Nullable
        OutputStream open() throws IOException;
    }

    @FunctionalInterface
    public interface InputStreamOpener {
        @Nullable
        InputStream open() throws IOException;
    }

    public interface PlatformActions {
        void rescheduleAlarmsIfNeeded(int versionCode);

        void rescheduleAllAlarms();

        void updatePeriodicSync();

        void scheduleImmediateSync();
    }

    public record UndoPromptInfo(boolean deletedWholeTask) {
    }

    public sealed interface MainUiEvent {
        record ExportCompleted() implements MainUiEvent {
        }

        record ExportFailed() implements MainUiEvent {
        }

        record ImportCompleted(int importedCount, int skippedCount) implements MainUiEvent {
        }

        record ImportFailed() implements MainUiEvent {
        }

        record TaskRestored() implements MainUiEvent {
        }

        record ExactAlarmsGranted() implements MainUiEvent {
        }

        record SyncNoInternet() implements MainUiEvent {
        }

        record SyncStarted() implements MainUiEvent {
        }

        record ManualSyncSucceeded() implements MainUiEvent {
        }

        record ManualSyncFailed(@Nullable String errorDetail) implements MainUiEvent {
        }
    }

    private final TaskRepository repository;
    private final PreferencesManager prefs;
    private final Executor ioExecutor;
    private final PlatformActions platformActions;
    private final LongSupplier clock;
    private final BooleanSupplier consumeExactAlarmPromptNeededAction;

    private final MutableLiveData<OneTimeEvent<MainUiEvent>> uiEvent = new MutableLiveData<>();

    private boolean startupExecuted = false;
    private boolean exactAlarmInitialized = false;
    private boolean lastExactAlarmGranted = false;
    private boolean awaitingManualSyncFeedback = false;
    @Nullable
    private UUID lastHandledManualSyncId = null;

    @Nullable
    private TaskRepository.DeleteUndoSnapshot activeUndoSnapshot = null;
    private boolean activeUndoRestored = false;

    @NonNull
    public static ViewModelProvider.Factory factory(@NonNull Context context) {
        final Context appContext = context.getApplicationContext();
        return new ViewModelProvider.Factory() {
            @NonNull
            @Override
            @SuppressWarnings("unchecked")
            public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
                if (modelClass.isAssignableFrom(MainViewModel.class)) {
                    return (T) new MainViewModel(
                            new TaskRepository(appContext),
                            new PreferencesManager(appContext),
                            AppDatabase.databaseExecutor,
                            new PlatformActions() {
                                @Override
                                public void rescheduleAlarmsIfNeeded(int versionCode) {
                                    AlarmHelper.rescheduleAllIfNeeded(appContext, versionCode);
                                }

                                @Override
                                public void rescheduleAllAlarms() {
                                    AlarmHelper.rescheduleAll(appContext);
                                }

                                @Override
                                public void updatePeriodicSync() {
                                    SyncScheduler.updatePeriodicSync(appContext);
                                }

                                @Override
                                public void scheduleImmediateSync() {
                                    SyncScheduler.scheduleImmediateSync(appContext);
                                }
                            },
                            System::currentTimeMillis,
                            AlarmHelper::consumeExactAlarmPromptNeeded
                    );
                }
                throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
            }
        };
    }

    @VisibleForTesting
    public MainViewModel(
            @NonNull TaskRepository repository,
            @NonNull PreferencesManager prefs,
            @NonNull Executor ioExecutor,
            @NonNull PlatformActions platformActions,
            @NonNull LongSupplier clock,
            @NonNull BooleanSupplier consumeExactAlarmPromptNeededAction
    ) {
        this.repository = repository;
        this.prefs = prefs;
        this.ioExecutor = ioExecutor;
        this.platformActions = platformActions;
        this.clock = clock;
        this.consumeExactAlarmPromptNeededAction = consumeExactAlarmPromptNeededAction;
    }

    @NonNull
    public LiveData<OneTimeEvent<MainUiEvent>> getUiEvent() {
        return uiEvent;
    }

    public boolean isDynamicColorEnabled() {
        return prefs.isDynamicColorEnabled();
    }

    public boolean isGoogleDriveMode() {
        return prefs.isGoogleDriveMode();
    }

    public int getAppTextColor(int defaultColor) {
        return prefs.getAppTextColor(defaultColor);
    }

    public boolean hasSeenSyncOnboarding() {
        return prefs.hasSeenSyncOnboarding();
    }

    public void onInitialStartup(int versionCode) {
        if (startupExecuted) {
            return;
        }
        startupExecuted = true;
        platformActions.rescheduleAlarmsIfNeeded(versionCode);
        platformActions.updatePeriodicSync();
    }

    public void initializeExactAlarmState(boolean granted) {
        if (exactAlarmInitialized) {
            return;
        }
        exactAlarmInitialized = true;
        lastExactAlarmGranted = granted;
    }

    public void onExactAlarmPermissionChecked(boolean exactGranted) {
        if (!exactAlarmInitialized) {
            initializeExactAlarmState(exactGranted);
            return;
        }
        if (AlarmHelper.shouldRescheduleAfterExactAlarmPermissionChange(lastExactAlarmGranted, exactGranted)) {
            platformActions.rescheduleAllAlarms();
            uiEvent.setValue(new OneTimeEvent<>(new MainUiEvent.ExactAlarmsGranted()));
        }
        lastExactAlarmGranted = exactGranted;
    }

    public boolean canShowStartupExactAlarmPrompt(boolean canScheduleExactAlarms) {
        return AlarmHelper.shouldShowStartupExactAlarmPrompt(
                prefs.hasSeenSyncOnboarding(),
                prefs.hasSeenExactAlarmStartupPrompt(),
                canScheduleExactAlarms
        );
    }

    public void markStartupExactAlarmPromptShown() {
        prefs.setHasSeenExactAlarmStartupPrompt(true);
    }

    @Nullable
    public UndoPromptInfo consumePendingDeleteUndo() {
        TaskRepository.DeleteUndoSnapshot pending = TaskRepository.consumePendingDeleteUndo();
        if (pending == null) {
            return null;
        }
        activeUndoSnapshot = pending;
        activeUndoRestored = false;
        return new UndoPromptInfo(pending.deletedWholeTask());
    }

    public void undoLastDelete() {
        final TaskRepository.DeleteUndoSnapshot snapshot = activeUndoSnapshot;
        if (snapshot == null || activeUndoRestored) {
            return;
        }
        activeUndoRestored = true;
        activeUndoSnapshot = null;
        ioExecutor.execute(() -> {
            repository.restoreDeletedTaskSync(snapshot);
            uiEvent.postValue(new OneTimeEvent<>(new MainUiEvent.TaskRestored()));
        });
    }

    public boolean consumeMissingExactAlarmWarning(boolean exactGranted) {
        return consumeExactAlarmPromptNeededAction.getAsBoolean() && !exactGranted;
    }

    public void triggerAutoSyncOnResumeIfDue() {
        if (prefs.isGoogleDriveMode() && prefs.isAutoSyncEnabled()) {
            long now = clock.getAsLong();
            if (now - prefs.getLastSyncTime() > AUTO_SYNC_COOLDOWN_MILLIS) {
                platformActions.scheduleImmediateSync();
            }
        }
    }

    public boolean requestManualSync(boolean networkAvailable, boolean showStartToast) {
        if (!prefs.isGoogleDriveMode()) {
            return false;
        }
        if (!networkAvailable) {
            uiEvent.setValue(new OneTimeEvent<>(new MainUiEvent.SyncNoInternet()));
            return false;
        }
        awaitingManualSyncFeedback = true;
        if (showStartToast) {
            uiEvent.setValue(new OneTimeEvent<>(new MainUiEvent.SyncStarted()));
        }
        platformActions.scheduleImmediateSync();
        return true;
    }

    public void onManualSyncWorkInfosChanged(@Nullable List<WorkInfo> workInfos) {
        if (workInfos == null || workInfos.isEmpty()) {
            return;
        }
        WorkInfo info = workInfos.get(0);
        onManualSyncStateChanged(info.getId(), info.getState());
    }

    @VisibleForTesting
    public void onManualSyncStateChanged(@NonNull UUID workId, @NonNull WorkInfo.State state) {
        if (!state.isFinished()) {
            return;
        }
        if (!awaitingManualSyncFeedback) {
            lastHandledManualSyncId = workId;
            return;
        }
        if (workId.equals(lastHandledManualSyncId)) {
            return;
        }
        lastHandledManualSyncId = workId;
        awaitingManualSyncFeedback = false;

        if (state == WorkInfo.State.SUCCEEDED) {
            uiEvent.setValue(new OneTimeEvent<>(new MainUiEvent.ManualSyncSucceeded()));
        } else if (state == WorkInfo.State.FAILED) {
            uiEvent.setValue(new OneTimeEvent<>(new MainUiEvent.ManualSyncFailed(prefs.getLastSyncError())));
        }
    }

    public void onOnboardingGoogleAuthSucceeded() {
        platformActions.updatePeriodicSync();
        platformActions.scheduleImmediateSync();
    }

    public void exportTasksToCsv(@NonNull OutputStreamOpener opener) {
        ioExecutor.execute(() -> {
            try {
                String csv = repository.exportTasksToCsvSync();
                try (OutputStream os = opener.open()) {
                    if (os == null) {
                        throw new IOException("Unable to open export output stream");
                    }
                    os.write(csv.getBytes(StandardCharsets.UTF_8));
                }
                uiEvent.postValue(new OneTimeEvent<>(new MainUiEvent.ExportCompleted()));
            } catch (Exception e) {
                Log.e(TAG, "Export error", e);
                uiEvent.postValue(new OneTimeEvent<>(new MainUiEvent.ExportFailed()));
            }
        });
    }

    public void importTasksFromCsv(@NonNull InputStreamOpener opener, boolean replaceExisting) {
        ioExecutor.execute(() -> {
            try (InputStream is = opener.open()) {
                if (is == null) {
                    throw new IOException("Unable to open import stream");
                }
                int[] counts;
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    counts = repository.importTasksFromCsvSync(reader, replaceExisting);
                }
                uiEvent.postValue(new OneTimeEvent<>(
                        new MainUiEvent.ImportCompleted(counts[0], counts[1])));
            } catch (Exception e) {
                Log.e(TAG, "Import error", e);
                uiEvent.postValue(new OneTimeEvent<>(new MainUiEvent.ImportFailed()));
            }
        });
    }
}
