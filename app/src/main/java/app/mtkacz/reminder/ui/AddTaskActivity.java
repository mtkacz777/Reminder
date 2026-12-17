package app.mtkacz.reminder.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.ui.AddTaskViewModel.CustomRecurrenceParams;
import app.mtkacz.reminder.ui.AddTaskViewModel.EndOption;
import app.mtkacz.reminder.ui.AddTaskViewModel.FormUiState;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.ColorPalette;
import app.mtkacz.reminder.util.EdgeToEdgeHelper;
import app.mtkacz.reminder.util.PickerHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * Form activity for creating a new task or editing an existing {@link Task}.
 *
 * <p>Binds Material 3 inputs, date/time pickers ({@link PickerHelper}), recurrence and reminder
 * bottom sheets, and task color selection ({@link ColorPickerBottomSheet}) to {@link AddTaskViewModel},
 * observing {@link FormUiState} and one-time validation/save events.
 */
public class AddTaskActivity extends AppCompatActivity {

    private static final String REQUEST_RECURRENCE_PICKER = "request_recurrence_picker";
    private static final String REQUEST_CUSTOM_RECURRENCE = "request_custom_recurrence";
    private static final String REQUEST_REMINDER_PICKER = "request_reminder_picker";
    private static final String REQUEST_CUSTOM_REMINDER = "request_custom_reminder";
    private static final String REQUEST_TASK_COLOR = "request_task_color";
    private static final String REQUEST_EXACT_ALARM_PROMPT = "request_exact_alarm_prompt";
    private static final String TAG_EXACT_ALARM_PROMPT = "exact_alarm_prompt";

    private AddTaskViewModel viewModel;
    private EditText editTitle, editDescription, editEndOccurrences;
    private Button btnDate, btnTime, btnEndDate, spinnerRecurrence, spinnerReminder;
    private TextView textColorName;
    private View layoutEndOptions, layoutOccurrences, viewColorDot, layoutColorPicker;
    private RadioButton radioForever, radioUntilDate, radioAfterOccurrences;
    private int currentThemeColor = Color.GRAY;

