package app.mtkacz.reminder.adapter;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.checkbox.MaterialCheckBox;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.ui.TaskViewActivity;
import app.mtkacz.reminder.util.ColorPalette;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Shared binder and ViewHolder for {@code item_task.xml} used by both {@link TaskAdapter} and {@link ScheduleAdapter}.
 */
public final class TaskItemBinder {

    public static final float COMPLETED_CONTENT_ALPHA = 0.5f;
    public static final float ACTIVE_CONTENT_ALPHA = 1.0f;

    private final DateTimeFormatter dateTimeFormat =
            DateTimeFormatter.ofPattern("EEE, d MMM HH:mm", Locale.getDefault());
    private final DateTimeFormatter dayNameFormat =
            DateTimeFormatter.ofPattern("EEE", Locale.getDefault());
    private final DateTimeFormatter dayNumberFormat =
            DateTimeFormatter.ofPattern("d", Locale.getDefault());

    public static final class TaskViewHolder extends RecyclerView.ViewHolder {
        public final TextView title;
        public final TextView time;
        public final TextView dayName;
        public final TextView dayNumber;
        public final View taskCard;
        public final View coloredLayout;
        public final View dayInfoLayout;
        public final MaterialCheckBox checkBox;
        public final ColorStateList defaultTitleColors;
        public final ColorStateList defaultTimeColors;

