package app.mtkacz.reminder.adapter;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.Task;

/**
 * Multi-view-type {@link ListAdapter} backed by {@link ScheduleListItem#DIFF_CALLBACK} rendering
 * chronological month headers, week headers, past-tasks banners, and task cards in
 * {@link app.mtkacz.reminder.ui.ScheduleFragment}.
 *
 * <p>Shares task card binding with {@link TaskAdapter} via {@link TaskItemBinder} and supports
 * bulk completion selection using {@link TaskSelectionKey}.
 */
public class ScheduleAdapter extends ListAdapter<ScheduleListItem, RecyclerView.ViewHolder> {

    private static final int TYPE_MONTH_HEADER = 0;
    private static final int TYPE_TASK = 1;
    private static final int TYPE_PAST_INFO = 2;
    private static final int TYPE_WEEK_HEADER = 3;

    private boolean editMode = false;
    private int appTextColor = Color.GRAY;
    private ColorStateList appTextColorTint = ColorStateList.valueOf(Color.GRAY);
    private final Set<TaskSelectionKey> selectedTaskKeys = new HashSet<>();
    private final TaskItemBinder binder = new TaskItemBinder();

    public ScheduleAdapter() {
        super(ScheduleListItem.DIFF_CALLBACK);
    }

    public void setAppTextColor(int appTextColor) {
        if (this.appTextColor == appTextColor) {
            return;
        }
        this.appTextColor = appTextColor;
        this.appTextColorTint = ColorStateList.valueOf(appTextColor);
        if (getItemCount() > 0) {
            notifyItemRangeChanged(0, getItemCount());
        }
    }

    @Override
    public int getItemViewType(int position) {
        ScheduleListItem item = getItem(position);
        if (item instanceof ScheduleListItem.MonthHeader) return TYPE_MONTH_HEADER;
        if (item instanceof ScheduleListItem.PastInfo) return TYPE_PAST_INFO;
        if (item instanceof ScheduleListItem.WeekHeader) return TYPE_WEEK_HEADER;
        return TYPE_TASK;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_MONTH_HEADER) {
            return new MonthViewHolder(inflater.inflate(R.layout.item_month_header, parent, false));
        } else if (viewType == TYPE_PAST_INFO) {
            return new SimpleViewHolder(inflater.inflate(R.layout.item_past_info, parent, false));
        } else if (viewType == TYPE_WEEK_HEADER) {
            return new WeekViewHolder(inflater.inflate(R.layout.item_week_header, parent, false));
        } else {
            return TaskItemBinder.createViewHolder(parent);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ScheduleListItem item = getItem(position);
        if (holder instanceof MonthViewHolder monthHolder && item instanceof ScheduleListItem.MonthHeader header) {
            monthHolder.monthText.setText(header.title());
            monthHolder.monthText.setTextColor(appTextColor);
        } else if (holder instanceof WeekViewHolder weekHolder && item instanceof ScheduleListItem.WeekHeader week) {
            weekHolder.weekText.setText(
                    weekHolder.itemView.getContext().getString(
                            R.string.week_header_format,
                            week.weekNumber(),
                            week.dateRange()
                    )
            );
            weekHolder.weekText.setTextColor(appTextColor);
        } else if (holder instanceof TaskItemBinder.TaskViewHolder taskHolder
                && item instanceof ScheduleListItem.TaskRow row) {
            binder.bindTask(taskHolder, row.task(), row.showDayInfo(), editMode, appTextColorTint, selectedTaskKeys);
        }
    }

    public void setEditMode(boolean editMode) {
        this.editMode = editMode;
        this.selectedTaskKeys.clear();
        if (editMode) {
            for (ScheduleListItem item : getCurrentList()) {
                if (item instanceof ScheduleListItem.TaskRow row) {
                    Task task = row.task();
                    if (task.isCompleted()) {
                        selectedTaskKeys.add(TaskSelectionKey.of(task));
                    }
                }
            }
        }
        if (getItemCount() > 0) {
            notifyItemRangeChanged(0, getItemCount());
        }
    }

    public void markCompletedItemsSelected(@NonNull List<ScheduleListItem> addedItems) {
        if (!editMode) {
            return;
        }
        for (ScheduleListItem item : addedItems) {
            if (item instanceof ScheduleListItem.TaskRow row) {
                Task task = row.task();
                if (task.isCompleted()) {
                    selectedTaskKeys.add(TaskSelectionKey.of(task));
                }
            }
        }
    }

    @NonNull
    public Set<TaskSelectionKey> getSelectedTaskKeysSnapshot() {
        return Set.copyOf(selectedTaskKeys);
    }

    @NonNull
    public List<ScheduleListItem> getItemsSnapshot() {
        return List.copyOf(getCurrentList());
    }

    public void submitItems(@NonNull List<ScheduleListItem> items, @Nullable Runnable onCommitted) {
        submitList(new ArrayList<>(items), onCommitted);
    }

    static class SimpleViewHolder extends RecyclerView.ViewHolder {
        SimpleViewHolder(@NonNull View v) {
            super(v);
        }
    }

    static class MonthViewHolder extends RecyclerView.ViewHolder {
        final TextView monthText;

        MonthViewHolder(@NonNull View itemView) {
            super(itemView);
            monthText = itemView.findViewById(R.id.text_month_header);
        }
    }

    static class WeekViewHolder extends RecyclerView.ViewHolder {
        final TextView weekText;

        WeekViewHolder(@NonNull View itemView) {
            super(itemView);
            weekText = itemView.findViewById(R.id.text_week_number);
        }
    }
}
