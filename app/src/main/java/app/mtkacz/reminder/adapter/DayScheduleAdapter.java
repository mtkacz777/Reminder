package app.mtkacz.reminder.adapter;

import android.content.Context;
import android.content.Intent;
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

import com.google.android.material.checkbox.MaterialCheckBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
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
 * Multi-view-type {@link ListAdapter} backed by {@link DayScheduleItem#DIFF_CALLBACK} rendering
 * the 24-hour vertical timeline ({@code 00:00}–{@code 23:59}) in {@link app.mtkacz.reminder.ui.DayFragment}.
 *
 * <p>Hours without tasks render as compact {@link EmptyHourViewHolder} rows (no placeholder task card),
 * while hours with tasks render {@link DayTaskViewHolder} rows supporting bulk completion selection
 * via {@link TaskSelectionKey}.
 */
public class DayScheduleAdapter extends ListAdapter<DayScheduleItem, RecyclerView.ViewHolder> {

    private static final int TYPE_EMPTY_HOUR = 0;
    private static final int TYPE_TASK_ROW = 1;

    private final DateTimeFormatter taskTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault());

    private boolean editMode = false;
    private int appTextColor = Color.GRAY;
    private ColorStateList appTextColorTint = ColorStateList.valueOf(Color.GRAY);
    private final Set<TaskSelectionKey> selectedTaskKeys = new HashSet<>();

    public DayScheduleAdapter() {
        super(DayScheduleItem.DIFF_CALLBACK);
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

    @Override
    public int getItemViewType(int position) {
        return getItem(position) instanceof DayScheduleItem.EmptyHour
                ? TYPE_EMPTY_HOUR
                : TYPE_TASK_ROW;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_EMPTY_HOUR) {
            return new EmptyHourViewHolder(
                    inflater.inflate(R.layout.item_day_empty_hour, parent, false)
            );
        }
        return new DayTaskViewHolder(
                inflater.inflate(R.layout.item_day_task, parent, false)
        );
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        DayScheduleItem item = getItem(position);
        if (holder instanceof EmptyHourViewHolder emptyHolder
                && item instanceof DayScheduleItem.EmptyHour emptyHour) {
            emptyHolder.hourLabel.setText(DayScheduleItem.formatHourLabel(emptyHour.hour()));
        } else if (holder instanceof DayTaskViewHolder taskHolder
                && item instanceof DayScheduleItem.TaskRow taskRow) {
            bindTaskRow(taskHolder, taskRow);
        }
    }

    private void bindTaskRow(
            @NonNull DayTaskViewHolder holder,
            @NonNull DayScheduleItem.TaskRow row
    ) {
        Task task = row.task();
        if (row.showHourLabel()) {
            holder.hourLabel.setVisibility(View.VISIBLE);
            holder.hourLabel.setText(DayScheduleItem.formatHourLabel(row.hour()));
            holder.hourStartDivider.setVisibility(View.VISIBLE);
        } else {
            holder.hourLabel.setVisibility(View.INVISIBLE);
            holder.hourStartDivider.setVisibility(View.GONE);
        }

        ZonedDateTime zonedDateTime = Instant.ofEpochMilli(task.getDateTime())
                .atZone(ZoneId.systemDefault());
        String formattedTime = taskTimeFormatter.format(zonedDateTime);
        int recurrenceRes = TaskConstants.isRecurring(task.getRecurrenceType())
                ? TaskItemBinder.recurrenceLabelRes(task.getRecurrenceType())
                : 0;
        String infoText;
        if (recurrenceRes != 0) {
            Context ctx = holder.itemView.getContext();
            infoText = ctx.getString(
                    R.string.recurrence_info_format,
                    formattedTime,
                    ctx.getString(recurrenceRes)
            );
        } else {
            infoText = formattedTime;
        }

        holder.title.setText(task.getTitle());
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
        holder.checkBox.setButtonTintList(appTextColorTint);
        holder.checkBox.setOnCheckedChangeListener(null);
        holder.checkBox.setChecked(selectedTaskKeys.contains(selectionKey));
        holder.checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                selectedTaskKeys.add(selectionKey);
            } else {
                selectedTaskKeys.remove(selectionKey);
            }
        });

        holder.title.setPaintFlags(
                TaskItemBinder.resolveTitlePaintFlags(holder.title.getPaintFlags(), task.isCompleted())
        );
        holder.taskCard.setAlpha(TaskItemBinder.resolveTaskContentAlpha(task.isCompleted()));

        holder.taskCard.setOnClickListener(v -> {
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

    public void setEditMode(boolean editMode) {
        this.editMode = editMode;
        this.selectedTaskKeys.clear();
        if (editMode) {
            for (DayScheduleItem item : getCurrentList()) {
                if (item instanceof DayScheduleItem.TaskRow row) {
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
    public List<DayScheduleItem> getItemsSnapshot() {
        return List.copyOf(getCurrentList());
    }

    public void submitItems(@NonNull List<DayScheduleItem> items, @Nullable Runnable onCommitted) {
        submitList(new ArrayList<>(items), onCommitted);
    }

    static final class EmptyHourViewHolder extends RecyclerView.ViewHolder {
        final TextView hourLabel;

        EmptyHourViewHolder(@NonNull View itemView) {
            super(itemView);
            hourLabel = itemView.findViewById(R.id.text_hour_label);
        }
    }

    static final class DayTaskViewHolder extends RecyclerView.ViewHolder {
        final TextView hourLabel;
        final View hourStartDivider;
        final View taskCard;
        final View coloredLayout;
        final TextView title;
        final TextView time;
        final MaterialCheckBox checkBox;
        final ColorStateList defaultTitleColors;
        final ColorStateList defaultTimeColors;

        DayTaskViewHolder(@NonNull View itemView) {
            super(itemView);
            hourLabel = itemView.findViewById(R.id.text_hour_label);
            hourStartDivider = itemView.findViewById(R.id.divider_hour_start);
            taskCard = itemView.findViewById(R.id.card_task);
            coloredLayout = itemView.findViewById(R.id.colored_layout);
            title = itemView.findViewById(R.id.text_task_title);
            time = itemView.findViewById(R.id.text_task_time);
            checkBox = itemView.findViewById(R.id.check_edit_mode);
            defaultTitleColors = title.getTextColors();
            defaultTimeColors = time.getTextColors();
        }
    }
}
