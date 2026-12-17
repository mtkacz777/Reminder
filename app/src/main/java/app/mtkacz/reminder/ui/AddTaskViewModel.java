package app.mtkacz.reminder.ui;

import android.content.Context;
import android.graphics.Color;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.data.TaskRepository;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * ViewModel for {@link AddTaskActivity} managing task form state, validation,
 * recurrence/reminder mappings, loading existing tasks, and saving changes.
 */
public class AddTaskViewModel extends ViewModel {

    private static final String TAG = "AddTaskViewModel";

    public enum EndOption {
        FOREVER,
        UNTIL_DATE,
        AFTER_OCCURRENCES
    }

    public record FormUiState(
            @NonNull LocalDateTime selectedDateTime,
            @NonNull LocalDate selectedEndDate,
            int selectedColor,
            @NonNull EndOption selectedEndOption,
            @NonNull String selectedRecurrenceType,
            int recurrenceInterval,
            @NonNull String recurrenceDays,
            @NonNull String customEndType,
            long customEndDate,
            int customEndOccurrences,
            boolean endOptionsManagedByCustomDialog,
            @NonNull String selectedReminderType,
            int customReminderInterval,
            @NonNull String customReminderUnit
    ) {
    }

    public record LoadedTaskFields(
            @NonNull String title,
            @NonNull String description,
            @Nullable String initialOccurrencesText
    ) {
    }

    public record CustomRecurrenceParams(
            @NonNull String recurrenceType,
            int recurrenceInterval,
            @NonNull String recurrenceDays,
            @NonNull String effectiveEndType,
            long effectiveEndDate,
            int effectiveEndOccurrences
    ) {
    }

    private final TaskRepository repository;
    private final PreferencesManager prefs;
    private final Executor ioExecutor;
    private final Runnable rescheduleAllAction;
    private final Runnable markExactAlarmPromptNeededAction;
    private final Supplier<LocalDateTime> nowSupplier;
    private final ZoneId zoneId;

    private final MutableLiveData<FormUiState> formState = new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<LoadedTaskFields>> loadedTaskFieldsEvent =
            new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<Boolean>> titleRequiredErrorEvent =
            new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<String>> firstAlertPromptCandidateEvent =
            new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<Boolean>> exactAlarmGrantedSnackbarEvent =
            new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<Boolean>> taskSavedEvent =
            new MutableLiveData<>();

    private boolean initialized = false;
    private boolean lastExactAlarmGranted = false;
    private int editingTaskId = -1;
    @Nullable
    private Task existingTask;

    private LocalDateTime selectedDateTime;
    private LocalDate selectedEndDate;
    private int selectedColor = 0;
    private EndOption selectedEndOption = EndOption.FOREVER;
    private String selectedRecurrenceType = TaskConstants.RECURRENCE_NONE;
    private int recurrenceInterval = 1;
    private String recurrenceDays = "";
    private String customEndType = TaskConstants.END_FOREVER;
    private long customEndDate = 0L;
    private int customEndOccurrences = 1;
    private boolean endOptionsManagedByCustomDialog = false;
    private String selectedReminderType = TaskConstants.REMINDER_NONE;
    private int customReminderInterval = 1;
    private String customReminderUnit = TaskConstants.UNIT_DAYS;

