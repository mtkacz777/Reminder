package app.mtkacz.reminder.ui;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

import app.mtkacz.reminder.adapter.DayScheduleItem;
import app.mtkacz.reminder.adapter.TaskSelectionKey;
import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * ViewModel for {@link DayFragment} managing 24-hour timeline building ({@code 00:00}–{@code 23:59}),
 * initial scroll anchoring at {@code 06:00} on first load or date changes, and bulk completion updates.
 */
public class DayViewModel extends ViewModel {

    public record DayUiState(
            @NonNull LocalDate date,
            @NonNull List<DayScheduleItem> items,
            int initialHourPosition,
            long scrollTriggerToken
    ) {
    }

    private final TaskRepository repository;
    private final PreferencesManager prefs;
    private final Executor ioExecutor;
    private final ZoneId zoneId;

    private final MutableLiveData<DayUiState> uiState = new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<Boolean>> bulkCompletionFinishedEvent =
            new MutableLiveData<>();

    private LocalDate lastLoadedDate = null;
    private long scrollTriggerCounter = 0L;

    @NonNull
    public static ViewModelProvider.Factory factory(@NonNull Context context) {
        final Context appContext = context.getApplicationContext();
        return new ViewModelProvider.Factory() {
            @NonNull
            @Override
            @SuppressWarnings("unchecked")
            public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
                if (modelClass.isAssignableFrom(DayViewModel.class)) {
                    return (T) new DayViewModel(
                            new TaskRepository(appContext),
                            new PreferencesManager(appContext),
                            AppDatabase.databaseExecutor,
                            ZoneId.systemDefault()
                    );
                }
                throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
            }
        };
    }

    @VisibleForTesting
    public DayViewModel(
            @NonNull TaskRepository repository,
            @NonNull PreferencesManager prefs,
            @NonNull Executor ioExecutor,
            @NonNull ZoneId zoneId
    ) {
        this.repository = repository;
        this.prefs = prefs;
        this.ioExecutor = ioExecutor;
        this.zoneId = zoneId;
    }

    @NonNull
    public LiveData<DayUiState> getUiState() {
        return uiState;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getBulkCompletionFinishedEvent() {
        return bulkCompletionFinishedEvent;
    }

    public boolean isGoogleDriveMode() {
        return prefs.isGoogleDriveMode();
    }

    public int getAppTextColor(int fallbackColor) {
        return prefs.getAppTextColor(fallbackColor);
    }

    public void loadDay(@NonNull LocalDate targetDate, boolean resetScrollToStartHour) {
        final boolean shouldScroll;
        if (resetScrollToStartHour || !targetDate.equals(lastLoadedDate)) {
            shouldScroll = true;
            lastLoadedDate = targetDate;
        } else {
            shouldScroll = false;
        }
        final long nextScrollToken = shouldScroll ? ++scrollTriggerCounter : scrollTriggerCounter;

        ioExecutor.execute(() -> {
            long startOfDay = RecurrenceUtils.getStartOfDayMillis(targetDate, zoneId);
            long endOfDay = RecurrenceUtils.getEndOfDayMillis(targetDate, zoneId);

            TaskRepository.RangeTasksSnapshot snapshot =
                    repository.getTasksForRangeSync(startOfDay, endOfDay);
            List<Task> dayTasks = resolveDayTasks(
                    targetDate,
                    snapshot.oneTimeTasks(),
                    snapshot.recurringTasks(),
                    zoneId
            );
            List<DayScheduleItem> items = DayScheduleItem.buildHourlyItems(targetDate, dayTasks, zoneId);
            int initialHourPos = DayScheduleItem.findFirstPositionForHour(
                    items,
                    DayScheduleItem.DEFAULT_START_HOUR
            );
            uiState.postValue(new DayUiState(targetDate, items, initialHourPos, nextScrollToken));
        });
    }

    public void applyBulkCompletion(
            @NonNull List<DayScheduleItem> itemsSnapshot,
            @NonNull Set<TaskSelectionKey> selectedKeysSnapshot,
            @NonNull LocalDate targetDate
    ) {
        final List<TaskSelectionKey.BulkToggleTarget> targets =
                TaskSelectionKey.buildBulkToggleTargets(itemsSnapshot, selectedKeysSnapshot);
        if (targets.isEmpty()) {
            bulkCompletionFinishedEvent.setValue(new OneTimeEvent<>(Boolean.TRUE));
            return;
        }
        ioExecutor.execute(() -> {
            for (TaskSelectionKey.BulkToggleTarget target : targets) {
                repository.toggleTaskCompletionInternalSync(target.task(), target.shouldBeCompleted());
            }
            repository.notifyTasksMutated();
            bulkCompletionFinishedEvent.postValue(new OneTimeEvent<>(Boolean.TRUE));
            loadDay(targetDate, false);
        });
    }

    @VisibleForTesting
    @NonNull
    static List<Task> resolveDayTasks(
            @NonNull LocalDate targetDate,
            @NonNull List<Task> oneTimeTasks,
            @NonNull List<Task> recurringTasks,
            @NonNull ZoneId zoneId
    ) {
        List<Task> dayTasks = new ArrayList<>(oneTimeTasks);
        Set<Integer> existingIds = new HashSet<>(oneTimeTasks.size());
        for (Task oneTime : oneTimeTasks) {
            existingIds.add(oneTime.getId());
        }
        for (Task recurring : recurringTasks) {
            if (!existingIds.contains(recurring.getId())) {
                RecurrenceUtils.PreparedRecurringTask prepared =
                        RecurrenceUtils.prepareRecurringTask(recurring, zoneId);
                if (prepared.occursOn(targetDate)) {
                    dayTasks.add(prepared.createOccurrence(targetDate, zoneId));
                }
            }
        }
        dayTasks.sort(Comparator.comparingLong(Task::getDateTime)
                .thenComparingInt(Task::getId));
        return dayTasks;
    }
}
