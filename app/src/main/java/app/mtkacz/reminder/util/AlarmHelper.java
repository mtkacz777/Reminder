package app.mtkacz.reminder.util;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.receiver.NotificationReceiver;

/**
 * Domain helper responsible for scheduling, cancelling, and tracking task notifications via
 * {@link AlarmManager} and {@link NotificationReceiver}.
 *
 * <p>Supports two distinct alarm slots per task ID:
 * <ul>
 *     <li><b>Main occurrence alarm</b> ({@code requestCode = taskId}) fired at the task's exact
 *     due date/time, and</li>
 *     <li><b>Optional early reminder alarm</b> ({@code requestCode = taskId + EARLY_ALARM_OFFSET})
 *     fired ahead of the occurrence (e.g., 15 minutes, 1 day, or custom offset earlier).</li>
 * </ul>
 *
 * <p>Uses {@link AlarmManager#setExactAndAllowWhileIdle} when {@code SCHEDULE_EXACT_ALARM} permission
 * is granted, gracefully falling back to inexact {@link AlarmManager#setAndAllowWhileIdle} otherwise,
 * and tracks delivered occurrence timestamps in {@link #DELIVERY_PREFS_NAME} to prevent duplicate
 * missed-alarm notifications after reboots.
 */
public class AlarmHelper {

    public static final String CHANNEL_ID = "reminder_channel";
    public static final String DELIVERY_PREFS_NAME = "notification_delivery_prefs";
    public static final int EARLY_ALARM_OFFSET = 1_000_000;
    public static final int SUMMARY_NOTIFICATION_ID = Integer.MAX_VALUE - 1;

