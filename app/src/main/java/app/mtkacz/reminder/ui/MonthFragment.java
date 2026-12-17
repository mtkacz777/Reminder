package app.mtkacz.reminder.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.adapter.TaskItemBinder;
import app.mtkacz.reminder.adapter.TaskListItem;
import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.util.DateManager;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.HorizontalSwipeHelper;
import app.mtkacz.reminder.util.PickerHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Monthly grid calendar fragment rendering a 42-cell month matrix with per-day task indicators
 * alongside a detail list of tasks for the currently selected day ({@link DateManager}),
 * supporting horizontal month swipes ({@link HorizontalSwipeHelper}) and quick date jumping.
 */
public class MonthFragment extends Fragment implements RefreshableView {

    private static final int CALENDAR_GRID_CELL_COUNT = 42;

    @VisibleForTesting
    record CalendarDayItem(
            @NonNull LocalDate date,
            boolean isCurrentMonth,
            int taskCount,
            boolean isToday,
            boolean isSelected,
            int accentColor
    ) {}

    @VisibleForTesting
    static final DiffUtil.ItemCallback<CalendarDayItem> CALENDAR_DAY_DIFF_CALLBACK =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull CalendarDayItem oldItem, @NonNull CalendarDayItem newItem) {
                    return oldItem.date().equals(newItem.date());
                }

                @Override
                public boolean areContentsTheSame(@NonNull CalendarDayItem oldItem, @NonNull CalendarDayItem newItem) {
                    return oldItem.equals(newItem);
                }
            };

    private RecyclerView calendarRecyclerView;
    private TextView textCurrentMonth;
    private FloatingActionButton fabGotoDay, fabGotoWeek;
    private YearMonth currentDisplayMonth = YearMonth.from(DateManager.getInstance().getSelectedDate());
    private YearMonth loadedMonth = null;
    private Map<Integer, Integer> loadedTaskCounts = Map.of();
    private Integer selectedDay = null;
    private int currentAppTextColor = Color.GRAY;
    private final DateTimeFormatter monthFormat =
            DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault());
    private CalendarAdapter calendarAdapter;
    private RecyclerView recyclerDayTasks;
    private TextView textTasksHeader;
    private DayTasksAdapter dayTasksAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_month, container, false);

        calendarRecyclerView = root.findViewById(R.id.calendar_grid);
        textCurrentMonth = root.findViewById(R.id.text_current_month);
        fabGotoDay = root.findViewById(R.id.fab_goto_day);
        fabGotoWeek = root.findViewById(R.id.fab_goto_week);
        recyclerDayTasks = root.findViewById(R.id.recycler_day_tasks);
        textTasksHeader = root.findViewById(R.id.text_tasks_header);

        EdgeToEdgeHelper.applyBottomPadding(recyclerDayTasks);
        EdgeToEdgeHelper.applyBottomMargin(fabGotoDay);
        EdgeToEdgeHelper.applyBottomMargin(fabGotoWeek);

        calendarRecyclerView.setLayoutManager(new GridLayoutManager(requireContext(), 7));
        calendarRecyclerView.setItemAnimator(null);
        calendarAdapter = new CalendarAdapter(calendarRecyclerView, this::onCalendarDayClicked);
        calendarRecyclerView.setAdapter(calendarAdapter);

        recyclerDayTasks.setLayoutManager(new LinearLayoutManager(getContext()));
        dayTasksAdapter = new DayTasksAdapter();
        recyclerDayTasks.setAdapter(dayTasksAdapter);

        currentDisplayMonth = YearMonth.from(DateManager.getInstance().getSelectedDate());
        textCurrentMonth.setOnClickListener(v -> showDatePicker());

        fabGotoDay.setOnClickListener(v -> navigateTo(R.id.navigation_day));
        fabGotoWeek.setOnClickListener(v -> navigateTo(R.id.navigation_week));

        requireActivity().addMenuProvider(new androidx.core.view.MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull android.view.Menu menu, @NonNull android.view.MenuInflater menuInflater) {
                android.view.MenuItem todayItem = menu.add(0, 101, 0, R.string.today);
                todayItem.setIcon(R.drawable.ic_today);
                todayItem.setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM);
            }

            @Override
            public boolean onMenuItemSelected(@NonNull android.view.MenuItem menuItem) {
                if (menuItem.getItemId() == 101) {
                    jumpToToday();
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner(), androidx.lifecycle.Lifecycle.State.RESUMED);

        setupSwipeDetection(root);

        updateUI();
        return root;
    }

    private void jumpToToday() {
        LocalDate today = LocalDate.now();
        DateManager.getInstance().setSelectedDate(today);
        currentDisplayMonth = YearMonth.from(today);
        selectedDay = today.getDayOfMonth();
        fabGotoDay.show();
        fabGotoWeek.show();
        updateUI();
    }

    private void setupSwipeDetection(@NonNull View root) {
        HorizontalSwipeHelper.OnHorizontalSwipeListener swipeListener =
                new HorizontalSwipeHelper.OnHorizontalSwipeListener() {
                    @Override
                    public void onSwipeRight() {
                        changeMonth(-1);
                    }

                    @Override
                    public void onSwipeLeft() {
                        changeMonth(1);
                    }
                };
        HorizontalSwipeHelper.attachToRecyclerView(calendarRecyclerView, swipeListener);
        HorizontalSwipeHelper.attachToRecyclerView(recyclerDayTasks, swipeListener);
        HorizontalSwipeHelper.attachToView(root, true, null, swipeListener);
        HorizontalSwipeHelper.attachToView(root.findViewById(R.id.app_bar), true, null, swipeListener);
        HorizontalSwipeHelper.attachToView(root.findViewById(R.id.layout_week_days), true, null, swipeListener);
    }

    private void onCalendarDayClicked(@NonNull LocalDate dayDate) {
        selectedDay = dayDate.getDayOfMonth();
        YearMonth clickedMonth = YearMonth.from(dayDate);
        boolean monthChanged = !clickedMonth.equals(currentDisplayMonth);
        if (monthChanged) {
            currentDisplayMonth = clickedMonth;
            loadedMonth = null;
            loadedTaskCounts = Map.of();
        }
        fabGotoDay.show();
        fabGotoWeek.show();
        DateManager.getInstance().setSelectedDate(dayDate);
        updateUI();
    }

    private void hideNavigationFabs() {
        selectedDay = null;
        fabGotoDay.hide();
        fabGotoWeek.hide();
        submitCurrentCalendarGrid();
        if (textTasksHeader != null) textTasksHeader.setVisibility(View.GONE);
        if (recyclerDayTasks != null) recyclerDayTasks.setVisibility(View.GONE);
    }

    private void navigateTo(int navId) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).navigateToView(navId);
        }
    }

    private void changeMonth(int months) {
        currentDisplayMonth = currentDisplayMonth.plusMonths(months);
        loadedMonth = null;
        loadedTaskCounts = Map.of();
        DateManager.getInstance().setSelectedDate(currentDisplayMonth.atDay(1));
        hideNavigationFabs();
        updateUI();
    }

    private void updateUI() {
        String monthName = monthFormat.format(currentDisplayMonth);
        if (!monthName.isEmpty()) {
            monthName = monthName.substring(0, 1).toUpperCase(Locale.getDefault()) + monthName.substring(1);
        }
        textCurrentMonth.setText(monthName);
        submitCurrentCalendarGrid();
        loadTasksForMonth();
        loadTasksForSelectedDay();
    }

    private void submitCurrentCalendarGrid() {
        if (calendarAdapter == null) {
            return;
        }
        Map<Integer, Integer> countsForDisplay = currentDisplayMonth.equals(loadedMonth)
                ? loadedTaskCounts
                : Map.of();
        calendarAdapter.submitList(buildCalendarDays(
                currentDisplayMonth,
                countsForDisplay,
                LocalDate.now(),
                selectedDay,
                currentAppTextColor
        ));
    }

    @VisibleForTesting
    @NonNull
    static List<CalendarDayItem> buildCalendarDays(
            @NonNull YearMonth month,
            @NonNull Map<Integer, Integer> taskCounts,
            @NonNull LocalDate today,
            @Nullable Integer selectedDay,
            int accentColor
    ) {
        List<CalendarDayItem> items = new ArrayList<>(CALENDAR_GRID_CELL_COUNT);
        LocalDate startCell = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (int i = 0; i < CALENDAR_GRID_CELL_COUNT; i++) {
            LocalDate dayDate = startCell.plusDays(i);
            boolean isSameMonth = YearMonth.from(dayDate).equals(month);
            int dayNum = dayDate.getDayOfMonth();
            Integer rawCount = isSameMonth ? taskCounts.get(dayNum) : null;
            int count = rawCount != null ? Math.max(0, rawCount) : 0;
            boolean isToday = dayDate.equals(today);
            boolean isSelected = selectedDay != null && isSameMonth && selectedDay.equals(dayNum);
            items.add(new CalendarDayItem(dayDate, isSameMonth, count, isToday, isSelected, accentColor));
        }
        return Collections.unmodifiableList(items);
    }

    private void showDatePicker() {
        PickerHelper.showDatePicker(
                requireContext(),
                getChildFragmentManager(),
                "month_date_picker",
                R.string.select_date,
                currentDisplayMonth.atDay(1),
                pickedDate -> {
                    currentDisplayMonth = YearMonth.from(pickedDate);
                    DateManager.getInstance().setSelectedDate(currentDisplayMonth.atDay(1));
                    hideNavigationFabs();
                    updateUI();
                });
    }

    @Override
    public void refreshData() {
        if (!isAdded() || getView() == null) {
            return;
        }
        updateUI();
    }

    @Override
    public void onResume() {
        super.onResume();
        applyThemeColor();
        loadTasksForMonth();
        loadTasksForSelectedDay();
    }

    private void applyThemeColor() {
        if (getContext() == null) return;
        currentAppTextColor = new PreferencesManager(getContext()).getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(currentAppTextColor);
        if (textCurrentMonth != null) {
            textCurrentMonth.setTextColor(currentAppTextColor);
        }
        if (textTasksHeader != null) {
            textTasksHeader.setTextColor(currentAppTextColor);
        }
        if (fabGotoDay != null) {
            fabGotoDay.setBackgroundTintList(android.content.res.ColorStateList.valueOf(currentAppTextColor));
            fabGotoDay.setImageTintList(android.content.res.ColorStateList.valueOf(onThemeColor));
        }
        if (fabGotoWeek != null) {
            fabGotoWeek.setBackgroundTintList(android.content.res.ColorStateList.valueOf(currentAppTextColor));
            fabGotoWeek.setImageTintList(android.content.res.ColorStateList.valueOf(onThemeColor));
        }
        submitCurrentCalendarGrid();
    }

    private void loadTasksForMonth() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        final YearMonth targetMonth = currentDisplayMonth;
        AppDatabase.databaseExecutor.execute(() -> {
            ZoneId zoneId = ZoneId.systemDefault();
            long start = RecurrenceUtils.getStartOfDayMillis(targetMonth.atDay(1), zoneId);
            long end = RecurrenceUtils.getEndOfDayMillis(targetMonth.atEndOfMonth(), zoneId);

            TaskRepository.RangeTasksSnapshot snapshot =
                    new TaskRepository(appContext).getTasksForRangeSync(start, end);
            List<Task> oneTime = snapshot.oneTimeTasks();
            List<Task> recurring = snapshot.recurringTasks();

            List<RecurrenceUtils.PreparedRecurringTask> preparedRecurring =
                    new ArrayList<>(recurring.size());
            for (Task t : recurring) {
                preparedRecurring.add(RecurrenceUtils.prepareRecurringTask(t, zoneId));
            }

            Map<Integer, Integer> taskCounts = new HashMap<>();

            for (Task t : oneTime) {
                LocalDate taskDate = RecurrenceUtils.toLocalDate(t.getDateTime(), zoneId);
                if (YearMonth.from(taskDate).equals(targetMonth)) {
                    int day = taskDate.getDayOfMonth();
                    taskCounts.merge(day, 1, Integer::sum);
                }
            }

            int daysInMonth = targetMonth.lengthOfMonth();
            for (int i = 1; i <= daysInMonth; i++) {
                LocalDate date = targetMonth.atDay(i);
                for (RecurrenceUtils.PreparedRecurringTask prepared : preparedRecurring) {
                    if (prepared.occursOn(date)) {
                        taskCounts.merge(i, 1, Integer::sum);
                    }
                }
            }

            final Map<Integer, Integer> immutableCounts = Collections.unmodifiableMap(taskCounts);
            ContextCompat.getMainExecutor(appContext).execute(() -> {
                if (!isAdded() || getView() == null || !targetMonth.equals(currentDisplayMonth)) {
                    return;
                }
                loadedMonth = targetMonth;
                loadedTaskCounts = immutableCounts;
                submitCurrentCalendarGrid();
            });
        });
    }

    private void loadTasksForSelectedDay() {
        final Integer targetSelectedDay = selectedDay;
        if (targetSelectedDay == null) {
            if (textTasksHeader != null) textTasksHeader.setVisibility(View.GONE);
            if (recyclerDayTasks != null) recyclerDayTasks.setVisibility(View.GONE);
            return;
        }
        Context context = getContext();
        if (context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();

        final YearMonth targetMonth = currentDisplayMonth;
        AppDatabase.databaseExecutor.execute(() -> {
            ZoneId zoneId = ZoneId.systemDefault();
            int safeDay = Math.min(Math.max(1, targetSelectedDay), targetMonth.lengthOfMonth());
            LocalDate targetDay = targetMonth.atDay(safeDay);
            long start = RecurrenceUtils.getStartOfDayMillis(targetDay, zoneId);
            long end = RecurrenceUtils.getEndOfDayMillis(targetDay, zoneId);

            TaskRepository.RangeTasksSnapshot snapshot =
                    new TaskRepository(appContext).getTasksForRangeSync(start, end);
            List<Task> dayTasks = new ArrayList<>(snapshot.oneTimeTasks());

            List<Task> recurring = snapshot.recurringTasks();
            for (Task t : recurring) {
                if (RecurrenceUtils.isTaskOccurringOn(t, targetDay)) {
                    boolean alreadyAdded = false;
                    for (Task existing : dayTasks) {
                        if (existing.getId() == t.getId()) {
                            alreadyAdded = true;
                            break;
                        }
                    }
                    if (!alreadyAdded) {
                        dayTasks.add(t.createOccurrence(targetDay));
                    }
                }
            }

            dayTasks.sort(Comparator.comparingLong(Task::getDateTime));

            ContextCompat.getMainExecutor(appContext).execute(() -> {
                if (!isAdded() || getView() == null) {
                    return;
                }
                if (dayTasks.isEmpty()) {
                    textTasksHeader.setVisibility(View.GONE);
                    recyclerDayTasks.setVisibility(View.GONE);
                } else {
                    textTasksHeader.setVisibility(View.VISIBLE);
                    recyclerDayTasks.setVisibility(View.VISIBLE);
                    dayTasksAdapter.setTasks(dayTasks, targetDay);
                }
            });
        });
    }

    private static final class DayTasksAdapter extends ListAdapter<Task, DayTasksAdapter.ViewHolder> {

        private static final DiffUtil.ItemCallback<Task> DIFF_CALLBACK = new DiffUtil.ItemCallback<>() {
            @Override
            public boolean areItemsTheSame(@NonNull Task oldItem, @NonNull Task newItem) {
                return oldItem.getId() == newItem.getId()
                        && oldItem.getDateTime() == newItem.getDateTime();
            }

            @Override
            public boolean areContentsTheSame(@NonNull Task oldItem, @NonNull Task newItem) {
                return TaskListItem.areTasksVisuallyEqual(oldItem, newItem);
            }
        };

        private LocalDate selectedDate;
        private final DateTimeFormatter timeFormat =
                DateTimeFormatter.ofPattern("EEE, d MMM HH:mm", Locale.getDefault());

        DayTasksAdapter() {
            super(DIFF_CALLBACK);
        }

        public void setTasks(@NonNull List<Task> tasks, @NonNull LocalDate selectedDate) {
            this.selectedDate = selectedDate;
            submitList(new ArrayList<>(tasks));
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_month_task, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Task task = getItem(position);
            holder.textTitle.setText(task.getTitle());
            String infoText = timeFormat.format(
                    Instant.ofEpochMilli(task.getDateTime()).atZone(ZoneId.systemDefault()));
            if (TaskConstants.isRecurring(task.getRecurrenceType())) {
                Context ctx = holder.itemView.getContext();
                String recurrence = switch (task.getRecurrenceType()) {
                    case TaskConstants.RECURRENCE_DAILY -> ctx.getString(R.string.recurrence_daily_lower);
                    case TaskConstants.RECURRENCE_WEEKLY -> ctx.getString(R.string.recurrence_weekly_lower);
                    case TaskConstants.RECURRENCE_MONTHLY -> ctx.getString(R.string.recurrence_monthly_lower);
                    case TaskConstants.RECURRENCE_YEARLY -> ctx.getString(R.string.recurrence_yearly_lower);
                    default -> "";
                };
                infoText = ctx.getString(R.string.recurrence_info_format, infoText, recurrence);
            }
            holder.textTime.setText(infoText);
            boolean isDone = selectedDate != null
                    ? RecurrenceUtils.isOccurrenceCompleted(task, selectedDate)
                    : RecurrenceUtils.isOccurrenceCompleted(task, task.getDateTime());
            if (task.getBackgroundColor() != 0) {
                int bgColor = task.getBackgroundColor();
                holder.cardTask.setCardBackgroundColor(bgColor);
                holder.textTitle.setTextColor(PreferencesManager.getContrastColor(bgColor));
                holder.textTime.setTextColor(app.mtkacz.reminder.util.ColorPalette.getSecondaryContrastColor(bgColor));
            } else {
                holder.cardTask.setCardBackgroundColor(Color.TRANSPARENT);
                holder.textTitle.setTextColor(holder.defaultTitleColors);
                holder.textTime.setTextColor(holder.defaultTimeColors);
            }
            // Apply completion alpha to cardTask rather than itemView so DefaultItemAnimator
            // does not overwrite it back to 1.0f when running change/add animations.
            holder.textTitle.setPaintFlags(
                    TaskItemBinder.resolveTitlePaintFlags(holder.textTitle.getPaintFlags(), isDone));
            holder.cardTask.setAlpha(TaskItemBinder.resolveTaskContentAlpha(isDone));

            holder.itemView.setOnClickListener(v -> {
                android.content.Intent intent = new android.content.Intent(holder.itemView.getContext(), TaskViewActivity.class);
                intent.putExtra("task_id", task.getId());
                intent.putExtra("occurrence_date", task.getDateTime());
                holder.itemView.getContext().startActivity(intent);
            });
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            final TextView textTitle;
            final TextView textTime;
            final MaterialCardView cardTask;
            final android.content.res.ColorStateList defaultTitleColors;
            final android.content.res.ColorStateList defaultTimeColors;

            ViewHolder(@NonNull View itemView) {
                super(itemView);
                textTitle = itemView.findViewById(R.id.text_task_title);
                textTime = itemView.findViewById(R.id.text_task_time);
                cardTask = itemView.findViewById(R.id.card_task);
                defaultTitleColors = textTitle.getTextColors();
                defaultTimeColors = textTime.getTextColors();
            }
        }
    }

    private static final class CalendarAdapter extends ListAdapter<CalendarDayItem, CalendarAdapter.DayCellViewHolder> {

        interface OnDayClickListener {
            void onDayClick(@NonNull LocalDate date);
        }

        private final OnDayClickListener onDayClickListener;
        private final int defaultDayTextColor;
        private final int adjacentMonthDayTextColor;

        CalendarAdapter(
                @NonNull RecyclerView hostView,
                @NonNull OnDayClickListener onDayClickListener
        ) {
            super(CALENDAR_DAY_DIFF_CALLBACK);
            this.onDayClickListener = onDayClickListener;
            this.defaultDayTextColor = MaterialColors.getColor(
                    hostView, com.google.android.material.R.attr.colorOnSurface, Color.BLACK);
            int onSurfaceVariant = MaterialColors.getColor(
                    hostView, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY);
            this.adjacentMonthDayTextColor = ColorUtils.setAlphaComponent(onSurfaceVariant, 110);
        }

        @NonNull
        @Override
        public DayCellViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_calendar_day, parent, false);
            return new DayCellViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull DayCellViewHolder holder, int position) {
            CalendarDayItem item = getItem(position);
            int accentColor = item.accentColor();

            holder.txtDay.setText(String.valueOf(item.date().getDayOfMonth()));
            if (item.taskCount() > 0) {
                holder.txtCount.setVisibility(View.VISIBLE);
                holder.txtCount.setText(String.valueOf(item.taskCount()));
            } else {
                holder.txtCount.setVisibility(View.GONE);
            }

            if (item.isSelected()) {
                holder.viewSelection.setVisibility(View.VISIBLE);
                setSelectionFillColor(holder.viewSelection, accentColor);
                int onAccentColor = PreferencesManager.getContrastColor(accentColor);
                holder.txtDay.setTextColor(onAccentColor);
                holder.txtCount.setTextColor(onAccentColor);
            } else if (item.isToday()) {
                holder.viewSelection.setVisibility(View.VISIBLE);
                setSelectionFillColor(holder.viewSelection, ColorUtils.setAlphaComponent(accentColor, 55));
                holder.txtDay.setTextColor(accentColor);
                holder.txtCount.setTextColor(accentColor);
            } else {
                holder.viewSelection.setVisibility(View.GONE);
                holder.txtCount.setTextColor(accentColor);
                holder.txtDay.setTextColor(item.isCurrentMonth() ? defaultDayTextColor : adjacentMonthDayTextColor);
            }

            holder.itemView.setOnClickListener(v -> onDayClickListener.onDayClick(item.date()));
        }

        private static void setSelectionFillColor(@NonNull View targetView, int color) {
            Drawable background = targetView.getBackground();
            if (background != null && background.mutate() instanceof GradientDrawable shape) {
                shape.setColor(color);
            }
        }

        private static final class DayCellViewHolder extends RecyclerView.ViewHolder {
            final TextView txtDay;
            final TextView txtCount;
            final View viewSelection;

            DayCellViewHolder(@NonNull View itemView) {
                super(itemView);
                txtDay = itemView.findViewById(R.id.text_day_number);
                txtCount = itemView.findViewById(R.id.text_task_count);
                viewSelection = itemView.findViewById(R.id.view_selection);
            }
        }
    }
}