package app.mtkacz.reminder.ui;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * ViewModel for {@link ScheduledAlarmsActivity} managing scheduled alarm calculation,
 * task repository loading, and exact alarm permission state transitions.
 */
public class ScheduledAlarmsViewModel extends ViewModel {

    public record AlarmInfo(@NonNull String title, long time, @NonNull String type) {
    }

    private final TaskRepository repository;
    private final Executor ioExecutor;
    private final Runnable rescheduleAllAction;
    private final LongSupplier clock;

    private final MutableLiveData<List<AlarmInfo>> alarms = new MutableLiveData<>();
    private final MutableLiveData<Boolean> exactAlarmGranted = new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<Boolean>> exactAlarmGrantedSnackbarEvent =
            new MutableLiveData<>();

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
                if (modelClass.isAssignableFrom(ScheduledAlarmsViewModel.class)) {
                    return (T) new ScheduledAlarmsViewModel(
                            new TaskRepository(appContext),
                            AppDatabase.databaseExecutor,
                            () -> AlarmHelper.rescheduleAll(appContext),
                            System::currentTimeMillis
                    );
                }
                throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
            }
        };
    }

    @VisibleForTesting
    public ScheduledAlarmsViewModel(
            @NonNull TaskRepository repository,
            @NonNull Executor ioExecutor,
            @NonNull Runnable rescheduleAllAction,
            @NonNull LongSupplier clock
    ) {
        this.repository = repository;
        this.ioExecutor = ioExecutor;
        this.rescheduleAllAction = rescheduleAllAction;
        this.clock = clock;
    }

    @NonNull
    public LiveData<List<AlarmInfo>> getAlarms() {
        return alarms;
    }

    @NonNull
    public LiveData<Boolean> getExactAlarmGranted() {
        return exactAlarmGranted;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getExactAlarmGrantedSnackbarEvent() {
        return exactAlarmGrantedSnackbarEvent;
    }

    public void initializeExactAlarmState(boolean initialGranted) {
        if (exactAlarmInitialized) {
            return;
        }
        exactAlarmInitialized = true;
        lastExactAlarmGranted = initialGranted;
        exactAlarmGranted.setValue(initialGranted);
    }

    public void onExactAlarmPermissionChecked(boolean grantedNow) {
        if (!exactAlarmInitialized) {
            initializeExactAlarmState(grantedNow);
            return;
        }
        if (AlarmHelper.shouldRescheduleAfterExactAlarmPermissionChange(lastExactAlarmGranted, grantedNow)) {
            rescheduleAllAction.run();
            exactAlarmGrantedSnackbarEvent.setValue(new OneTimeEvent<>(Boolean.TRUE));
        }
        lastExactAlarmGranted = grantedNow;
        exactAlarmGranted.setValue(grantedNow);
    }

    public void loadScheduledAlarms(@NonNull String mainLabel, @NonNull String earlyLabel) {
        final long now = clock.getAsLong();
        ioExecutor.execute(() -> {
            List<Task> allTasks = repository.getAllTasksSync();
            List<AlarmInfo> built = buildScheduledAlarms(allTasks, now, mainLabel, earlyLabel);
            alarms.postValue(Collections.unmodifiableList(built));
        });
    }

    @VisibleForTesting
    @NonNull
    static List<AlarmInfo> buildScheduledAlarms(
            @NonNull List<Task> allTasks,
            long now,
            @NonNull String mainLabel,
            @NonNull String earlyLabel
    ) {
        List<AlarmInfo> result = new ArrayList<>();
        for (Task task : allTasks) {
            if (task.isCompleted()) {
                continue;
            }
            if (!TaskConstants.hasReminder(task.getReminderType())) {
                continue;
            }

            long nextOccurrence = RecurrenceUtils.getNextOccurrence(task, now);
            if (nextOccurrence != -1) {
                String safeTitle = task.getTitle() != null ? task.getTitle() : "";
                result.add(new AlarmInfo(safeTitle, nextOccurrence, mainLabel));

                long reminderTime = AlarmHelper.calculateReminderTimeForOccurrence(task, nextOccurrence);
                if (reminderTime != -1 && reminderTime > now) {
                    result.add(new AlarmInfo(safeTitle, reminderTime, earlyLabel));
                }
            }
        }
        result.sort(Comparator.comparingLong(AlarmInfo::time));
        return result;
    }
}