    private static final String TAG = "AlarmHelper";
    private static final String KEY_NOTIFIED_PREFIX = "notified_";
    private static final String KEY_LAST_RESCHEDULE_TIME = "last_reschedule_time";
    private static final String KEY_LAST_RESCHEDULE_VERSION = "last_reschedule_version";
    private static final long STARTUP_RESCHEDULE_INTERVAL_MS = 24L * 60 * 60 * 1000L;
    private static final long MISSED_GRACE_PERIOD_MS = 24 * 60 * 60 * 1000L;
    private static final DateTimeFormatter LOG_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);
    private static final AtomicBoolean PENDING_EXACT_ALARM_PROMPT = new AtomicBoolean(false);

    @VisibleForTesting
    enum AlarmSchedulingMode {
        EXACT,
        INEXACT_FALLBACK
    }

    public static int getMainNotificationId(int taskId) {
        return taskId;
    }

    public static int getEarlyNotificationId(int taskId) {
        return taskId + EARLY_ALARM_OFFSET;
    }

    /**
     * Creates or updates the high-importance notification channel ({@link #CHANNEL_ID}) used for
     * task due alerts and early reminders.
     */
    public static void ensureNotificationChannel(@NonNull Context context) {
        NotificationManager notificationManager = context.getSystemService(NotificationManager.class);
        if (notificationManager == null) {
            return;
        }
        CharSequence name = context.getString(R.string.notification_channel_name);
        String description = context.getString(R.string.notification_channel_description);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                name,
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription(description);
        notificationManager.createNotificationChannel(channel);
    }

    public static void markExactAlarmPromptNeeded() {
        PENDING_EXACT_ALARM_PROMPT.set(true);
    }

    public static boolean consumeExactAlarmPromptNeeded() {
        return PENDING_EXACT_ALARM_PROMPT.getAndSet(false);
    }

    @VisibleForTesting
    @NonNull
    static AlarmSchedulingMode resolveSchedulingMode(boolean canScheduleExactAlarms) {
        return canScheduleExactAlarms ? AlarmSchedulingMode.EXACT : AlarmSchedulingMode.INEXACT_FALLBACK;
    }

    public static boolean shouldRescheduleAfterExactAlarmPermissionChange(
            boolean wasGranted,
            boolean isNowGranted
    ) {
        return !wasGranted && isNowGranted;
    }

    public static boolean shouldPromptForExactAlarmPermission(
            @Nullable String reminderType,
            boolean canScheduleExactAlarms
    ) {
        return TaskConstants.hasReminder(reminderType) && !canScheduleExactAlarms;
    }

    public static boolean shouldShowStartupExactAlarmPrompt(
            boolean hasSeenSyncOnboarding,
            boolean hasSeenStartupPrompt,
            boolean canScheduleExactAlarms
    ) {
        return hasSeenSyncOnboarding && !hasSeenStartupPrompt && !canScheduleExactAlarms;
    }

    public static boolean shouldShowFirstAlertExactAlarmPrompt(
            @Nullable String reminderType,
            boolean hasSeenFirstAlertPrompt,
            boolean canScheduleExactAlarms
    ) {
        return TaskConstants.hasReminder(reminderType)
                && !hasSeenFirstAlertPrompt
                && !canScheduleExactAlarms;
    }

    public static boolean canScheduleExactAlarms(@NonNull Context context) {
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        return alarmManager != null && alarmManager.canScheduleExactAlarms();
    }

    @NonNull
    public static Intent createExactAlarmSettingsIntent(@NonNull Context context) {
        Intent intent = new Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:" + context.getPackageName())
        );
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return intent;
    }

    public static boolean openExactAlarmSettings(@NonNull Context context) {
        Intent packageIntent = createExactAlarmSettingsIntent(context);
        try {
            context.startActivity(packageIntent);
            return true;
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "Exact alarm settings with package URI unavailable, trying generic action", e);
        }

        Intent genericIntent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
        if (!(context instanceof Activity)) {
            genericIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            context.startActivity(genericIntent);
            return true;
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "Generic exact alarm settings unavailable, falling back to app details", e);
        }

        Intent appDetailsIntent = new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + context.getPackageName())
        );
        if (!(context instanceof Activity)) {
            appDetailsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            context.startActivity(appDetailsIntent);
            return true;
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "Unable to open any settings screen for exact alarms", e);
            return false;
        }
    }

    /**
     * Synchronously recalculates and updates {@link AlarmManager} registrations for all tasks in Room
     * (cancelling alarms for completed or soft-deleted tasks). Must be called off the main thread.
     */
    public static void rescheduleAllSync(@NonNull Context context) {
        final Context appContext = context.getApplicationContext();
        List<Task> tasks = AppDatabase.getInstance(appContext).taskDao().getAllTasksIncludingDeleted();
        int scheduled = 0;
        int cancelled = 0;
        for (Task task : tasks) {
            if (task.isDeleted() || task.isCompleted()) {
                cancelNotification(appContext, task);
                cancelled++;
            } else {
                scheduleNotification(appContext, task, false);
                scheduled++;
            }
        }
        Log.d(TAG, "Rescheduled notifications (scheduled=" + scheduled
                + ", cancelled=" + cancelled + ")");
    }

    /**
     * Asynchronously reschedules alarms for all tasks on {@link AppDatabase#databaseExecutor}.
     */
    public static void rescheduleAll(@NonNull Context context) {
        rescheduleAll(context, null);
    }

    private static void rescheduleAll(@NonNull Context context, @Nullable Runnable onComplete) {
        final Context appContext = context.getApplicationContext();
        AppDatabase.databaseExecutor.execute(() -> {
            rescheduleAllSync(appContext);
            if (onComplete != null) {
                onComplete.run();
            }
        });
    }

    /**
     * Periodically refreshes all scheduled alarms on app startup (at most once every 24 hours, or
     * immediately after an app version upgrade).
     */
    public static void rescheduleAllIfNeeded(@NonNull Context context, int appVersionCode) {
        final Context appContext = context.getApplicationContext();
        final SharedPreferences prefs = appContext.getSharedPreferences(DELIVERY_PREFS_NAME, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (!shouldRunStartupReschedule(prefs, now, appVersionCode)) {
            Log.d(TAG, "Skipping startup rescheduleAll (already rescheduled within 24h for version "
                    + appVersionCode + ")");
            return;
        }
        rescheduleAll(appContext, () ->
                markStartupRescheduleCompleted(prefs, System.currentTimeMillis(), appVersionCode));
    }

    @VisibleForTesting
    static boolean shouldRunStartupReschedule(
            @NonNull SharedPreferences prefs,
            long nowMillis,
            int appVersionCode
    ) {
        int lastVersion = prefs.getInt(KEY_LAST_RESCHEDULE_VERSION, -1);
        long lastTime = prefs.getLong(KEY_LAST_RESCHEDULE_TIME, 0L);
        if (lastVersion != appVersionCode || lastTime <= 0L || nowMillis < lastTime) {
            return true;
        }
        return (nowMillis - lastTime) >= STARTUP_RESCHEDULE_INTERVAL_MS;
    }

    @VisibleForTesting
    static void markStartupRescheduleCompleted(
            @NonNull SharedPreferences prefs,
            long nowMillis,
            int appVersionCode
    ) {
        prefs.edit()
                .putLong(KEY_LAST_RESCHEDULE_TIME, nowMillis)
                .putInt(KEY_LAST_RESCHEDULE_VERSION, appVersionCode)
                .apply();
    }

    /**
     * Cancels any previous alarms for {@code task} and schedules its next upcoming main notification
     * (plus an optional early reminder if configured and still in the future).
     */
    public static void scheduleNotification(@NonNull Context context, @NonNull Task task) {
        scheduleNotification(context, task, false);
    }

    public static void scheduleNotification(@NonNull Context context, @NonNull Task task, boolean triggerIfMissed) {
        scheduleNotificationFromTime(context, task, System.currentTimeMillis(), triggerIfMissed);
    }

    /**
     * Schedules the next future occurrence strictly after {@code afterOccurrenceMillis} (invoked by
     * {@link NotificationReceiver} once a recurring alarm fires).
     */
    public static void scheduleNextOccurrence(
            @NonNull Context context,
            @NonNull Task task,
            long afterOccurrenceMillis
    ) {
        long referenceTime = Math.max(System.currentTimeMillis(), normalizeToMinute(afterOccurrenceMillis));
        scheduleNotificationFromTime(context, task, referenceTime, false);
    }

    private static void scheduleNotificationFromTime(
            @NonNull Context context,
            @NonNull Task task,
            long referenceTime,
            boolean triggerIfMissed
    ) {
        long now = System.currentTimeMillis();

        Log.d(TAG, "=== scheduleNotification START ==="
                + " ID=" + task.getId()
                + ", title=[" + task.getTitle() + "]"
                + ", taskDateTime=" + formatLogTime(task.getDateTime())
                + ", referenceTime=" + formatLogTime(referenceTime)
                + ", completed=" + task.isCompleted()
                + ", deleted=" + task.isDeleted()
                + ", recurrence=" + task.getRecurrenceType()
                + ", reminderType=" + task.getReminderType()
                + ", reminderInterval=" + task.getReminderInterval() + " " + task.getReminderUnit()
                + ", triggerIfMissed=" + triggerIfMissed);

        // Cancel existing alarms for this task before scheduling fresh ones
        cancelNotification(context, task);

        if (task.isDeleted() || task.isCompleted()) {
            Log.d(TAG, "Skipped scheduling for [" + task.getTitle() + "] - task is deleted or completed");
            return;
        }

        if (!TaskConstants.hasReminder(task.getReminderType())) {
            Log.d(TAG, "Skipped scheduling for [" + task.getTitle() + "] - no reminder (reminderType=" + task.getReminderType() + ")");
            return;
        }

        long nextOccurrence = RecurrenceUtils.getNextOccurrence(task, referenceTime);
        Log.d(TAG, "Calculated nextOccurrence for [" + task.getTitle() + "]: "
                + (nextOccurrence != -1 ? formatLogTime(nextOccurrence) : "NONE (-1)"));

        if (nextOccurrence != -1) {
            scheduleAlarm(context, task, nextOccurrence, nextOccurrence, getMainNotificationId(task.getId()), false);
        } else if (triggerIfMissed) {
            long taskTime = task.getDateTime();
            boolean isOneTime = !TaskConstants.isRecurring(task.getRecurrenceType());
            if (isOneTime
                    && taskTime <= now
                    && taskTime > (now - MISSED_GRACE_PERIOD_MS)
                    && !wasNotificationDelivered(context, task.getId(), taskTime)) {
                Log.d(TAG, "One-time missed task within 24h grace period - triggering immediately");
                triggerImmediateNotification(context, task);
            } else {
                Log.d(TAG, "No future occurrence, outside grace period, or already notified for [" + task.getTitle() + "]");
            }
        } else {
            Log.d(TAG, "No future occurrence for [" + task.getTitle() + "]");
        }

        // Schedule optional earlier reminder if strictly before nextOccurrence and still in the future
        if (nextOccurrence != -1) {
            long reminderTime = calculateReminderTimeForOccurrence(task, nextOccurrence);
            Log.d(TAG, "Calculated early reminder (reminderTime): "
                    + (reminderTime != -1 ? formatLogTime(reminderTime) : "NONE (-1)"));
            if (reminderTime != -1 && reminderTime < nextOccurrence) {
                if (reminderTime > now) {
                    scheduleAlarm(context, task, reminderTime, nextOccurrence, getEarlyNotificationId(task.getId()), true);
                } else {
                    Log.w(TAG, "Early reminder for [" + task.getTitle() + "] falls in the past ("
                            + formatLogTime(reminderTime) + " <= " + formatLogTime(now) + ") - skipped!");
                }
            }
        }
    }

    public static void markNotificationDelivered(@NonNull Context context, int taskId, long occurrenceTime) {
        if (taskId <= 0 || occurrenceTime <= 0) return;
        markNotificationDelivered(
                context.getApplicationContext().getSharedPreferences(DELIVERY_PREFS_NAME, Context.MODE_PRIVATE),
                taskId,
                occurrenceTime
        );
    }

    @VisibleForTesting
    static void markNotificationDelivered(
            @NonNull android.content.SharedPreferences prefs,
            int taskId,
            long occurrenceTime
    ) {
        if (taskId <= 0 || occurrenceTime <= 0) return;
        prefs.edit()
                .putLong(KEY_NOTIFIED_PREFIX + taskId, normalizeToMinute(occurrenceTime))
                .apply();
    }

    public static boolean wasNotificationDelivered(@NonNull Context context, int taskId, long occurrenceTime) {
        if (taskId <= 0 || occurrenceTime <= 0) return false;
        return wasNotificationDelivered(
                context.getApplicationContext().getSharedPreferences(DELIVERY_PREFS_NAME, Context.MODE_PRIVATE),
                taskId,
                occurrenceTime
        );
    }

    @VisibleForTesting
    static boolean wasNotificationDelivered(
            @NonNull android.content.SharedPreferences prefs,
            int taskId,
            long occurrenceTime
    ) {
        if (taskId <= 0 || occurrenceTime <= 0) return false;
        long deliveredTime = prefs.getLong(KEY_NOTIFIED_PREFIX + taskId, -1L);
        return deliveredTime == normalizeToMinute(occurrenceTime);
    }

    @VisibleForTesting
    static long normalizeToMinute(long timeMillis) {
        return Instant.ofEpochMilli(timeMillis).truncatedTo(ChronoUnit.MINUTES).toEpochMilli();
    }

    @NonNull
    private static String formatLogTime(long millis) {
        return LOG_TIME_FORMAT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    private static void triggerImmediateNotification(@NonNull Context context, @NonNull Task task) {
        Intent intent = new Intent(context, NotificationReceiver.class);
        intent.putExtra("task_title", task.getTitle());
        intent.putExtra("task_desc", task.getDescription());
        intent.putExtra("task_id", task.getId());
        intent.putExtra("task_time", task.getDateTime());
        intent.putExtra("is_early_reminder", false);
        context.sendBroadcast(intent);
        Log.d(TAG, "Sent immediate notification for overdue task: " + task.getTitle());
    }

    private static void scheduleAlarm(
            @NonNull Context context,
            @NonNull Task task,
            long triggerTime,
            long occurrenceTime,
            int requestCode,
            boolean isEarlyReminder
    ) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            Log.e(TAG, "AlarmManager is null!");
            return;
        }

        long finalTriggerTime = normalizeToMinute(triggerTime);
        String formattedTime = formatLogTime(finalTriggerTime);
        long now = System.currentTimeMillis();

        if (finalTriggerTime <= now) {
            Log.w(TAG, "Did not schedule alarm [" + task.getTitle() + "] (early=" + isEarlyReminder
                    + ") - after zeroing seconds time is in the past: "
                    + formattedTime + " <= now(" + formatLogTime(now) + ")");
            return;
        }

        boolean canExact = alarmManager.canScheduleExactAlarms();
        AlarmSchedulingMode schedulingMode = resolveSchedulingMode(canExact);
        Log.d(TAG, "Scheduling alarm [" + task.getTitle() + "] (ID=" + task.getId() + ", reqCode=" + requestCode
                + ", early=" + isEarlyReminder + ", mode=" + schedulingMode + ") for: " + formattedTime);

        Intent intent = new Intent(context, NotificationReceiver.class);
        intent.putExtra("task_title", task.getTitle());
        intent.putExtra("task_desc", task.getDescription());
        intent.putExtra("task_id", task.getId());
        intent.putExtra("task_time", occurrenceTime);
        intent.putExtra("is_early_reminder", isEarlyReminder);

        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        if (schedulingMode == AlarmSchedulingMode.EXACT) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        finalTriggerTime,
                        pendingIntent
                );
                Log.d(TAG, "SUCCESS setExactAndAllowWhileIdle: [" + task.getTitle() + "] for " + formattedTime
                        + " (in " + ((finalTriggerTime - now) / 1000) + " s, reqCode: " + requestCode + ")");
            } catch (SecurityException e) {
                Log.w(TAG, "Exact alarm permission revoked concurrently, using inexact fallback: "
                        + e.getMessage());
                alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        finalTriggerTime,
                        pendingIntent
                );
                Log.d(TAG, "Used fallback setAndAllowWhileIdle for [" + task.getTitle() + "] for "
                        + formattedTime);
            }
        } else {
            Log.w(TAG, "SCHEDULE_EXACT_ALARM not granted; scheduling inexact fallback for ["
                    + task.getTitle() + "] at " + formattedTime);
            alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    finalTriggerTime,
                    pendingIntent
            );
            Log.d(TAG, "Used inexact setAndAllowWhileIdle for [" + task.getTitle() + "] for " + formattedTime);
        }
    }

    /**
     * Cancels both main and early {@link PendingIntent} alarms registered for {@code task}.
     */
    public static void cancelNotification(@NonNull Context context, @NonNull Task task) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        Intent intent = new Intent(context, NotificationReceiver.class);

        PendingIntent pi1 = PendingIntent.getBroadcast(
                context,
                getMainNotificationId(task.getId()),
                intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
        );
        if (pi1 != null) alarmManager.cancel(pi1);

        PendingIntent pi2 = PendingIntent.getBroadcast(
                context,
                getEarlyNotificationId(task.getId()),
                intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
        );
        if (pi2 != null) alarmManager.cancel(pi2);
    }

    /**
     * Computes the early reminder trigger timestamp in epoch milliseconds for a given occurrence,
     * or returns {@code -1L} if no early offset applies.
     */
    public static long calculateReminderTimeForOccurrence(@Nullable Task task, long occurrenceTime) {
        return calculateReminderTimeForOccurrence(task, occurrenceTime, ZoneId.systemDefault());
    }

    @VisibleForTesting
    static long calculateReminderTimeForOccurrence(
            @Nullable Task task,
            long occurrenceTime,
            @NonNull ZoneId zoneId
    ) {
        if (task == null || !TaskConstants.hasReminder(task.getReminderType())) {
            return -1L;
        }

        ZonedDateTime occurrence = Instant.ofEpochMilli(occurrenceTime).atZone(zoneId);
        ZonedDateTime reminderZdt = switch (task.getReminderType()) {
            case TaskConstants.REMINDER_5M_BEFORE -> occurrence.minusMinutes(5);
            case TaskConstants.REMINDER_10M_BEFORE -> occurrence.minusMinutes(10);
            case TaskConstants.REMINDER_15M_BEFORE -> occurrence.minusMinutes(15);
            case TaskConstants.REMINDER_30M_BEFORE -> occurrence.minusMinutes(30);
            case TaskConstants.REMINDER_1H_BEFORE -> occurrence.minusHours(1);
            case TaskConstants.REMINDER_DAY_BEFORE -> occurrence.minusDays(1);
            case TaskConstants.REMINDER_WEEK_BEFORE -> occurrence.minusWeeks(1);
            case TaskConstants.REMINDER_CUSTOM -> calculateCustomReminderZonedDateTime(
                    occurrence, task.getReminderInterval(), task.getReminderUnit()
            );
            default -> null;
        };
        return reminderZdt != null ? reminderZdt.toInstant().toEpochMilli() : -1L;
    }

    @Nullable
    private static ZonedDateTime calculateCustomReminderZonedDateTime(
            @NonNull ZonedDateTime occurrence,
            int interval,
            @Nullable String unit
    ) {
        if (interval <= 0) {
            return null;
        }
        String normalizedUnit = TaskConstants.normalizeReminderUnit(unit);
        return switch (normalizedUnit) {
            case TaskConstants.UNIT_MINUTES -> occurrence.minusMinutes(interval);
            case TaskConstants.UNIT_HOURS -> occurrence.minusHours(interval);
            case TaskConstants.UNIT_WEEKS -> occurrence.minusWeeks(interval);
            default -> occurrence.minusDays(interval);
        };
    }
}
