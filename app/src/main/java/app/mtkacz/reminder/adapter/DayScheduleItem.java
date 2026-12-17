package app.mtkacz.reminder.adapter;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import app.mtkacz.reminder.data.Task;

/**
 * Typed item model for the 24-hour vertical timeline in {@link app.mtkacz.reminder.ui.DayFragment},
 * backed by {@link DayScheduleAdapter}.
 *
 * <p>Covers every hour of the selected day ({@code 00:00} through {@code 23:59}):
 * hours without tasks are represented as a compact {@link EmptyHour} slot without generating
 * placeholder task cards, while hours containing tasks emit {@link TaskRow} items (with the hour
 * label shown on the first task of that hour).
 */
public sealed interface DayScheduleItem permits DayScheduleItem.EmptyHour, DayScheduleItem.TaskRow {

    int HOURS_PER_DAY = 24;
    int DEFAULT_START_HOUR = 6;

    DateTimeFormatter HOUR_LABEL_FORMATTER = DateTimeFormatter.ofPattern("HH:00");

    @NonNull
    LocalDate date();

    int hour();

    record EmptyHour(@NonNull LocalDate date, int hour) implements DayScheduleItem {
    }

    record TaskRow(
            @NonNull LocalDate date,
            int hour,
            @NonNull Task task,
            boolean showHourLabel
    ) implements DayScheduleItem {
    }

    @NonNull
    static String formatHourLabel(int hour) {
        if (hour < 0 || hour >= HOURS_PER_DAY) {
            throw new IllegalArgumentException("Hour out of 0..23 range: " + hour);
        }
        return HOUR_LABEL_FORMATTER.format(LocalTime.of(hour, 0));
    }

    /**
     * Builds the vertical timeline items for all 24 hours ({@code 0..23}) of {@code date}.
     */
    @NonNull
    static List<DayScheduleItem> buildHourlyItems(
            @NonNull LocalDate date,
            @NonNull List<Task> sortedDayTasks,
            @NonNull ZoneId zoneId
    ) {
        List<List<Task>> tasksByHour = new ArrayList<>(HOURS_PER_DAY);
        for (int h = 0; h < HOURS_PER_DAY; h++) {
            tasksByHour.add(new ArrayList<>());
        }
        for (Task task : sortedDayTasks) {
            int taskHour = Instant.ofEpochMilli(task.getDateTime())
                    .atZone(zoneId)
                    .getHour();
            tasksByHour.get(taskHour).add(task);
        }

        List<DayScheduleItem> items = new ArrayList<>(Math.max(HOURS_PER_DAY, sortedDayTasks.size() + HOURS_PER_DAY));
        for (int h = 0; h < HOURS_PER_DAY; h++) {
            List<Task> hourTasks = tasksByHour.get(h);
            if (hourTasks.isEmpty()) {
                items.add(new EmptyHour(date, h));
            } else {
                for (int i = 0; i < hourTasks.size(); i++) {
                    items.add(new TaskRow(date, h, hourTasks.get(i), i == 0));
                }
            }
        }
        return Collections.unmodifiableList(items);
    }

    /**
     * Finds the adapter index of the first item belonging to {@code targetHour},
     * clamping {@code targetHour} to {@code [0, 23]}.
     */
    static int findFirstPositionForHour(@NonNull List<DayScheduleItem> items, int targetHour) {
        if (items.isEmpty()) {
            return 0;
        }
        int clampedHour = Math.max(0, Math.min(HOURS_PER_DAY - 1, targetHour));
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).hour() >= clampedHour) {
                return i;
            }
        }
        return 0;
    }

    DiffUtil.ItemCallback<DayScheduleItem> DIFF_CALLBACK = new DiffUtil.ItemCallback<>() {
        @Override
        public boolean areItemsTheSame(@NonNull DayScheduleItem oldItem, @NonNull DayScheduleItem newItem) {
            if (oldItem instanceof EmptyHour oldEmpty && newItem instanceof EmptyHour newEmpty) {
                return oldEmpty.date().equals(newEmpty.date())
                        && oldEmpty.hour() == newEmpty.hour();
            }
            if (oldItem instanceof TaskRow oldRow && newItem instanceof TaskRow newRow) {
                return oldRow.task().getId() == newRow.task().getId()
                        && oldRow.task().getDateTime() == newRow.task().getDateTime();
            }
            return false;
        }

        @Override
        public boolean areContentsTheSame(@NonNull DayScheduleItem oldItem, @NonNull DayScheduleItem newItem) {
            if (oldItem instanceof EmptyHour oldEmpty && newItem instanceof EmptyHour newEmpty) {
                return oldEmpty.equals(newEmpty);
            }
            if (oldItem instanceof TaskRow oldRow && newItem instanceof TaskRow newRow) {
                return oldRow.date().equals(newRow.date())
                        && oldRow.hour() == newRow.hour()
                        && oldRow.showHourLabel() == newRow.showHourLabel()
                        && TaskListItem.areTasksVisuallyEqual(oldRow.task(), newRow.task());
            }
            return false;
        }
    };
}
