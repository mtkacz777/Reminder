package app.mtkacz.reminder.adapter;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import app.mtkacz.reminder.data.Task;

/**
 * Typed item model for day and week task lists backed by {@link TaskAdapter}.
 */
public sealed interface TaskListItem permits TaskListItem.TaskRow, TaskListItem.EmptyDay {

    long timestamp();

    record TaskRow(@NonNull Task task, boolean showDayInfo) implements TaskListItem {
        @Override
        public long timestamp() {
            return task.getDateTime();
        }
    }

    record EmptyDay(long timestamp) implements TaskListItem {
    }

    @NonNull
    static List<TaskListItem> buildDayRows(
            @NonNull List<Task> sortedDayTasks,
            long emptyDayTimestamp
    ) {
        if (sortedDayTasks.isEmpty()) {
            return List.of(new EmptyDay(emptyDayTimestamp));
        }
        List<TaskListItem> rows = new ArrayList<>(sortedDayTasks.size());
        for (int i = 0; i < sortedDayTasks.size(); i++) {
            rows.add(new TaskRow(sortedDayTasks.get(i), i == 0));
        }
        return Collections.unmodifiableList(rows);
    }

    static boolean areTasksVisuallyEqual(@NonNull Task a, @NonNull Task b) {
        return a.getId() == b.getId()
                && a.getDateTime() == b.getDateTime()
                && a.isCompleted() == b.isCompleted()
                && a.getBackgroundColor() == b.getBackgroundColor()
                && Objects.equals(a.getTitle(), b.getTitle())
                && Objects.equals(a.getDescription(), b.getDescription())
                && Objects.equals(a.getRecurrenceType(), b.getRecurrenceType())
                && a.getRecurrenceInterval() == b.getRecurrenceInterval()
                && Objects.equals(a.getRecurrenceDays(), b.getRecurrenceDays());
    }

    DiffUtil.ItemCallback<TaskListItem> DIFF_CALLBACK = new DiffUtil.ItemCallback<>() {
        @Override
        public boolean areItemsTheSame(@NonNull TaskListItem oldItem, @NonNull TaskListItem newItem) {
            if (oldItem instanceof TaskRow oldRow && newItem instanceof TaskRow newRow) {
                return oldRow.task().getId() == newRow.task().getId()
                        && oldRow.task().getDateTime() == newRow.task().getDateTime();
            }
            if (oldItem instanceof EmptyDay oldEmpty && newItem instanceof EmptyDay newEmpty) {
                return oldEmpty.timestamp() == newEmpty.timestamp();
            }
            return false;
        }

        @Override
        public boolean areContentsTheSame(@NonNull TaskListItem oldItem, @NonNull TaskListItem newItem) {
            if (oldItem instanceof TaskRow oldRow && newItem instanceof TaskRow newRow) {
                return oldRow.showDayInfo() == newRow.showDayInfo()
                        && areTasksVisuallyEqual(oldRow.task(), newRow.task());
            }
            if (oldItem instanceof EmptyDay oldEmpty && newItem instanceof EmptyDay newEmpty) {
                return oldEmpty.timestamp() == newEmpty.timestamp();
            }
            return false;
        }
    };
}
