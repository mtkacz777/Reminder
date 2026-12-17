package app.mtkacz.reminder.adapter;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;

import java.time.YearMonth;

import app.mtkacz.reminder.data.Task;

/**
 * Typed item model for the chronological schedule list backed by {@link ScheduleAdapter}.
 */
public sealed interface ScheduleListItem
        permits ScheduleListItem.MonthHeader,
                ScheduleListItem.WeekHeader,
                ScheduleListItem.PastInfo,
                ScheduleListItem.TaskRow {

    record MonthHeader(@NonNull YearMonth yearMonth, @NonNull String title) implements ScheduleListItem {
    }

    record WeekHeader(
            @NonNull YearMonth month,
            int weekNumber,
            @NonNull String dateRange
    ) implements ScheduleListItem {
    }

    record PastInfo() implements ScheduleListItem {
    }

    record TaskRow(@NonNull Task task, boolean showDayInfo) implements ScheduleListItem {
    }

    DiffUtil.ItemCallback<ScheduleListItem> DIFF_CALLBACK = new DiffUtil.ItemCallback<>() {
        @Override
        public boolean areItemsTheSame(
                @NonNull ScheduleListItem oldItem,
                @NonNull ScheduleListItem newItem
        ) {
            if (oldItem instanceof MonthHeader oldMonth && newItem instanceof MonthHeader newMonth) {
                return oldMonth.yearMonth().equals(newMonth.yearMonth());
            }
            if (oldItem instanceof WeekHeader oldWeek && newItem instanceof WeekHeader newWeek) {
                return oldWeek.month().equals(newWeek.month())
                        && oldWeek.weekNumber() == newWeek.weekNumber();
            }
            if (oldItem instanceof PastInfo && newItem instanceof PastInfo) {
                return true;
            }
            if (oldItem instanceof TaskRow oldRow && newItem instanceof TaskRow newRow) {
                return oldRow.task().getId() == newRow.task().getId()
                        && oldRow.task().getDateTime() == newRow.task().getDateTime();
            }
            return false;
        }

        @Override
        public boolean areContentsTheSame(
                @NonNull ScheduleListItem oldItem,
                @NonNull ScheduleListItem newItem
        ) {
            if (oldItem instanceof MonthHeader oldMonth && newItem instanceof MonthHeader newMonth) {
                return oldMonth.equals(newMonth);
            }
            if (oldItem instanceof WeekHeader oldWeek && newItem instanceof WeekHeader newWeek) {
                return oldWeek.equals(newWeek);
            }
            if (oldItem instanceof PastInfo && newItem instanceof PastInfo) {
                return true;
            }
            if (oldItem instanceof TaskRow oldRow && newItem instanceof TaskRow newRow) {
                return oldRow.showDayInfo() == newRow.showDayInfo()
                        && TaskListItem.areTasksVisuallyEqual(oldRow.task(), newRow.task());
            }
            return false;
        }
    };
}
