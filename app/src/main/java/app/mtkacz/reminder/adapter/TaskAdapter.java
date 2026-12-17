package app.mtkacz.reminder.adapter;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ListAdapter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.mtkacz.reminder.data.Task;

/**
 * {@link ListAdapter} backed by {@link TaskListItem#DIFF_CALLBACK} rendering task cards and empty-day
 * placeholders in {@link app.mtkacz.reminder.ui.DayFragment} and {@link app.mtkacz.reminder.ui.WeekFragment}.
 *
 * <p>Supports multi-row bulk completion editing mode tracked via {@link TaskSelectionKey} and delegates
 * item view binding to {@link TaskItemBinder}.
 */
public class TaskAdapter extends ListAdapter<TaskListItem, TaskItemBinder.TaskViewHolder> {

    private boolean editMode = false;
    private int appTextColor = Color.GRAY;
    private ColorStateList appTextColorTint = ColorStateList.valueOf(Color.GRAY);
    private final Set<TaskSelectionKey> selectedTaskKeys = new HashSet<>();
    private final TaskItemBinder binder = new TaskItemBinder();

    public TaskAdapter() {
        super(TaskListItem.DIFF_CALLBACK);
    }

    public void setAppTextColor(int appTextColor) {
        if (this.appTextColor == appTextColor) {
            return;
        }
        this.appTextColor = appTextColor;
        this.appTextColorTint = ColorStateList.valueOf(appTextColor);
        if (editMode && getItemCount() > 0) {
            notifyItemRangeChanged(0, getItemCount());
        }
    }

    @NonNull
    @Override
    public TaskItemBinder.TaskViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return TaskItemBinder.createViewHolder(parent);
    }

    @Override
    public void onBindViewHolder(@NonNull TaskItemBinder.TaskViewHolder holder, int position) {
        TaskListItem item = getItem(position);
        if (item instanceof TaskListItem.TaskRow row) {
            binder.bindTask(holder, row.task(), row.showDayInfo(), editMode, appTextColorTint, selectedTaskKeys);
        } else if (item instanceof TaskListItem.EmptyDay empty) {
            binder.bindEmptyDay(holder, empty.timestamp());
        }
    }

    public void setEditMode(boolean editMode) {
        this.editMode = editMode;
        this.selectedTaskKeys.clear();
        if (editMode) {
            for (TaskListItem item : getCurrentList()) {
                if (item instanceof TaskListItem.TaskRow row) {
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

    @NonNull
    public Set<TaskSelectionKey> getSelectedTaskKeysSnapshot() {
        return Set.copyOf(selectedTaskKeys);
    }

    @NonNull
    public List<TaskListItem> getItemsSnapshot() {
        return List.copyOf(getCurrentList());
    }

    public void submitItems(@NonNull List<TaskListItem> items) {
        submitList(new ArrayList<>(items));
    }
}