        private TaskViewHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.text_task_title);
            time = itemView.findViewById(R.id.text_task_time);
            dayName = itemView.findViewById(R.id.text_day_name);
            dayNumber = itemView.findViewById(R.id.text_day_number);
            dayInfoLayout = itemView.findViewById(R.id.layout_day_info);
            checkBox = itemView.findViewById(R.id.check_edit_mode);
            taskCard = itemView.findViewById(R.id.card_task);
            coloredLayout = itemView.findViewById(R.id.colored_layout);
            defaultTitleColors = title.getTextColors();
            defaultTimeColors = time.getTextColors();
        }
    }

    @NonNull
    public static TaskViewHolder createViewHolder(@NonNull ViewGroup parent) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_task, parent, false);
        return new TaskViewHolder(view);
    }

    @StringRes
    public static int recurrenceLabelRes(@Nullable String recurrenceType) {
        if (recurrenceType == null) {
            return 0;
        }
        return switch (recurrenceType) {
            case TaskConstants.RECURRENCE_DAILY -> R.string.recurrence_daily_lower;
            case TaskConstants.RECURRENCE_WEEKLY -> R.string.recurrence_weekly_lower;
            case TaskConstants.RECURRENCE_MONTHLY -> R.string.recurrence_monthly_lower;
            case TaskConstants.RECURRENCE_YEARLY -> R.string.recurrence_yearly_lower;
            default -> 0;
        };
    }

    public static float resolveTaskContentAlpha(boolean completed) {
        return completed ? COMPLETED_CONTENT_ALPHA : ACTIVE_CONTENT_ALPHA;
    }

    public static int resolveTitlePaintFlags(int currentFlags, boolean completed) {
        return completed
                ? (currentFlags | Paint.STRIKE_THRU_TEXT_FLAG)
                : (currentFlags & ~Paint.STRIKE_THRU_TEXT_FLAG);
    }

    public static boolean shouldShowDayInfo(long currentTimestamp, @Nullable Long previousTimestamp) {
        if (previousTimestamp == null) {
            return true;
        }
        ZoneId zoneId = ZoneId.systemDefault();
        LocalDate currentDate = Instant.ofEpochMilli(currentTimestamp).atZone(zoneId).toLocalDate();
        LocalDate previousDate = Instant.ofEpochMilli(previousTimestamp).atZone(zoneId).toLocalDate();
        return !currentDate.equals(previousDate);
    }

    public static boolean shouldShowDayInfo(@NonNull List<?> items, int position) {
        if (position <= 0 || position >= items.size()) {
            return true;
        }
        Long currentTimestamp = extractTimestamp(items.get(position));
        if (currentTimestamp == null) {
            return true;
        }
        Long previousTimestamp = extractTimestamp(items.get(position - 1));
        return shouldShowDayInfo(currentTimestamp, previousTimestamp);
    }

    @Nullable
    private static Long extractTimestamp(@Nullable Object item) {
        if (item instanceof Task task) {
            return task.getDateTime();
        }
        if (item instanceof TaskListItem listItem) {
            return listItem.timestamp();
        }
        if (item instanceof ScheduleListItem.TaskRow taskRow) {
            return taskRow.task().getDateTime();
        }
        return null;
    }

    public void bindTask(
            @NonNull TaskViewHolder holder,
            @NonNull Task task,
            boolean showDayInfo,
            boolean editMode,
            @NonNull ColorStateList checkBoxTint,
            @NonNull Set<TaskSelectionKey> selectedTaskKeys
    ) {
        ZonedDateTime zonedDateTime = Instant.ofEpochMilli(task.getDateTime()).atZone(ZoneId.systemDefault());

        holder.title.setText(task.getTitle());
        holder.title.setAlpha(1.0f);
        holder.time.setVisibility(View.VISIBLE);

        if (showDayInfo) {
            holder.dayInfoLayout.setVisibility(View.VISIBLE);
            holder.dayName.setText(dayNameFormat.format(zonedDateTime));
            holder.dayNumber.setText(dayNumberFormat.format(zonedDateTime));
        } else {
            holder.dayInfoLayout.setVisibility(View.INVISIBLE);
        }

        final String formattedTime = dateTimeFormat.format(zonedDateTime);
        final int recurrenceRes = TaskConstants.isRecurring(task.getRecurrenceType())
                ? recurrenceLabelRes(task.getRecurrenceType())
                : 0;
        final String infoText;
        if (recurrenceRes != 0) {
            Context ctx = holder.itemView.getContext();
            infoText = ctx.getString(R.string.recurrence_info_format, formattedTime, ctx.getString(recurrenceRes));
        } else {
            infoText = formattedTime;
        }
        holder.time.setText(infoText);

        if (task.getBackgroundColor() != 0) {
            int bgColor = task.getBackgroundColor();
            holder.coloredLayout.setBackgroundColor(bgColor);
            holder.title.setTextColor(PreferencesManager.getContrastColor(bgColor));
            holder.time.setTextColor(ColorPalette.getSecondaryContrastColor(bgColor));
        } else {
            holder.coloredLayout.setBackground(null);
            holder.title.setTextColor(holder.defaultTitleColors);
            holder.time.setTextColor(holder.defaultTimeColors);
        }

        TaskSelectionKey selectionKey = TaskSelectionKey.of(task);
        holder.checkBox.setVisibility(editMode ? View.VISIBLE : View.GONE);
        holder.checkBox.setButtonTintList(checkBoxTint);
        holder.checkBox.setOnCheckedChangeListener(null);
        holder.checkBox.setChecked(selectedTaskKeys.contains(selectionKey));
        holder.checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                selectedTaskKeys.add(selectionKey);
            } else {
                selectedTaskKeys.remove(selectionKey);
            }
        });

        // Apply completion alpha to a child view rather than itemView so DefaultItemAnimator
        // does not overwrite it back to 1.0f when running change/add animations.
        holder.title.setPaintFlags(resolveTitlePaintFlags(holder.title.getPaintFlags(), task.isCompleted()));
        holder.taskCard.setAlpha(resolveTaskContentAlpha(task.isCompleted()));

        holder.itemView.setOnClickListener(v -> {
            if (editMode) {
                holder.checkBox.setChecked(!holder.checkBox.isChecked());
            } else {
                Intent intent = new Intent(holder.itemView.getContext(), TaskViewActivity.class);
                intent.putExtra("task_id", task.getId());
                intent.putExtra("occurrence_date", task.getDateTime());
                holder.itemView.getContext().startActivity(intent);
            }
        });
    }

    public void bindEmptyDay(@NonNull TaskViewHolder holder, long timestamp) {
        ZonedDateTime zonedDateTime = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault());

        holder.dayInfoLayout.setVisibility(View.VISIBLE);
        holder.dayName.setText(dayNameFormat.format(zonedDateTime));
        holder.dayNumber.setText(dayNumberFormat.format(zonedDateTime));

        holder.title.setText(R.string.no_tasks);
        holder.title.setPaintFlags(resolveTitlePaintFlags(holder.title.getPaintFlags(), false));
        holder.title.setTextColor(holder.defaultTitleColors);
        holder.title.setAlpha(0.4f);
        holder.checkBox.setVisibility(View.GONE);
        holder.checkBox.setOnCheckedChangeListener(null);
        holder.time.setVisibility(View.GONE);
        holder.time.setTextColor(holder.defaultTimeColors);
        holder.coloredLayout.setBackground(null);
        holder.taskCard.setAlpha(ACTIVE_CONTENT_ALPHA);
        holder.itemView.setOnClickListener(null);
    }
}