    private final DateTimeFormatter dateFormat =
            DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault());
    private final DateTimeFormatter timeFormat =
            DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault());
    private final DateTimeFormatter endDateFormat =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdgeHelper.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_task);

        viewModel = new ViewModelProvider(this, AddTaskViewModel.factory(this))
                .get(AddTaskViewModel.class);

        EdgeToEdgeHelper.applyStatusBarScrimHeight(findViewById(R.id.status_bar_scrim));
        EdgeToEdgeHelper.applyBottomAndImePadding(findViewById(R.id.scroll_add_task));

        editTitle = findViewById(R.id.edit_text_title);
        editDescription = findViewById(R.id.edit_text_description);
        editEndOccurrences = findViewById(R.id.edit_end_occurrences);
        btnDate = findViewById(R.id.button_date_picker);
        btnTime = findViewById(R.id.button_time_picker);
        btnEndDate = findViewById(R.id.button_end_date_picker);
        spinnerRecurrence = findViewById(R.id.spinner_recurrence);
        layoutColorPicker = findViewById(R.id.layout_color_picker);
        viewColorDot = findViewById(R.id.view_color_dot);
        textColorName = findViewById(R.id.text_color_name);
        layoutEndOptions = findViewById(R.id.layout_end_options);
        layoutOccurrences = findViewById(R.id.layout_end_occurrences);
        radioForever = findViewById(R.id.radio_forever);
        radioUntilDate = findViewById(R.id.radio_until_date);
        radioAfterOccurrences = findViewById(R.id.radio_after_occurrences);
        spinnerReminder = findViewById(R.id.spinner_reminder);

        int editingTaskId = getIntent().getIntExtra("task_id", -1);

        setupPickers();
        setupSpinner();
        setupEndOptions();
        setupColorSpinner();
        setupReminderSpinner();

        applyThemeColor(viewModel.getAppThemeColor());

        MaterialToolbar toolbar = findViewById(R.id.toolbar_add_task);
        EdgeToEdgeHelper.applySystemBarPadding(toolbar, true, false, true, false);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setHomeAsUpIndicator(R.drawable.ic_close);
            getSupportActionBar().setTitle(editingTaskId != -1 ? R.string.edit_task : R.string.new_task);
        }
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finish();
            }
        });

        observeViewModel();
        viewModel.initialize(editingTaskId, AlarmHelper.canScheduleExactAlarms(this));
    }

    @Override
    protected void onResume() {
        super.onResume();
        viewModel.onExactAlarmPermissionChecked(AlarmHelper.canScheduleExactAlarms(this));
    }

    private void observeViewModel() {
        viewModel.getFormState().observe(this, this::renderFormState);

        viewModel.getLoadedTaskFieldsEvent().observe(this, event -> {
            if (event == null) {
                return;
            }
            AddTaskViewModel.LoadedTaskFields fields = event.getContentIfNotHandled();
            if (fields == null) {
                return;
            }
            editTitle.setText(fields.title());
            editDescription.setText(fields.description());
            if (fields.initialOccurrencesText() != null) {
                editEndOccurrences.setText(fields.initialOccurrencesText());
            }
        });

        viewModel.getTitleRequiredErrorEvent().observe(this, event -> {
            if (event != null && event.getContentIfNotHandled() != null) {
                editTitle.setError(getString(R.string.error_title_required));
            }
        });

        viewModel.getFirstAlertPromptCandidateEvent().observe(this, event -> {
            if (event == null) {
                return;
            }
            String reminderType = event.getContentIfNotHandled();
            if (reminderType != null) {
                maybeShowFirstAlertExactAlarmPrompt(reminderType);
            }
        });

        viewModel.getExactAlarmGrantedSnackbarEvent().observe(this, event -> {
            if (event != null && event.getContentIfNotHandled() != null) {
                showSnackbar(getString(R.string.exact_alarms_granted_snackbar), Snackbar.LENGTH_SHORT);
            }
        });

        viewModel.getTaskSavedEvent().observe(this, event -> {
            if (event != null && event.getContentIfNotHandled() != null && !isFinishing() && !isDestroyed()) {
                finish();
            }
        });
    }

    private void renderFormState(@NonNull FormUiState state) {
        btnDate.setText(dateFormat.format(state.selectedDateTime()));
        btnTime.setText(timeFormat.format(state.selectedDateTime()));
        btnEndDate.setText(endDateFormat.format(state.selectedEndDate()));
        updateColorDisplay(state.selectedColor());
        updateRecurrenceDisplay(state);
        renderEndOptionSelection(state.selectedEndOption());
        updateReminderDisplay(state);
    }

    private void showSnackbar(@NonNull CharSequence message, int duration) {
        View anchor = findViewById(android.R.id.content);
        if (anchor != null) {
            Snackbar.make(anchor, message, duration).show();
        }
    }

    private void applyThemeColor(int themeColor) {
        currentThemeColor = themeColor;
        int onThemeColor = PreferencesManager.getContrastColor(currentThemeColor);
        ColorStateList themeTint = ColorStateList.valueOf(currentThemeColor);

        for (Button btn : new Button[]{btnDate, btnTime, spinnerRecurrence, spinnerReminder}) {
            if (btn != null) {
                btn.setBackgroundTintList(themeTint);
                btn.setTextColor(onThemeColor);
            }
        }

        for (RadioButton rb : new RadioButton[]{radioForever, radioUntilDate, radioAfterOccurrences}) {
            if (rb != null) {
                rb.setButtonTintList(themeTint);
            }
        }

        FormUiState currentState = viewModel.getFormState().getValue();
        renderEndOptionSelection(currentState != null ? currentState.selectedEndOption() : EndOption.FOREVER);

        for (int id : new int[]{R.id.icon_date_time, R.id.icon_recurrence, R.id.icon_reminder, R.id.icon_task_color}) {
            ImageView icon = findViewById(id);
            if (icon != null) {
                icon.setImageTintList(themeTint);
            }
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_add_task, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_save) {
            viewModel.saveTask(
                    editTitle.getText().toString(),
                    editDescription.getText().toString(),
                    editEndOccurrences.getText().toString(),
                    AlarmHelper.canScheduleExactAlarms(this)
            );
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void updateReminderDisplay(@NonNull FormUiState state) {
        String reminderType = state.selectedReminderType();
        if (TaskConstants.REMINDER_CUSTOM.equals(reminderType)) {
            Task temp = new Task("", "", 0, TaskConstants.RECURRENCE_NONE, 1);
            temp.setReminderType(TaskConstants.REMINDER_CUSTOM);
            temp.setReminderInterval(state.customReminderInterval());
            temp.setReminderUnit(state.customReminderUnit());
            spinnerReminder.setText(RecurrenceUtils.getReminderText(this, temp));
        } else {
            String reminderText = switch (reminderType) {
                case TaskConstants.REMINDER_AT_TIME -> getString(R.string.reminder_at_time);
                case TaskConstants.REMINDER_5M_BEFORE -> getString(R.string.reminder_5m_before);
                case TaskConstants.REMINDER_10M_BEFORE -> getString(R.string.reminder_10m_before);
                case TaskConstants.REMINDER_15M_BEFORE -> getString(R.string.reminder_15m_before);
                case TaskConstants.REMINDER_30M_BEFORE -> getString(R.string.reminder_30m_before);
                case TaskConstants.REMINDER_1H_BEFORE -> getString(R.string.reminder_1h_before);
                case TaskConstants.REMINDER_DAY_BEFORE -> getString(R.string.reminder_day_before);
                case TaskConstants.REMINDER_WEEK_BEFORE -> getString(R.string.reminder_week_before);
                default -> getString(R.string.reminder_none);
            };
            spinnerReminder.setText(reminderText);
        }
    }

    private void setupPickers() {
        btnDate.setOnClickListener(v -> {
            FormUiState state = viewModel.getFormState().getValue();
            if (state == null) {
                return;
            }
            PickerHelper.showDatePicker(
                    this,
                    getSupportFragmentManager(),
                    "task_date_picker",
                    R.string.select_date,
                    state.selectedDateTime().toLocalDate(),
                    pickedDate -> viewModel.onDatePicked(pickedDate)
            );
        });

        btnTime.setOnClickListener(v -> {
            FormUiState state = viewModel.getFormState().getValue();
            if (state == null) {
                return;
            }
            PickerHelper.showTimePicker(
                    this,
                    getSupportFragmentManager(),
                    "task_time_picker",
                    R.string.select_time,
                    state.selectedDateTime().getHour(),
                    state.selectedDateTime().getMinute(),
                    (hourOfDay, minute) -> viewModel.onTimePicked(hourOfDay, minute)
            );
        });
    }

    private void updateRecurrenceDisplay(@NonNull FormUiState state) {
        Task tempTask = new Task("", "", 0, state.selectedRecurrenceType(), state.recurrenceInterval());
        tempTask.setRecurrenceDays(state.recurrenceDays());
        spinnerRecurrence.setText(RecurrenceUtils.getRecurrenceSummary(this, tempTask));
        boolean showStandardEndOptions = TaskConstants.isRecurring(state.selectedRecurrenceType())
                && !state.endOptionsManagedByCustomDialog();
        layoutEndOptions.setVisibility(showStandardEndOptions ? View.VISIBLE : View.GONE);
    }

    private void setupSpinner() {
        String[] options = {
                getString(R.string.recurrence_none),
                getString(R.string.recurrence_daily),
                getString(R.string.recurrence_weekly),
                getString(R.string.recurrence_monthly),
                getString(R.string.recurrence_yearly),
                getString(R.string.recurrence_custom)
        };

        int[] icons = {
                R.drawable.ic_close,
                R.drawable.ic_day,
                R.drawable.ic_week,
                R.drawable.ic_month,
                R.drawable.ic_schedule,
                R.drawable.ic_tune
        };

        getSupportFragmentManager().setFragmentResultListener(REQUEST_RECURRENCE_PICKER, this, (requestKey, result) -> {
            int position = result.getInt(ListPickerBottomSheet.RESULT_POSITION, -1);
            if (position < 0) {
                return;
            }
            handleRecurrenceSelection(position);
        });

        getSupportFragmentManager().setFragmentResultListener(REQUEST_CUSTOM_RECURRENCE, this, (requestKey, result) ->
                viewModel.onCustomRecurrenceConfigured(
                        result.getString(CustomRecurrenceDialog.RESULT_TYPE, TaskConstants.RECURRENCE_DAILY),
                        result.getInt(CustomRecurrenceDialog.RESULT_INTERVAL, 1),
                        result.getString(CustomRecurrenceDialog.RESULT_DAYS, ""),
                        result.getString(CustomRecurrenceDialog.RESULT_END_TYPE, TaskConstants.END_FOREVER),
                        result.getLong(CustomRecurrenceDialog.RESULT_END_DATE, 0L),
                        result.getInt(CustomRecurrenceDialog.RESULT_END_OCCURRENCES, 1)
                ));

        spinnerRecurrence.setOnClickListener(v -> {
            if (getSupportFragmentManager().findFragmentByTag("recurrence_picker") != null) {
                return;
            }
            ListPickerBottomSheet.newInstance(
                    REQUEST_RECURRENCE_PICKER,
                    getString(R.string.recurrence_title),
                    options,
                    icons
            ).show(getSupportFragmentManager(), "recurrence_picker");
        });
    }

    private void handleRecurrenceSelection(int position) {
        if (position == 5) { // Custom
            if (getSupportFragmentManager().findFragmentByTag("custom_recurrence") != null) {
                return;
            }
            CustomRecurrenceParams params = viewModel.resolveCustomRecurrenceParams(
                    editEndOccurrences.getText().toString());
            CustomRecurrenceDialog.newInstance(
                    REQUEST_CUSTOM_RECURRENCE,
                    params.recurrenceType(),
                    params.recurrenceInterval(),
                    params.recurrenceDays(),
                    params.effectiveEndType(),
                    params.effectiveEndDate(),
                    params.effectiveEndOccurrences()
            ).show(getSupportFragmentManager(), "custom_recurrence");
        } else {
            viewModel.onStandardRecurrenceSelected(position);
        }
    }

    private void setupColorSpinner() {
        getSupportFragmentManager().setFragmentResultListener(REQUEST_TASK_COLOR, this, (requestKey, result) ->
                viewModel.onColorSelected(result.getInt(ColorPickerBottomSheet.RESULT_COLOR, 0)));

        layoutColorPicker.setOnClickListener(v -> {
            if (getSupportFragmentManager().findFragmentByTag("color_picker") != null) {
                return;
            }
            FormUiState state = viewModel.getFormState().getValue();
            int selectedColor = state != null ? state.selectedColor() : 0;
            ColorPalette.PaletteData palette = ColorPalette.getTaskColors(this);
            ColorPickerBottomSheet.newInstance(
                    REQUEST_TASK_COLOR,
                    getString(R.string.select_task_color),
                    palette.colors,
                    palette.names,
                    selectedColor,
                    0,
                    getString(R.string.color_default),
                    getString(R.string.color_default_task_subtitle)
            ).show(getSupportFragmentManager(), "color_picker");
        });
    }

    private void updateColorDisplay(int selectedColor) {
        textColorName.setText(ColorPalette.getTaskColorName(this, selectedColor));

        GradientDrawable dotDrawable = new GradientDrawable();
        dotDrawable.setShape(GradientDrawable.OVAL);
        int outline = MaterialColors.getColor(
                viewColorDot, com.google.android.material.R.attr.colorOutline, Color.GRAY);
        int strokePx = Math.round(1.5f * getResources().getDisplayMetrics().density);
        if (selectedColor == 0) {
            dotDrawable.setColor(Color.TRANSPARENT);
            dotDrawable.setStroke(strokePx, outline);
        } else {
            dotDrawable.setColor(selectedColor);
            dotDrawable.setStroke(Math.round(getResources().getDisplayMetrics().density),
                    ColorUtils.setAlphaComponent(outline, 140));
        }
        viewColorDot.setBackground(dotDrawable);
    }

    private void setupReminderSpinner() {
        String[] reminderOptions = {
                getString(R.string.reminder_none),
                getString(R.string.reminder_at_time),
                getString(R.string.reminder_5m_before),
                getString(R.string.reminder_10m_before),
                getString(R.string.reminder_15m_before),
                getString(R.string.reminder_30m_before),
                getString(R.string.reminder_1h_before),
                getString(R.string.reminder_day_before),
                getString(R.string.reminder_week_before),
                getString(R.string.reminder_custom)
        };

        getSupportFragmentManager().setFragmentResultListener(REQUEST_REMINDER_PICKER, this, (requestKey, result) -> {
            int position = result.getInt(ListPickerBottomSheet.RESULT_POSITION, -1);
            if (position < 0) {
                return;
            }
            if (position == 9) { // CUSTOM
                if (getSupportFragmentManager().findFragmentByTag("custom_reminder") == null) {
                    FormUiState state = viewModel.getFormState().getValue();
                    int interval = state != null ? state.customReminderInterval() : 1;
                    String unit = state != null ? state.customReminderUnit() : TaskConstants.UNIT_DAYS;
                    CustomReminderBottomSheet.newInstance(
                            REQUEST_CUSTOM_REMINDER,
                            interval,
                            unit
                    ).show(getSupportFragmentManager(), "custom_reminder");
                }
            } else {
                viewModel.onStandardReminderSelected(position);
            }
        });

        getSupportFragmentManager().setFragmentResultListener(REQUEST_CUSTOM_REMINDER, this, (requestKey, result) ->
                viewModel.onCustomReminderConfigured(
                        result.getInt(CustomReminderBottomSheet.RESULT_INTERVAL, 1),
                        result.getString(CustomReminderBottomSheet.RESULT_UNIT, TaskConstants.UNIT_DAYS)
                ));

        getSupportFragmentManager().setFragmentResultListener(REQUEST_EXACT_ALARM_PROMPT, this, (requestKey, result) -> {
            String action = result.getString(ExactAlarmPermissionBottomSheet.RESULT_ACTION, "");
            if (ExactAlarmPermissionBottomSheet.ACTION_OPEN_SETTINGS.equals(action)) {
                if (!AlarmHelper.openExactAlarmSettings(AddTaskActivity.this)) {
                    showSnackbar(
                            getString(R.string.exact_alarms_settings_unavailable),
                            Snackbar.LENGTH_LONG
                    );
                }
            }
        });

        spinnerReminder.setOnClickListener(v -> {
            if (getSupportFragmentManager().findFragmentByTag("reminder_picker") != null) {
                return;
            }
            ListPickerBottomSheet.newInstance(
                    REQUEST_REMINDER_PICKER,
                    getString(R.string.reminder_title),
                    reminderOptions,
                    null
            ).show(getSupportFragmentManager(), "reminder_picker");
        });
    }

    private void maybeShowFirstAlertExactAlarmPrompt(@Nullable String reminderType) {
        if (isFinishing() || isDestroyed() || getSupportFragmentManager().isStateSaved()) {
            return;
        }
        if (getSupportFragmentManager().findFragmentByTag(TAG_EXACT_ALARM_PROMPT) != null) {
            return;
        }
        if (!viewModel.consumeFirstAlertExactAlarmPromptIfNeeded(
                reminderType,
                AlarmHelper.canScheduleExactAlarms(this))) {
            return;
        }
        ExactAlarmPermissionBottomSheet.newInstance(
                REQUEST_EXACT_ALARM_PROMPT,
                ExactAlarmPermissionBottomSheet.REASON_FIRST_ALERT
        ).show(getSupportFragmentManager(), TAG_EXACT_ALARM_PROMPT);
    }

    private void renderEndOptionSelection(@NonNull EndOption option) {
        radioForever.setChecked(option == EndOption.FOREVER);
        radioUntilDate.setChecked(option == EndOption.UNTIL_DATE);
        radioAfterOccurrences.setChecked(option == EndOption.AFTER_OCCURRENCES);

        boolean isUntilDate = option == EndOption.UNTIL_DATE;
        boolean isAfterOccurrences = option == EndOption.AFTER_OCCURRENCES;

        btnEndDate.setEnabled(isUntilDate);
        btnEndDate.setAlpha(isUntilDate ? 1.0f : 0.45f);
        if (btnEndDate instanceof MaterialButton mb) {
            int color = isUntilDate ? currentThemeColor : Color.GRAY;
            mb.setTextColor(color);
            mb.setStrokeColor(ColorStateList.valueOf(color));
        }

        layoutOccurrences.setEnabled(isAfterOccurrences);
        editEndOccurrences.setEnabled(isAfterOccurrences);
        layoutOccurrences.setAlpha(isAfterOccurrences ? 1.0f : 0.45f);
        if (layoutOccurrences instanceof TextInputLayout til) {
            int strokeColor = isAfterOccurrences ? currentThemeColor : Color.GRAY;
            ColorStateList strokeStateList = new ColorStateList(
                    new int[][]{
                            new int[]{-android.R.attr.state_enabled},
                            new int[]{android.R.attr.state_focused},
                            new int[]{android.R.attr.state_hovered},
                            new int[]{}
                    },
                    new int[]{Color.GRAY, strokeColor, strokeColor, strokeColor}
            );
            til.setBoxStrokeColorStateList(strokeStateList);
            til.setBoxStrokeColor(strokeColor);
            til.refreshDrawableState();
        }
        if (!isAfterOccurrences && editEndOccurrences.hasFocus()) {
            editEndOccurrences.clearFocus();
        }
    }

    private void setupEndOptions() {
        radioForever.setOnClickListener(v -> viewModel.onEndOptionSelected(EndOption.FOREVER));
        radioUntilDate.setOnClickListener(v -> viewModel.onEndOptionSelected(EndOption.UNTIL_DATE));
        radioAfterOccurrences.setOnClickListener(v -> viewModel.onEndOptionSelected(EndOption.AFTER_OCCURRENCES));

        btnEndDate.setOnClickListener(v -> {
            FormUiState state = viewModel.getFormState().getValue();
            if (state == null) {
                return;
            }
            PickerHelper.showDatePicker(
                    this,
                    getSupportFragmentManager(),
                    "task_end_date_picker",
                    R.string.select_end_date,
                    state.selectedEndDate(),
                    pickedDate -> viewModel.onEndDatePicked(pickedDate)
            );
        });
    }
}
