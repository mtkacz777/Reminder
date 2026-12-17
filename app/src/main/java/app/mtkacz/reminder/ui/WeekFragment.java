package app.mtkacz.reminder.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.adapter.TaskAdapter;
import app.mtkacz.reminder.adapter.TaskListItem;
import app.mtkacz.reminder.adapter.TaskSelectionKey;
import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.sync.SyncScheduler;
import app.mtkacz.reminder.util.DateManager;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.HorizontalSwipeHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Seven-day calendar fragment displaying all days of the currently selected week (including
 * empty-day placeholders) via {@link TaskAdapter}, supporting horizontal swipe navigation between
 * weeks ({@link HorizontalSwipeHelper}), pull-to-refresh cloud sync, and bulk completion editing.
 */
public class WeekFragment extends Fragment implements RefreshableView {

    private RecyclerView recyclerView;
    private SwipeRefreshLayout swipeRefreshLayout;
    private TaskAdapter adapter;
    private TextView textWeekHeader;
    private LocalDate currentWeekStart = alignToStartOfWeek(DateManager.getInstance().getSelectedDate());
    private final DateTimeFormatter dayFormat = DateTimeFormatter.ofPattern("d", Locale.getDefault());
    private final DateTimeFormatter fullMonthFormat = DateTimeFormatter.ofPattern("MMMM", Locale.getDefault());
    private boolean isEditMode = false;
    private boolean awaitingRefreshSync = false;
    private UUID lastFinishedSyncWorkId = null;
    private final OnBackPressedCallback editModeBackCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            setEditMode(false);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_week, container, false);

        recyclerView = root.findViewById(R.id.recycler_tasks_week);
        swipeRefreshLayout = root.findViewById(R.id.swipe_refresh_week);
        textWeekHeader = root.findViewById(R.id.text_week_number);
        setupSwipeRefresh();
        EdgeToEdgeHelper.applyBottomPadding(recyclerView);
        EdgeToEdgeHelper.applyBottomPadding(root.findViewById(R.id.layout_edit_actions));
        
        root.findViewById(R.id.btn_cancel_edit).setOnClickListener(v -> setEditMode(false));
        root.findViewById(R.id.btn_confirm_edit).setOnClickListener(v -> confirmBulkCompletion());

        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        adapter = new TaskAdapter();
        recyclerView.setAdapter(adapter);
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), editModeBackCallback);

        requireActivity().addMenuProvider(new androidx.core.view.MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull android.view.Menu menu, @NonNull android.view.MenuInflater menuInflater) {
                if (!isEditMode) {
                    android.view.MenuItem todayItem = menu.add(0, 101, 0, R.string.today);
                    todayItem.setIcon(R.drawable.ic_today);
                    todayItem.setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM);

                    menu.add(0, 100, 1, R.string.edit).setIcon(R.drawable.ic_edit);
                }
            }

            @Override
            public boolean onMenuItemSelected(@NonNull android.view.MenuItem menuItem) {
                if (menuItem.getItemId() == 101) {
                    jumpToToday();
                    return true;
                } else if (menuItem.getItemId() == 100) {
                    setEditMode(true);
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner(), androidx.lifecycle.Lifecycle.State.RESUMED);

        // Adjust to the beginning of the week for the currently selected date
        currentWeekStart = alignToStartOfWeek(DateManager.getInstance().getSelectedDate());

        setupSwipeDetection(root);
        
        updateHeader();
        loadTasks();
        return root;
    }

    @VisibleForTesting
    @NonNull
    static LocalDate alignToStartOfWeek(@NonNull LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    @VisibleForTesting
    @NonNull
    static String formatWeekDateRange(
            @NonNull LocalDate weekStart,
            @NonNull DateTimeFormatter dayFormatter,
            @NonNull DateTimeFormatter fullMonthFormatter
    ) {
        LocalDate weekEnd = weekStart.plusDays(6);
        if (weekStart.getMonth() == weekEnd.getMonth()) {
            return dayFormatter.format(weekStart) + "-"
                    + dayFormatter.format(weekEnd) + " "
                    + fullMonthFormatter.format(weekEnd);
        }
        return dayFormatter.format(weekStart) + " " + fullMonthFormatter.format(weekStart) + " - "
                + dayFormatter.format(weekEnd) + " " + fullMonthFormatter.format(weekEnd);
    }

    private void jumpToToday() {
        LocalDate today = LocalDate.now();
        DateManager.getInstance().setSelectedDate(today);
        currentWeekStart = alignToStartOfWeek(today);
        updateHeader();
        loadTasks();
    }

    private void updateHeader() {
        int weekNum = currentWeekStart.get(WeekFields.ISO.weekOfWeekBasedYear());
        String dateRange = formatWeekDateRange(currentWeekStart, dayFormat, fullMonthFormat);
        textWeekHeader.setText(getString(R.string.week_header_format, weekNum, dateRange));
    }

    private void setupSwipeDetection(@NonNull View root) {
        HorizontalSwipeHelper.OnHorizontalSwipeListener swipeListener =
                new HorizontalSwipeHelper.OnHorizontalSwipeListener() {
                    @Override
                    public void onSwipeRight() {
                        changeWeek(-1);
                    }

                    @Override
                    public void onSwipeLeft() {
                        changeWeek(1);
                    }
                };
        HorizontalSwipeHelper.attachToRecyclerView(recyclerView, () -> !isEditMode, swipeListener);
        HorizontalSwipeHelper.attachToView(root, true, () -> !isEditMode, swipeListener);
        HorizontalSwipeHelper.attachToView(
                root.findViewById(R.id.layout_week_header),
                true,
                () -> !isEditMode,
                swipeListener
        );
    }

    private void changeWeek(int weeks) {
        currentWeekStart = currentWeekStart.plusWeeks(weeks);
        DateManager.getInstance().setSelectedDate(currentWeekStart);
        if (!isAdded() || getView() == null) {
            return;
        }
        updateHeader();
        loadTasks();
    }

    @Override
    public void refreshData() {
        if (!isAdded() || getView() == null) {
            return;
        }
        updateHeader();
        loadTasks();
    }

    @Override
    public void onResume() {
        super.onResume();
        applyThemeColor();
        updateSwipeRefreshEnabled();
        updateHeader();
        loadTasks();
    }

    private void setupSwipeRefresh() {
        if (swipeRefreshLayout == null) {
            return;
        }
        swipeRefreshLayout.setOnRefreshListener(() -> {
            if (getActivity() instanceof MainActivity) {
                boolean started = ((MainActivity) getActivity()).triggerManualSyncFromUi(false);
                if (started) {
                    awaitingRefreshSync = true;
                } else {
                    swipeRefreshLayout.setRefreshing(false);
                }
            } else {
                swipeRefreshLayout.setRefreshing(false);
            }
        });
        updateSwipeRefreshEnabled();

        WorkManager.getInstance(requireContext())
                .getWorkInfosForUniqueWorkLiveData(SyncScheduler.UNIQUE_MANUAL_SYNC)
                .observe(getViewLifecycleOwner(), workInfos -> {
                    if (workInfos == null || workInfos.isEmpty()) {
                        return;
                    }
                    WorkInfo info = workInfos.get(0);
                    if (!info.getState().isFinished()) {
                        return;
                    }
                    if (!awaitingRefreshSync) {
                        lastFinishedSyncWorkId = info.getId();
                        return;
                    }
                    if (info.getId().equals(lastFinishedSyncWorkId)) {
                        return;
                    }
                    lastFinishedSyncWorkId = info.getId();
                    awaitingRefreshSync = false;
                    if (swipeRefreshLayout != null) {
                        swipeRefreshLayout.setRefreshing(false);
                    }
                });
    }

    private void updateSwipeRefreshEnabled() {
        if (swipeRefreshLayout == null) {
            return;
        }
        boolean canRefresh = !isEditMode
                && getContext() != null
                && new PreferencesManager(getContext()).isGoogleDriveMode();
        swipeRefreshLayout.setEnabled(canRefresh);
        if (!canRefresh) {
            awaitingRefreshSync = false;
            swipeRefreshLayout.setRefreshing(false);
        }
    }

    private void applyThemeColor() {
        if (getContext() == null) return;
        int appTextColor = new PreferencesManager(getContext()).getAppTextColor(android.graphics.Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(appTextColor);
        if (textWeekHeader != null) {
            textWeekHeader.setTextColor(appTextColor);
        }
        if (swipeRefreshLayout != null) {
            swipeRefreshLayout.setColorSchemeColors(appTextColor);
        }
        if (adapter != null) {
            adapter.setAppTextColor(appTextColor);
        }
        if (getView() != null) {
            com.google.android.material.button.MaterialButton btnConfirm = getView().findViewById(R.id.btn_confirm_edit);
            if (btnConfirm != null) {
                btnConfirm.setBackgroundTintList(android.content.res.ColorStateList.valueOf(appTextColor));
                btnConfirm.setTextColor(onThemeColor);
            }
        }
    }

    @VisibleForTesting
    @NonNull
    static List<TaskListItem> buildWeekDisplayItems(
            @NonNull LocalDate weekStart,
            @NonNull List<Task> oneTime,
            @NonNull List<Task> recurring,
            @NonNull ZoneId zoneId
    ) {
        Map<LocalDate, List<Task>> oneTimeByDate = new HashMap<>();
        for (Task t : oneTime) {
            LocalDate date = RecurrenceUtils.toLocalDate(t.getDateTime(), zoneId);
            oneTimeByDate.computeIfAbsent(date, k -> new ArrayList<>()).add(t);
        }
        List<RecurrenceUtils.PreparedRecurringTask> preparedRecurring = new ArrayList<>(recurring.size());
        for (Task t : recurring) {
            preparedRecurring.add(RecurrenceUtils.prepareRecurringTask(t, zoneId));
        }

        List<TaskListItem> displayItems = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate day = weekStart.plusDays(i);
            long dayStartMillis = RecurrenceUtils.getStartOfDayMillis(day, zoneId);

            List<Task> dayOneTime = oneTimeByDate.get(day);
            List<Task> dayTasks = dayOneTime != null ? new ArrayList<>(dayOneTime) : new ArrayList<>();

            for (RecurrenceUtils.PreparedRecurringTask prepared : preparedRecurring) {
                if (prepared.occursOn(day)) {
                    int taskId = prepared.getTask().getId();
                    boolean alreadyAdded = false;
                    for (Task existing : dayTasks) {
                        if (existing.getId() == taskId) {
                            alreadyAdded = true;
                            break;
                        }
                    }
                    if (!alreadyAdded) {
                        dayTasks.add(prepared.createOccurrence(day, zoneId));
                    }
                }
            }
            dayTasks.sort(Comparator.comparingLong(Task::getDateTime));
            displayItems.addAll(TaskListItem.buildDayRows(dayTasks, dayStartMillis));
        }
        return displayItems;
    }

    private void loadTasks() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final LocalDate targetWeekStart = currentWeekStart;
        AppDatabase.databaseExecutor.execute(() -> {
            ZoneId zoneId = ZoneId.systemDefault();
            long start = RecurrenceUtils.getStartOfDayMillis(targetWeekStart, zoneId);
            long end = RecurrenceUtils.getEndOfDayMillis(targetWeekStart.plusDays(6), zoneId);

            TaskRepository.RangeTasksSnapshot snapshot =
                    new TaskRepository(appContext).getTasksForRangeSync(start, end);
            List<TaskListItem> displayItems = buildWeekDisplayItems(
                    targetWeekStart,
                    snapshot.oneTimeTasks(),
                    snapshot.recurringTasks(),
                    zoneId
            );

            ContextCompat.getMainExecutor(appContext).execute(() -> {
                if (!isAdded() || getView() == null) {
                    return;
                }
                adapter.submitItems(displayItems);
            });
        });
    }

    private void setEditMode(boolean enabled) {
        isEditMode = enabled;
        editModeBackCallback.setEnabled(enabled);
        updateSwipeRefreshEnabled();
        adapter.setEditMode(enabled);
        if (getView() != null) {
            getView().findViewById(R.id.layout_edit_actions).setVisibility(enabled ? View.VISIBLE : View.GONE);
            if (getActivity() != null) {
                if (getActivity() instanceof MainActivity main) {
                    main.setMainUiVisible(!enabled);
                    if (enabled) main.setToolbarTitle(getString(R.string.bulk_edit_toolbar_title));
                    else main.setToolbarTitle(getString(R.string.app_name));
                }
                getActivity().invalidateOptionsMenu();
            }
        }
    }

    private void confirmBulkCompletion() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final List<TaskSelectionKey.BulkToggleTarget> targets =
                TaskSelectionKey.buildBulkToggleTargets(
                        adapter.getItemsSnapshot(),
                        adapter.getSelectedTaskKeysSnapshot()
                );
        if (targets.isEmpty()) {
            setEditMode(false);
            return;
        }
        TaskRepository repository = new TaskRepository(appContext);

        AppDatabase.databaseExecutor.execute(() -> {
            for (TaskSelectionKey.BulkToggleTarget target : targets) {
                repository.toggleTaskCompletionInternalSync(target.task(), target.shouldBeCompleted());
            }
            repository.notifyTasksMutated();
            ContextCompat.getMainExecutor(appContext).execute(() -> {
                if (!isAdded() || getView() == null) {
                    return;
                }
                setEditMode(false);
                loadTasks();
            });
        });
    }
}