package app.mtkacz.reminder.adapter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import app.mtkacz.reminder.data.Task;

/**
 * Stable selection identifier for a task occurrence in bulk edit mode,
 * decoupled from in-memory object identity.
 */
public record TaskSelectionKey(int taskId, long occurrenceDate) {

    @NonNull
    public static TaskSelectionKey of(@NonNull Task task) {
        return new TaskSelectionKey(task.getId(), task.getDateTime());
    }

    /**
     * Immutable pair representing a task occurrence whose completion status needs updating.
     */
    public record BulkToggleTarget(@NonNull Task task, boolean shouldBeCompleted) {
    }

    @NonNull
    public static List<BulkToggleTarget> buildBulkToggleTargets(
            @NonNull List<?> items,
            @NonNull Set<TaskSelectionKey> selectedKeys
    ) {
        Set<TaskSelectionKey> keysCopy = Set.copyOf(selectedKeys);
        List<BulkToggleTarget> targets = new ArrayList<>();
        for (Object item : items) {
            Task task = extractTask(item);
            if (task != null) {
                TaskSelectionKey key = of(task);
                boolean shouldBeCompleted = keysCopy.contains(key);
                if (task.isCompleted() != shouldBeCompleted) {
                    targets.add(new BulkToggleTarget(task, shouldBeCompleted));
                }
            }
        }
        return Collections.unmodifiableList(targets);
    }

    @Nullable
    private static Task extractTask(@Nullable Object item) {
        if (item instanceof Task task) {
            return task;
        }
        if (item instanceof TaskListItem.TaskRow taskRow) {
            return taskRow.task();
        }
        if (item instanceof ScheduleListItem.TaskRow taskRow) {
            return taskRow.task();
        }
        if (item instanceof DayScheduleItem.TaskRow taskRow) {
            return taskRow.task();
        }
        return null;
    }
}
