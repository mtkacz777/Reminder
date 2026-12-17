package app.mtkacz.reminder.ui;

import android.content.Context;
import android.graphics.Color;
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

import com.google.android.material.progressindicator.CircularProgressIndicator;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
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
import app.mtkacz.reminder.adapter.ScheduleAdapter;
import app.mtkacz.reminder.adapter.ScheduleListItem;
import app.mtkacz.reminder.adapter.TaskSelectionKey;
import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.sync.SyncScheduler;
import app.mtkacz.reminder.util.DateManager;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Chronological agenda fragment displaying upcoming one-time and recurring tasks grouped by
 * month and week via {@link ScheduleAdapter}, along with an optional banner to mark overdue
 * tasks as completed, pull-to-refresh cloud sync, and bulk completion edit mode.
 */
public class ScheduleFragment extends Fragment implements RefreshableView {

    @VisibleForTesting
    enum EmptyStateMode {
        CONTENT,
        SYNC_LOADING,
        EMPTY
    }

    private RecyclerView recyclerView;
    private SwipeRefreshLayout swipeRefreshLayout;
    private View layoutSyncLoading;
    private CircularProgressIndicator progressSyncSchedule;
    private TextView textNoTasks;
    private ScheduleAdapter adapter;
    private YearMonth futureLoadMonth = YearMonth.now();
    private YearMonth pastLoadMonth = YearMonth.now();
    private final List<ScheduleListItem> allItems = new ArrayList<>();
    private final DateTimeFormatter dayFormat = DateTimeFormatter.ofPattern("d", Locale.getDefault());
    private final DateTimeFormatter fullMonthFormat = DateTimeFormatter.ofPattern("MMMM", Locale.getDefault());
    private final DateTimeFormatter monthHeaderFormat = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault());
    private boolean isLoadingFuture = false;
    private boolean isLoadingPast = false;
    private boolean isFirstLoad = true;
    private boolean hasScrolledToInitialPosition = false;
    private boolean isInitialLoadPending = true;
    private boolean isSyncInProgress = false;
    private boolean isEditMode = false;
    private boolean awaitingRefreshSync = false;
    private UUID lastFinishedSyncWorkId = null;
    private long lastLoadedDataVersion = -1L;
    private LocalDate lastLoadedToday = null;
    private Locale lastLoadedLocale = null;
    private final OnBackPressedCallback editModeBackCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            setEditMode(false);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_schedule, container, false);

        recyclerView = root.findViewById(R.id.recycler_schedule);
        swipeRefreshLayout = root.findViewById(R.id.swipe_refresh_schedule);
        layoutSyncLoading = root.findViewById(R.id.layout_sync_loading);
        progressSyncSchedule = root.findViewById(R.id.progress_sync_schedule);
        textNoTasks = root.findViewById(R.id.text_no_tasks_schedule);

        allItems.clear();
        hasScrolledToInitialPosition = false;
        isInitialLoadPending = true;
        isSyncInProgress = false;
        lastLoadedDataVersion = -1L;
        lastLoadedToday = null;
        lastLoadedLocale = null;

        setupSwipeRefresh();
        View editActions = root.findViewById(R.id.layout_edit_actions);
        EdgeToEdgeHelper.applyBottomPadding(recyclerView);
        EdgeToEdgeHelper.applyBottomPadding(editActions);
        root.findViewById(R.id.btn_cancel_edit).setOnClickListener(v -> setEditMode(false));
        root.findViewById(R.id.btn_confirm_edit).setOnClickListener(v -> confirmBulkCompletion());

        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        adapter = new ScheduleAdapter();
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
                    menu.add(0, 102, 2, R.string.mark_past_as_completed);
                }
            }

            @Override
            public boolean onMenuItemSelected(@NonNull android.view.MenuItem menuItem) {
                if (menuItem.getItemId() == 101) {
                    DateManager.getInstance().setSelectedDate(LocalDate.now());
                    loadInitialData(true);
                    return true;
                } else if (menuItem.getItemId() == 100) {
                    setEditMode(true);
                    return true;
                } else if (menuItem.getItemId() == 102) {
                    markPastTasksAsCompleted();
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner(), androidx.lifecycle.Lifecycle.State.RESUMED);

        recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                // dy > 0 scrolling towards future
                if (dy > 0 && !isLoadingFuture && !recyclerView.canScrollVertically(1)) {
                    loadNextFutureMonth();
                }
                // dy < 0 scrolling towards past
                if (dy < 0 && !isLoadingPast && !recyclerView.canScrollVertically(-1)) {
                    loadNextPastMonth();
                }
            }
        });

        return root;
    }

    @Override
    public void refreshData() {
        if (!isAdded() || getView() == null) {
            return;
        }
        loadInitialData(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getContext() != null) {
            int appTextColor = new PreferencesManager(getContext()).getAppTextColor(Color.GRAY);
            int onThemeColor = PreferencesManager.getContrastColor(appTextColor);
            adapter.setAppTextColor(appTextColor);
            if (swipeRefreshLayout != null) {
                swipeRefreshLayout.setColorSchemeColors(appTextColor);
            }
            if (progressSyncSchedule != null) {
                progressSyncSchedule.setIndicatorColor(appTextColor);
            }
            if (getView() != null) {
                com.google.android.material.button.MaterialButton btnConfirm = getView().findViewById(R.id.btn_confirm_edit);
                if (btnConfirm != null) {
                    btnConfirm.setBackgroundTintList(android.content.res.ColorStateList.valueOf(appTextColor));
                    btnConfirm.setTextColor(onThemeColor);
                }
            }
        }
        updateSwipeRefreshEnabled();
        updateEmptyAndLoadingViews();

        if (shouldReloadSchedule(
                isFirstLoad,
                TaskRepository.getDataVersion(),
                lastLoadedDataVersion,
                LocalDate.now(),
                lastLoadedToday,
                Locale.getDefault(),
                lastLoadedLocale
        )) {
            loadInitialData(isFirstLoad);
        }
        isFirstLoad = false;
    }

    @VisibleForTesting
    static boolean shouldReloadSchedule(
            boolean isFirstLoad,
            long currentDataVersion,
            long lastLoadedDataVersion,
            @NonNull LocalDate today,
            @Nullable LocalDate lastLoadedToday,
            @NonNull Locale currentLocale,
            @Nullable Locale lastLoadedLocale
    ) {
        if (isFirstLoad || lastLoadedDataVersion < 0L) {
            return true;
        }
        if (currentDataVersion != lastLoadedDataVersion) {
            return true;
        }
        if (!today.equals(lastLoadedToday)) {
            return true;
        }
        return !currentLocale.equals(lastLoadedLocale);
    }

    @VisibleForTesting
    static boolean shouldScrollToTodayTarget(
            boolean explicitScrollToToday,
            boolean hasScrolledToInitialPosition,
            boolean hasItems
    ) {
        return hasItems && (explicitScrollToToday || !hasScrolledToInitialPosition);
    }

    @VisibleForTesting
    static int resolveTodayScrollTarget(
            @NonNull List<ScheduleListItem> items,
            long todayStartMillis
    ) {
        int firstUpcomingTaskPos = -1;
        for (int i = 0; i < items.size(); i++) {
            ScheduleListItem item = items.get(i);
            if (item instanceof ScheduleListItem.TaskRow row && row.task().getDateTime() >= todayStartMillis) {
                firstUpcomingTaskPos = i;
                break;
            }
        }
        if (firstUpcomingTaskPos == -1) {
            return items.size();
        }
        int scrollTarget = firstUpcomingTaskPos;
        if (scrollTarget > 0 && items.get(scrollTarget - 1) instanceof ScheduleListItem.WeekHeader) {
            scrollTarget--;
            if (scrollTarget > 0 && items.get(scrollTarget - 1) instanceof ScheduleListItem.MonthHeader) {
                scrollTarget--;
            }
        }
        return scrollTarget;
    }

    @VisibleForTesting
    static boolean isManualSyncActive(@Nullable WorkInfo.State state, boolean isGoogleDriveMode) {
        if (!isGoogleDriveMode || state == null) {
            return false;
        }
        return state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.RUNNING;
    }

    @VisibleForTesting
    @NonNull
    static EmptyStateMode resolveEmptyStateMode(
            boolean hasItems,
            boolean isInitialLoadPending,
            boolean isSyncInProgress
    ) {
        if (hasItems) {
            return EmptyStateMode.CONTENT;
        }
        if (isSyncInProgress) {
            return EmptyStateMode.SYNC_LOADING;
        }
        if (isInitialLoadPending) {
            return EmptyStateMode.CONTENT;
        }
        return EmptyStateMode.EMPTY;
    }

    private void updateEmptyAndLoadingViews() {
        EmptyStateMode mode = resolveEmptyStateMode(
                !allItems.isEmpty(),
                isInitialLoadPending,
                isSyncInProgress
        );
        if (layoutSyncLoading != null) {
            layoutSyncLoading.setVisibility(mode == EmptyStateMode.SYNC_LOADING ? View.VISIBLE : View.GONE);
        }
        if (textNoTasks != null) {
            textNoTasks.setVisibility(mode == EmptyStateMode.EMPTY ? View.VISIBLE : View.GONE);
        }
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
                    Context ctx = getContext();
                    boolean isDriveMode = ctx != null && new PreferencesManager(ctx).isGoogleDriveMode();
                    WorkInfo info = (workInfos != null && !workInfos.isEmpty()) ? workInfos.get(0) : null;
                    WorkInfo.State state = info != null ? info.getState() : null;

                    boolean wasSyncInProgress = isSyncInProgress;
                    isSyncInProgress = isManualSyncActive(state, isDriveMode);

                    if (wasSyncInProgress && !isSyncInProgress
                            && state == WorkInfo.State.SUCCEEDED
                            && allItems.isEmpty()) {
                        isInitialLoadPending = true;
                        loadInitialData(false);
                    }
                    updateEmptyAndLoadingViews();

                    if (info == null || !state.isFinished()) {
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
        boolean isDriveMode = getContext() != null
                && new PreferencesManager(getContext()).isGoogleDriveMode();
        boolean canRefresh = !isEditMode && isDriveMode;
        swipeRefreshLayout.setEnabled(canRefresh);
        if (!canRefresh) {
            awaitingRefreshSync = false;
            swipeRefreshLayout.setRefreshing(false);
        }
        if (!isDriveMode) {
            isSyncInProgress = false;
        }
    }

    private void loadInitialData(boolean shouldScrollToToday) {
        Context context = getContext();
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final Locale loadLocale = Locale.getDefault();
        AppDatabase.databaseExecutor.execute(() -> {
            final long snapshotVersion = TaskRepository.getDataVersion();
            TaskRepository repository = new TaskRepository(appContext);
            ZoneId zoneId = ZoneId.systemDefault();
            LocalDate today = LocalDate.now(zoneId);
            long todayStartMillis = RecurrenceUtils.getStartOfDayMillis(today, zoneId);

            List<Task> allTasks = repository.getAllTasksSync();
            final boolean showAlert = TaskRepository.hasOverdueUncompletedTasks(allTasks, todayStartMillis);

            List<Task> oneTimeTasks = new ArrayList<>();
            List<RecurrenceUtils.PreparedRecurringTask> preparedRecurring = new ArrayList<>();
            for (Task t : allTasks) {
                if (!TaskConstants.isRecurring(t.getRecurrenceType())) {
                    oneTimeTasks.add(t);
                } else {
                    preparedRecurring.add(RecurrenceUtils.prepareRecurringTask(t, zoneId));
                }
            }
            Map<LocalDate, List<Task>> oneTimeByDate = groupOneTimeTasksByDate(oneTimeTasks, zoneId);

            // 2. Prepare data window (6 months back, 18 months ahead)
            List<ScheduleListItem> initialItems = new ArrayList<>();
            YearMonth loadPtr = YearMonth.from(today).minusMonths(6);
            final YearMonth newPastLoadMonth = loadPtr;

            for (int i = 0; i < 24; i++) {
                initialItems.addAll(buildMonthItems(
                        loadPtr,
                        oneTimeByDate,
                        preparedRecurring,
                        zoneId,
                        dayFormat,
                        fullMonthFormat,
                        monthHeaderFormat,
                        loadLocale
                ));
                loadPtr = loadPtr.plusMonths(1);
            }
            final YearMonth newFutureLoadMonth = loadPtr;

            // 3. Find position for the first task from today (or nearest future task) and the alert
            int scrollTarget = resolveTodayScrollTarget(initialItems, todayStartMillis);

            // Insert alert before today's/upcoming tasks
            if (showAlert) {
                initialItems.add(scrollTarget, new ScheduleListItem.PastInfo());
            }

            final int finalTarget = Math.min(scrollTarget, Math.max(0, initialItems.size() - 1));
            ContextCompat.getMainExecutor(appContext).execute(() -> {
                if (!isAdded() || getView() == null) {
                    return;
                }
                pastLoadMonth = newPastLoadMonth;
                futureLoadMonth = newFutureLoadMonth;
                lastLoadedDataVersion = snapshotVersion;
                lastLoadedToday = today;
                lastLoadedLocale = loadLocale;

                allItems.clear();
                allItems.addAll(initialItems);
                isInitialLoadPending = false;
                adapter.markCompletedItemsSelected(initialItems);

                final boolean shouldScroll = shouldScrollToTodayTarget(
                        shouldScrollToToday,
                        hasScrolledToInitialPosition,
                        !initialItems.isEmpty()
                );
                if (shouldScroll) {
                    hasScrolledToInitialPosition = true;
                }
                final Runnable commitCallback = shouldScroll
                        ? () -> {
                            if (isAdded() && getView() != null) {
                                scrollToPosition(finalTarget);
                            }
                        }
                        : null;
                adapter.submitItems(new ArrayList<>(allItems), commitCallback);

                updateEmptyAndLoadingViews();
            });
        });
    }

    @VisibleForTesting
    @NonNull
    static Map<LocalDate, List<Task>> groupOneTimeTasksByDate(
            @NonNull List<Task> oneTimeTasks,
            @NonNull ZoneId zoneId
    ) {
        Map<LocalDate, List<Task>> grouped = new HashMap<>();
        for (Task t : oneTimeTasks) {
            LocalDate date = RecurrenceUtils.toLocalDate(t.getDateTime(), zoneId);
            grouped.computeIfAbsent(date, k -> new ArrayList<>()).add(t);
        }
        return grouped;
    }

    private List<ScheduleListItem> getSyncMonthItems(
            @NonNull YearMonth month,
            @NonNull TaskRepository repository,
            @NonNull ZoneId zoneId,
            @NonNull Locale locale
    ) {
        long start = RecurrenceUtils.getStartOfDayMillis(month.atDay(1), zoneId);
        long end = RecurrenceUtils.getEndOfDayMillis(month.atEndOfMonth(), zoneId);
        TaskRepository.RangeTasksSnapshot snapshot = repository.getTasksForRangeSync(start, end);
        Map<LocalDate, List<Task>> oneTimeByDate = groupOneTimeTasksByDate(snapshot.oneTimeTasks(), zoneId);
        List<RecurrenceUtils.PreparedRecurringTask> preparedRecurring =
                new ArrayList<>(snapshot.recurringTasks().size());
        for (Task t : snapshot.recurringTasks()) {
            preparedRecurring.add(RecurrenceUtils.prepareRecurringTask(t, zoneId));
        }
        return buildMonthItems(
                month,
                oneTimeByDate,
                preparedRecurring,
                zoneId,
                dayFormat,
                fullMonthFormat,
                monthHeaderFormat,
                locale
        );
    }

    @VisibleForTesting
    @NonNull
    static List<ScheduleListItem> buildMonthItems(
            @NonNull YearMonth month,
            @NonNull Map<LocalDate, List<Task>> oneTimeByDate,
            @NonNull List<RecurrenceUtils.PreparedRecurringTask> preparedRecurring,
            @NonNull ZoneId zoneId,
            @NonNull DateTimeFormatter dayFormat,
            @NonNull DateTimeFormatter fullMonthFormat,
            @NonNull DateTimeFormatter monthHeaderFormat,
            @NonNull Locale locale
    ) {
        List<ScheduleListItem> monthItems = new ArrayList<>();
        ScheduleListItem.MonthHeader monthHeader = new ScheduleListItem.MonthHeader(
                month,
                formatMonthHeader(month, monthHeaderFormat, locale)
        );

        int lastWeekNumber = -1;
        ScheduleListItem.WeekHeader pendingWeekHeader = null;
        int daysInMonth = month.lengthOfMonth();
        for (int i = 1; i <= daysInMonth; i++) {
            LocalDate day = month.atDay(i);

            int currentWeek = day.get(WeekFields.ISO.weekOfWeekBasedYear());
            if (currentWeek != lastWeekNumber) {
                LocalDate weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                LocalDate weekEnd = weekStart.plusDays(6);

                String dateRange;
                if (weekStart.getMonth() == weekEnd.getMonth()) {
                    dateRange = dayFormat.format(weekStart) + "-"
                            + dayFormat.format(weekEnd) + " "
                            + fullMonthFormat.format(weekEnd);
                } else {
                    dateRange = dayFormat.format(weekStart) + " " + fullMonthFormat.format(weekStart) + " - "
                            + dayFormat.format(weekEnd) + " " + fullMonthFormat.format(weekEnd);
                }

                pendingWeekHeader = new ScheduleListItem.WeekHeader(month, currentWeek, dateRange);
                lastWeekNumber = currentWeek;
            }

            List<Task> dayOneTime = oneTimeByDate.get(day);
            List<Task> dayTasks = dayOneTime != null ? new ArrayList<>(dayOneTime) : new ArrayList<>();
            for (RecurrenceUtils.PreparedRecurringTask prepared : preparedRecurring) {
                if (prepared.occursOn(day)) {
                    dayTasks.add(prepared.createOccurrence(day, zoneId));
                }
            }

            if (!dayTasks.isEmpty()) {
                if (monthItems.isEmpty()) {
                    monthItems.add(monthHeader);
                }
                if (pendingWeekHeader != null) {
                    monthItems.add(pendingWeekHeader);
                    pendingWeekHeader = null;
                }
                dayTasks.sort(Comparator.comparingLong(Task::getDateTime));
                for (int taskIdx = 0; taskIdx < dayTasks.size(); taskIdx++) {
                    monthItems.add(new ScheduleListItem.TaskRow(dayTasks.get(taskIdx), taskIdx == 0));
                }
            }
        }
        return monthItems;
    }

    private void scrollToPosition(int position) {
        if (recyclerView == null) {
            return;
        }
        int finalPosition = Math.max(0, position);
        recyclerView.post(() -> {
            if (!isAdded() || getView() == null || recyclerView == null) {
                return;
            }
            LinearLayoutManager lm = (LinearLayoutManager) recyclerView.getLayoutManager();
            if (lm != null) {
                lm.scrollToPositionWithOffset(finalPosition, 0);
            }
        });
    }

    private void loadNextFutureMonth() {
        if (isLoadingFuture) return;
        Context context = getContext();
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final Locale loadLocale = Locale.getDefault();
        isLoadingFuture = true;
        final YearMonth initialFutureMonth = futureLoadMonth;
        AppDatabase.databaseExecutor.execute(() -> {
            TaskRepository repository = new TaskRepository(appContext);
            ZoneId zoneId = ZoneId.systemDefault();
            List<ScheduleListItem> items = new ArrayList<>();
            YearMonth ptr = initialFutureMonth;
            int monthsChecked = 0;
            while (items.isEmpty() && monthsChecked < 12) {
                items.addAll(getSyncMonthItems(ptr, repository, zoneId, loadLocale));
                ptr = ptr.plusMonths(1);
                monthsChecked++;
            }
            final int monthsAdvanced = monthsChecked;
            ContextCompat.getMainExecutor(appContext).execute(() -> {
                isLoadingFuture = false;
                if (!isAdded() || getView() == null) {
                    return;
                }
                futureLoadMonth = futureLoadMonth.plusMonths(monthsAdvanced);
                if (!items.isEmpty()) {
                    allItems.addAll(items);
                    adapter.markCompletedItemsSelected(items);
                    adapter.submitItems(new ArrayList<>(allItems), null);
                }
            });
        });
    }

    private void loadNextPastMonth() {
        if (isLoadingPast) return;
        Context context = getContext();
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final Locale loadLocale = Locale.getDefault();
        isLoadingPast = true;
        final YearMonth initialPastMonth = pastLoadMonth;
        AppDatabase.databaseExecutor.execute(() -> {
            TaskRepository repository = new TaskRepository(appContext);
            ZoneId zoneId = ZoneId.systemDefault();
            List<ScheduleListItem> items = new ArrayList<>();
            YearMonth ptr = initialPastMonth;
            int monthsChecked = 0;
            while (items.isEmpty() && monthsChecked < 12) {
                ptr = ptr.minusMonths(1);
                items.addAll(0, getSyncMonthItems(ptr, repository, zoneId, loadLocale));
                monthsChecked++;
            }
            final int monthsAdvanced = monthsChecked;
            ContextCompat.getMainExecutor(appContext).execute(() -> {
                isLoadingPast = false;
                if (!isAdded() || getView() == null) {
                    return;
                }
                pastLoadMonth = pastLoadMonth.minusMonths(monthsAdvanced);
                if (!items.isEmpty()) {
                    allItems.addAll(0, items);
                    adapter.markCompletedItemsSelected(items);
                    adapter.submitItems(new ArrayList<>(allItems), null);
                }
            });
        });
    }

    @NonNull
    private static String formatMonthHeader(
            @NonNull YearMonth month,
            @NonNull DateTimeFormatter monthHeaderFormat,
            @NonNull Locale locale
    ) {
        String monthTitle = monthHeaderFormat.format(month);
        if (!monthTitle.isEmpty()) {
            monthTitle = monthTitle.substring(0, 1).toUpperCase(locale) + monthTitle.substring(1);
        }
        return monthTitle;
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
                loadInitialData(false);
            });
        });
    }

    private void markPastTasksAsCompleted() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        new TaskRepository(appContext).markPastTasksAsCompleted(() ->
                ContextCompat.getMainExecutor(appContext).execute(() -> {
                    if (!isAdded() || getView() == null) {
                        return;
                    }
                    loadInitialData(false);
                }));
    }
}
