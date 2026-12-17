package app.mtkacz.reminder.ui;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Read-only detail screen presenting a single task or projected recurring occurrence, allowing
 * the user to toggle completion status, launch {@link AddTaskActivity} for editing, or delete
 * either the occurrence or the entire recurring series via {@link DeleteTaskDialogFragment}.
 *
 * <p>Backed by {@link TaskViewViewModel} for asynchronous loading and mutations.
 */
public class TaskViewActivity extends AppCompatActivity {

    private static final String REQUEST_DELETE_TASK = "request_delete_task";
    private static final String TAG_DELETE_TASK = "delete_task_dialog";

    private TaskViewViewModel viewModel;
    private View statusBarScrim;
    private MaterialToolbar toolbar;
    private ImageButton btnEdit, btnMore;
    private MaterialButton btnComplete;
    private final DateTimeFormatter dateFormat =
            DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault());
    private final DateTimeFormatter endDateFormat =
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault());
    private final DateTimeFormatter timeFormat =
            DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdgeHelper.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_task_view);

        int initialTaskId = getIntent().getIntExtra("task_id", -1);
        long initialOccurrenceDate = getIntent().getLongExtra("occurrence_date", 0L);

        if (initialTaskId == -1) {
            navigateBackOrFinish();
            return;
        }

        viewModel = new ViewModelProvider(this, TaskViewViewModel.factory(this))
                .get(TaskViewViewModel.class);
        viewModel.setTarget(initialTaskId, initialOccurrenceDate);

        statusBarScrim = findViewById(R.id.status_bar_scrim);
        EdgeToEdgeHelper.applyStatusBarScrimHeight(statusBarScrim);

        toolbar = findViewById(R.id.toolbar);
        EdgeToEdgeHelper.applySystemBarPadding(toolbar, true, false, true, false);
        toolbar.setTitle("");
        toolbar.setNavigationOnClickListener(v -> navigateBackOrFinish());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                navigateBackOrFinish();
            }
        });

        getSupportFragmentManager().setFragmentResultListener(REQUEST_DELETE_TASK, this, (requestKey, result) -> {
            int targetTaskId = result.getInt(DeleteTaskDialogFragment.RESULT_TASK_ID, viewModel.getTaskId());
            long targetOccurrenceDate = result.getLong(
                    DeleteTaskDialogFragment.RESULT_OCCURRENCE_DATE,
                    viewModel.getOccurrenceDate()
            );
            boolean deleteAll = result.getBoolean(DeleteTaskDialogFragment.RESULT_DELETE_ALL, true);
            viewModel.deleteTask(targetTaskId, targetOccurrenceDate, deleteAll);
        });

        btnEdit = findViewById(R.id.btn_edit);
        btnMore = findViewById(R.id.btn_more);
        btnComplete = findViewById(R.id.btn_complete_task);
        EdgeToEdgeHelper.applyBottomMargin(btnComplete);

        btnComplete.setOnClickListener(v -> viewModel.toggleCompletion());

        btnEdit.setOnClickListener(v -> {
            Intent intent = new Intent(this, AddTaskActivity.class);
            intent.putExtra("task_id", viewModel.getTaskId());
            startActivity(intent);
        });

        btnMore.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(this, v);
            popup.getMenu().add(0, 1, 0, R.string.delete);
            popup.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) {
                    showDeleteConfirmation();
                    return true;
                }
                return false;
            });
            popup.show();
        });

        observeViewModel();
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        int targetTaskId = intent.getIntExtra("task_id", -1);
        long targetOccurrenceDate = intent.getLongExtra("occurrence_date", 0L);
        viewModel.setTarget(targetTaskId, targetOccurrenceDate);
        if (targetTaskId != -1) {
            viewModel.loadTask();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (viewModel != null) {
            viewModel.loadTask();
        }
    }

    private void observeViewModel() {
        viewModel.getTask().observe(this, task -> {
            if (task != null) {
                updateUI(task);
            }
        });
        viewModel.getNavigateBackEvent().observe(this, event -> {
            if (event != null && event.getContentIfNotHandled() != null && !isFinishing() && !isDestroyed()) {
                navigateBackOrFinish();
            }
        });
    }

    private void navigateBackOrFinish() {
        if (isTaskRoot()) {
            Intent mainIntent = new Intent(this, MainActivity.class);
            mainIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(mainIntent);
        }
        finish();
    }

    private void updateUI(@NonNull Task task) {
        TextView title = findViewById(R.id.text_title);
        TextView dateView = findViewById(R.id.text_date);
        TextView time = findViewById(R.id.text_time);
        TextView recurrenceView = findViewById(R.id.text_recurrence);
        TextView recurrenceEndView = findViewById(R.id.text_recurrence_end);
        TextView reminder = findViewById(R.id.text_reminder);
        TextView description = findViewById(R.id.text_description);

        title.setText(task.getTitle());

        ZoneId zoneId = ZoneId.systemDefault();
        ZonedDateTime taskZdt = Instant.ofEpochMilli(task.getDateTime()).atZone(zoneId);
        String formattedDate = dateFormat.format(taskZdt);
        if (!formattedDate.isEmpty()) {
            formattedDate = formattedDate.substring(0, 1).toUpperCase(Locale.getDefault()) + formattedDate.substring(1);
        }
        dateView.setText(formattedDate);
        time.setText(timeFormat.format(taskZdt));

        recurrenceView.setText(RecurrenceUtils.getRecurrenceSummary(this, task));

        View dividerRecurrenceEnd = findViewById(R.id.divider_recurrence_end);
        View layoutRecurrenceEndRow = findViewById(R.id.layout_recurrence_end_row);
        if (TaskConstants.isRecurring(task.getRecurrenceType())) {
            dividerRecurrenceEnd.setVisibility(View.VISIBLE);
            layoutRecurrenceEndRow.setVisibility(View.VISIBLE);
            String endType = TaskConstants.normalizeEndType(task.getEndType());
            if (TaskConstants.END_UNTIL_DATE.equals(endType) && task.getEndDate() > 0) {
                LocalDate endLocalDate = RecurrenceUtils.toLocalDate(task.getEndDate(), zoneId);
                recurrenceEndView.setText(getString(R.string.end_until_date_format,
                        endDateFormat.format(endLocalDate)));
            } else if (TaskConstants.END_AFTER_OCCURRENCES.equals(endType)) {
                int occ = task.getEndOccurrences();
                recurrenceEndView.setText(getResources().getQuantityString(
                        R.plurals.end_after_occurrences_summary, occ, occ));
            } else {
                recurrenceEndView.setText(R.string.end_forever);
            }
        } else {
            dividerRecurrenceEnd.setVisibility(View.GONE);
            layoutRecurrenceEndRow.setVisibility(View.GONE);
        }

        int themeColor = new PreferencesManager(this).getAppTextColor(Color.GRAY);
        int onThemeColor = PreferencesManager.getContrastColor(themeColor);
        ColorStateList themeTint = ColorStateList.valueOf(themeColor);

        for (int id : new int[]{R.id.icon_task_date, R.id.icon_task_time, R.id.icon_task_recurrence,
                R.id.icon_task_recurrence_end, R.id.icon_task_reminder}) {
            android.widget.ImageView icon = findViewById(id);
            if (icon != null) icon.setImageTintList(themeTint);
        }

        String reminderText = RecurrenceUtils.getReminderText(this, task);
        if (reminderText != null) {
            String notifyPrefix = getString(R.string.notify_prefix);
            if (reminderText.startsWith(notifyPrefix)) {
                reminderText = reminderText.substring(notifyPrefix.length());
                if (!reminderText.isEmpty()) {
                    reminderText = reminderText.substring(0, 1).toUpperCase(Locale.getDefault()) + reminderText.substring(1);
                }
            }
            reminder.setText(reminderText);
            reminder.setTextColor(themeColor);
        } else {
            reminder.setText(R.string.reminder_none);
            reminder.setTextColor(MaterialColors.getColor(reminder, com.google.android.material.R.attr.colorOnSurface, Color.GRAY));
        }

        View sectionDescription = findViewById(R.id.section_description);
        if (task.getDescription() != null && !task.getDescription().isEmpty()) {
            sectionDescription.setVisibility(View.VISIBLE);
            description.setText(task.getDescription());
        } else {
            sectionDescription.setVisibility(View.GONE);
        }

        if (task.getBackgroundColor() != 0) {
            int bgColor = task.getBackgroundColor();
            toolbar.setBackgroundColor(bgColor);
            statusBarScrim.setBackgroundColor(bgColor);
            int contrastColor = PreferencesManager.getContrastColor(bgColor);
            toolbar.setNavigationIconTint(contrastColor);
            ColorStateList iconTint = ColorStateList.valueOf(contrastColor);
            btnEdit.setImageTintList(iconTint);
            btnMore.setImageTintList(iconTint);
            EdgeToEdgeHelper.setLightStatusBars(this, ColorUtils.calculateLuminance(bgColor) > 0.5);
        } else {
            int defaultBg = MaterialColors.getColor(toolbar, android.R.attr.colorBackground, Color.TRANSPARENT);
            int defaultFg = MaterialColors.getColor(toolbar, com.google.android.material.R.attr.colorOnSurface, Color.GRAY);
            toolbar.setBackgroundColor(defaultBg);
            statusBarScrim.setBackgroundColor(ContextCompat.getColor(this, R.color.status_bar_bg));
            toolbar.setNavigationIconTint(defaultFg);
            ColorStateList iconTint = ColorStateList.valueOf(defaultFg);
            btnEdit.setImageTintList(iconTint);
            btnMore.setImageTintList(iconTint);
            boolean isNight = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            EdgeToEdgeHelper.setLightStatusBars(this, !isNight);
        }

        boolean isCompleted = task.isCompleted();
        btnComplete.setText(isCompleted ? R.string.mark_as_active : R.string.mark_as_completed);

        if (isCompleted) {
            btnComplete.setBackgroundColor(Color.TRANSPARENT);
            btnComplete.setTextColor(themeColor);
            btnComplete.setElevation(0);
        } else {
            btnComplete.setBackgroundColor(themeColor);
            btnComplete.setTextColor(onThemeColor);
            btnComplete.setElevation(2 * getResources().getDisplayMetrics().density);
        }
    }

    private void showDeleteConfirmation() {
        Task currentTask = viewModel.getCurrentTask();
        if (currentTask == null || getSupportFragmentManager().findFragmentByTag(TAG_DELETE_TASK) != null) {
            return;
        }
        DeleteTaskDialogFragment.newInstance(
                REQUEST_DELETE_TASK,
                currentTask.getId(),
                currentTask.getDateTime(),
                TaskConstants.isRecurring(currentTask.getRecurrenceType())
        ).show(getSupportFragmentManager(), TAG_DELETE_TASK);
    }
}