    @NonNull
    public static ViewModelProvider.Factory factory(@NonNull Context context) {
        final Context appContext = context.getApplicationContext();
        return new ViewModelProvider.Factory() {
            @NonNull
            @Override
            @SuppressWarnings("unchecked")
            public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
                if (modelClass.isAssignableFrom(AddTaskViewModel.class)) {
                    return (T) new AddTaskViewModel(
                            new TaskRepository(appContext),
                            new PreferencesManager(appContext),
                            AppDatabase.databaseExecutor,
                            () -> AlarmHelper.rescheduleAll(appContext),
                            AlarmHelper::markExactAlarmPromptNeeded,
                            () -> LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES),
                            ZoneId.systemDefault()
                    );
                }
                throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
            }
        };
    }

    @VisibleForTesting
    public AddTaskViewModel(
            @NonNull TaskRepository repository,
            @NonNull PreferencesManager prefs,
            @NonNull Executor ioExecutor,
            @NonNull Runnable rescheduleAllAction,
            @NonNull Runnable markExactAlarmPromptNeededAction,
            @NonNull Supplier<LocalDateTime> nowSupplier,
            @NonNull ZoneId zoneId
    ) {
        this.repository = repository;
        this.prefs = prefs;
        this.ioExecutor = ioExecutor;
        this.rescheduleAllAction = rescheduleAllAction;
        this.markExactAlarmPromptNeededAction = markExactAlarmPromptNeededAction;
        this.nowSupplier = nowSupplier;
        this.zoneId = zoneId;
        LocalDateTime initialNow = nowSupplier.get().truncatedTo(ChronoUnit.MINUTES);
        this.selectedDateTime = initialNow;
        this.selectedEndDate = initialNow.toLocalDate();
    }

    @NonNull
    public LiveData<FormUiState> getFormState() {
        return formState;
    }

    @NonNull
    public LiveData<OneTimeEvent<LoadedTaskFields>> getLoadedTaskFieldsEvent() {
        return loadedTaskFieldsEvent;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getTitleRequiredErrorEvent() {
        return titleRequiredErrorEvent;
    }

    @NonNull
    public LiveData<OneTimeEvent<String>> getFirstAlertPromptCandidateEvent() {
        return firstAlertPromptCandidateEvent;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getExactAlarmGrantedSnackbarEvent() {
        return exactAlarmGrantedSnackbarEvent;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getTaskSavedEvent() {
        return taskSavedEvent;
    }

    public int getAppThemeColor() {
        return prefs.getAppTextColor(Color.GRAY);
    }

    public void initialize(int targetEditingTaskId, boolean initialExactAlarmGranted) {
        if (initialized) {
            return;
        }
        initialized = true;
        this.editingTaskId = targetEditingTaskId;
        this.lastExactAlarmGranted = initialExactAlarmGranted;

        LocalDateTime now = nowSupplier.get().truncatedTo(ChronoUnit.MINUTES);
        this.selectedEndDate = now.toLocalDate();
        if (targetEditingTaskId == -1) {
            this.selectedDateTime = now
                    .withHour(prefs.getDefaultHour())
                    .withMinute(prefs.getDefaultMinute())
                    .truncatedTo(ChronoUnit.MINUTES);
            publishFormState(false);
            return;
        }

        this.selectedDateTime = now;
        publishFormState(false);
        ioExecutor.execute(() -> loadTaskDataSync(targetEditingTaskId));
    }

    private void loadTaskDataSync(int targetTaskId) {
        Task loadedTask = repository.getTaskByIdSync(targetTaskId);
        this.existingTask = loadedTask;
        if (loadedTask == null) {
            return;
        }

        this.selectedDateTime = Instant.ofEpochMilli(loadedTask.getDateTime())
                .atZone(zoneId)
                .toLocalDateTime()
                .truncatedTo(ChronoUnit.MINUTES);
        this.selectedColor = loadedTask.getBackgroundColor();
        this.selectedRecurrenceType = normalizeRecurrenceType(loadedTask.getRecurrenceType());
        this.recurrenceInterval = Math.max(1, loadedTask.getRecurrenceInterval());
        this.recurrenceDays = loadedTask.getRecurrenceDays() != null ? loadedTask.getRecurrenceDays() : "";
        this.customEndType = normalizeEndType(loadedTask.getEndType());
        this.customEndDate = loadedTask.getEndDate();
        this.customEndOccurrences = Math.max(1, loadedTask.getEndOccurrences());
        this.endOptionsManagedByCustomDialog = false;

        String occurrencesText = null;
        if (TaskConstants.isRecurring(this.selectedRecurrenceType)) {
            if (TaskConstants.END_UNTIL_DATE.equals(this.customEndType)) {
                if (this.customEndDate > 0) {
                    this.selectedEndDate = RecurrenceUtils.toLocalDate(this.customEndDate, zoneId);
                }
                this.selectedEndOption = EndOption.UNTIL_DATE;
            } else if (TaskConstants.END_AFTER_OCCURRENCES.equals(this.customEndType)) {
                occurrencesText = String.valueOf(this.customEndOccurrences);
                this.selectedEndOption = EndOption.AFTER_OCCURRENCES;
            } else {
                this.selectedEndOption = EndOption.FOREVER;
            }
        }

        this.selectedReminderType = TaskConstants.normalizeReminderType(loadedTask.getReminderType());
        this.customReminderInterval = Math.max(1, loadedTask.getReminderInterval());
        this.customReminderUnit = TaskConstants.normalizeReminderUnit(loadedTask.getReminderUnit());

        publishFormState(true);
        String safeTitle = loadedTask.getTitle() != null ? loadedTask.getTitle() : "";
        String safeDesc = loadedTask.getDescription() != null ? loadedTask.getDescription() : "";
        loadedTaskFieldsEvent.postValue(new OneTimeEvent<>(
                new LoadedTaskFields(safeTitle, safeDesc, occurrencesText)
        ));
    }

    public void onExactAlarmPermissionChecked(boolean grantedNow) {
        if (AlarmHelper.shouldRescheduleAfterExactAlarmPermissionChange(lastExactAlarmGranted, grantedNow)) {
            rescheduleAllAction.run();
            exactAlarmGrantedSnackbarEvent.setValue(new OneTimeEvent<>(Boolean.TRUE));
        }
        lastExactAlarmGranted = grantedNow;
    }

    public void onDatePicked(@NonNull LocalDate pickedDate) {
        selectedDateTime = selectedDateTime.with(pickedDate);
        publishFormState(false);
    }

    public void onTimePicked(int hourOfDay, int minute) {
        selectedDateTime = selectedDateTime
                .withHour(hourOfDay)
                .withMinute(minute)
                .truncatedTo(ChronoUnit.MINUTES);
        publishFormState(false);
    }

    public void onEndDatePicked(@NonNull LocalDate pickedDate) {
        selectedEndDate = pickedDate;
        publishFormState(false);
    }

    public void onEndOptionSelected(@NonNull EndOption option) {
        selectedEndOption = option;
        publishFormState(false);
    }

    public void onColorSelected(int color) {
        selectedColor = color;
        publishFormState(false);
    }

    public void onStandardRecurrenceSelected(int position) {
        selectedRecurrenceType = recurrenceTypeForPickerPosition(position);
        recurrenceDays = "";
        recurrenceInterval = 1;
        endOptionsManagedByCustomDialog = false;
        publishFormState(false);
    }

    @NonNull
    public CustomRecurrenceParams resolveCustomRecurrenceParams(@Nullable String rawEndOccurrences) {
        String effectiveEndType = resolveEndTypeForSave(
                endOptionsManagedByCustomDialog || !TaskConstants.isRecurring(selectedRecurrenceType),
                selectedEndOption == EndOption.UNTIL_DATE,
                selectedEndOption == EndOption.AFTER_OCCURRENCES,
                customEndType
        );
        long effectiveEndDate = (!endOptionsManagedByCustomDialog
                && TaskConstants.END_UNTIL_DATE.equals(effectiveEndType))
                ? RecurrenceUtils.getStartOfDayMillis(selectedEndDate, zoneId)
                : customEndDate;
        int effectiveEndOccurrences = (!endOptionsManagedByCustomDialog
                && TaskConstants.END_AFTER_OCCURRENCES.equals(effectiveEndType))
                ? parseEndOccurrences(rawEndOccurrences, customEndOccurrences)
                : customEndOccurrences;

        return new CustomRecurrenceParams(
                selectedRecurrenceType,
                recurrenceInterval,
                recurrenceDays,
                effectiveEndType,
                effectiveEndDate,
                effectiveEndOccurrences
        );
    }

    public void onCustomRecurrenceConfigured(
            @Nullable String type,
            int interval,
            @Nullable String days,
            @Nullable String endType,
            long endDate,
            int endOccurrences
    ) {
        selectedRecurrenceType = normalizeRecurrenceType(type);
        recurrenceInterval = Math.max(1, interval);
        recurrenceDays = days != null ? days : "";
        customEndType = normalizeEndType(endType);
        customEndDate = endDate;
        customEndOccurrences = Math.max(1, endOccurrences);
        endOptionsManagedByCustomDialog = true;
        publishFormState(false);
    }

    public void onStandardReminderSelected(int position) {
        selectedReminderType = reminderTypeForPickerPosition(position);
        publishFormState(false);
        firstAlertPromptCandidateEvent.setValue(new OneTimeEvent<>(selectedReminderType));
    }

    public void onCustomReminderConfigured(int interval, @Nullable String unit) {
        selectedReminderType = TaskConstants.REMINDER_CUSTOM;
        customReminderInterval = Math.max(1, interval);
        customReminderUnit = TaskConstants.normalizeReminderUnit(unit);
        publishFormState(false);
        firstAlertPromptCandidateEvent.setValue(new OneTimeEvent<>(selectedReminderType));
    }

    public boolean consumeFirstAlertExactAlarmPromptIfNeeded(
            @Nullable String reminderType,
            boolean canScheduleExactAlarms
    ) {
        if (!AlarmHelper.shouldShowFirstAlertExactAlarmPrompt(
                reminderType,
                prefs.hasSeenExactAlarmFirstAlertPrompt(),
                canScheduleExactAlarms)) {
            return false;
        }
        prefs.setHasSeenExactAlarmFirstAlertPrompt(true);
        return true;
    }

    public void saveTask(
            @Nullable String rawTitle,
            @Nullable String rawDescription,
            @Nullable String rawEndOccurrences,
            boolean canScheduleExactAlarms
    ) {
        String title = rawTitle != null ? rawTitle.trim() : "";
        String description = rawDescription != null ? rawDescription.trim() : "";

        if (title.isEmpty()) {
            titleRequiredErrorEvent.setValue(new OneTimeEvent<>(Boolean.TRUE));
            return;
        }

        final long targetDateTime = selectedDateTime.atZone(zoneId).toInstant().toEpochMilli();
        final String recurrence = selectedRecurrenceType;
        final boolean isRecurring = TaskConstants.isRecurring(recurrence);
        final int interval = isRecurring ? Math.max(1, recurrenceInterval) : 1;
        final String days = isRecurring ? recurrenceDays : "";
        final int targetColor = selectedColor;
        final String targetReminderType = selectedReminderType;
        final int targetReminderInterval = TaskConstants.REMINDER_CUSTOM.equals(targetReminderType)
                ? Math.max(1, customReminderInterval)
                : 0;
        final String targetReminderUnit = TaskConstants.REMINDER_CUSTOM.equals(targetReminderType)
                ? customReminderUnit
                : TaskConstants.UNIT_DAYS;

        final String resolvedEndType;
        final long resolvedEndDate;
        final int resolvedEndOccurrences;
        if (isRecurring) {
            resolvedEndType = resolveEndTypeForSave(
                    endOptionsManagedByCustomDialog,
                    selectedEndOption == EndOption.UNTIL_DATE,
                    selectedEndOption == EndOption.AFTER_OCCURRENCES,
                    customEndType
            );
            if (TaskConstants.END_UNTIL_DATE.equals(resolvedEndType)) {
                resolvedEndDate = endOptionsManagedByCustomDialog
                        ? customEndDate
                        : RecurrenceUtils.getStartOfDayMillis(selectedEndDate, zoneId);
                resolvedEndOccurrences = 0;
            } else if (TaskConstants.END_AFTER_OCCURRENCES.equals(resolvedEndType)) {
                resolvedEndDate = 0L;
                resolvedEndOccurrences = endOptionsManagedByCustomDialog
                        ? Math.max(1, customEndOccurrences)
                        : parseEndOccurrences(rawEndOccurrences, 10);
            } else {
                resolvedEndDate = 0L;
                resolvedEndOccurrences = 0;
            }
        } else {
            resolvedEndType = TaskConstants.END_FOREVER;
            resolvedEndDate = 0L;
            resolvedEndOccurrences = 0;
        }

        final Task existingSnapshot = existingTask;
        final int targetEditingId = editingTaskId;

        ioExecutor.execute(() -> {
            try {
                Task task = existingSnapshot;
                if (task == null && targetEditingId != -1) {
                    task = repository.getTaskByIdSync(targetEditingId);
                }
                boolean isUpdate = task != null;
                if (!isUpdate) {
                    task = new Task(title, description, targetDateTime, recurrence, interval);
                } else {
                    task.setTitle(title);
                    task.setDescription(description);
                    task.setDateTime(targetDateTime);
                    task.setRecurrenceType(recurrence);
                    task.setRecurrenceInterval(interval);
                }
                task.setRecurrenceDays(days);
                task.setBackgroundColor(targetColor);
                task.setReminderType(targetReminderType);
                task.setReminderInterval(targetReminderInterval);
                task.setReminderUnit(targetReminderUnit);
                task.setEndType(resolvedEndType);
                task.setEndDate(resolvedEndDate);
                task.setEndOccurrences(resolvedEndOccurrences);

                if (isUpdate) {
                    repository.updateTaskSync(task);
                    Log.d(TAG, "Updated task in database: ID=" + task.getId()
                            + ", recurrence=" + task.getRecurrenceType()
                            + ", endType=" + task.getEndType()
                            + ", endOccurrences=" + task.getEndOccurrences());
                } else {
                    repository.insertTaskSync(task);
                    Log.d(TAG, "Added new task to database: ID=" + task.getId()
                            + ", recurrence=" + task.getRecurrenceType()
                            + ", endType=" + task.getEndType()
                            + ", endOccurrences=" + task.getEndOccurrences());
                }

                if (AlarmHelper.shouldPromptForExactAlarmPermission(
                        targetReminderType,
                        canScheduleExactAlarms)) {
                    markExactAlarmPromptNeededAction.run();
                }
                taskSavedEvent.postValue(new OneTimeEvent<>(Boolean.TRUE));
            } catch (Exception e) {
                Log.e(TAG, "Save error: " + e.getMessage(), e);
            }
        });
    }

    private void publishFormState(boolean fromBackground) {
        FormUiState snapshot = new FormUiState(
                selectedDateTime,
                selectedEndDate,
                selectedColor,
                selectedEndOption,
                selectedRecurrenceType,
                recurrenceInterval,
                recurrenceDays,
                customEndType,
                customEndDate,
                customEndOccurrences,
                endOptionsManagedByCustomDialog,
                selectedReminderType,
                customReminderInterval,
                customReminderUnit
        );
        if (fromBackground) {
            formState.postValue(snapshot);
        } else {
            formState.setValue(snapshot);
        }
    }

    @VisibleForTesting
    @NonNull
    static String recurrenceTypeForPickerPosition(int position) {
        return switch (position) {
            case 1 -> TaskConstants.RECURRENCE_DAILY;
            case 2 -> TaskConstants.RECURRENCE_WEEKLY;
            case 3 -> TaskConstants.RECURRENCE_MONTHLY;
            case 4 -> TaskConstants.RECURRENCE_YEARLY;
            default -> TaskConstants.RECURRENCE_NONE;
        };
    }

    @VisibleForTesting
    @NonNull
    static String reminderTypeForPickerPosition(int position) {
        return switch (position) {
            case 1 -> TaskConstants.REMINDER_AT_TIME;
            case 2 -> TaskConstants.REMINDER_5M_BEFORE;
            case 3 -> TaskConstants.REMINDER_10M_BEFORE;
            case 4 -> TaskConstants.REMINDER_15M_BEFORE;
            case 5 -> TaskConstants.REMINDER_30M_BEFORE;
            case 6 -> TaskConstants.REMINDER_1H_BEFORE;
            case 7 -> TaskConstants.REMINDER_DAY_BEFORE;
            case 8 -> TaskConstants.REMINDER_WEEK_BEFORE;
            case 9 -> TaskConstants.REMINDER_CUSTOM;
            default -> TaskConstants.REMINDER_NONE;
        };
    }

    @VisibleForTesting
    @NonNull
    static String normalizeRecurrenceType(@Nullable String type) {
        return TaskConstants.normalizeRecurrenceType(type);
    }

    @VisibleForTesting
    @NonNull
    static String normalizeEndType(@Nullable String endType) {
        return TaskConstants.normalizeEndType(endType);
    }

    @VisibleForTesting
    @NonNull
    static String resolveEndTypeForSave(
            boolean endOptionsManagedByCustomDialog,
            boolean isUntilDateSelected,
            boolean isAfterOccurrencesSelected,
            @Nullable String customEndType
    ) {
        if (endOptionsManagedByCustomDialog) {
            return normalizeEndType(customEndType);
        }
        if (isUntilDateSelected) {
            return TaskConstants.END_UNTIL_DATE;
        }
        if (isAfterOccurrencesSelected) {
            return TaskConstants.END_AFTER_OCCURRENCES;
        }
        return TaskConstants.END_FOREVER;
    }

    @VisibleForTesting
    static int parseEndOccurrences(@Nullable String rawText, int defaultValue) {
        int safeDefault = Math.max(1, defaultValue);
        if (rawText == null) {
            return safeDefault;
        }
        String trimmed = rawText.trim();
        if (trimmed.isEmpty()) {
            return safeDefault;
        }
        try {
            return Math.max(1, Integer.parseInt(trimmed));
        } catch (NumberFormatException e) {
            return safeDefault;
        }
    }
}
