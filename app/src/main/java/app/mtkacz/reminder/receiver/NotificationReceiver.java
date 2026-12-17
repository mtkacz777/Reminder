package app.mtkacz.reminder.receiver;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.app.NotificationCompat;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.ui.TaskViewActivity;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.RecurrenceUtils;

/**
 * {@link BroadcastReceiver} triggered by {@link android.app.AlarmManager} when a scheduled main task
 * due time or early reminder arrives.
 *
 * <p>Loads the latest task state on {@link AppDatabase#databaseExecutor}, suppresses notifications
 * for deleted or already-completed tasks/occurrences, posts a high-priority Material notification
 * opening {@link TaskViewActivity}, records delivery in {@link AlarmHelper}, and schedules the next
 * future occurrence for recurring tasks.
 */
public class NotificationReceiver extends BroadcastReceiver {

    public static final String CHANNEL_ID = AlarmHelper.CHANNEL_ID;
    private static final String TAG = "NotificationReceiver";
    private static final DateTimeFormatter LOG_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);

    @VisibleForTesting
    record AlarmAction(
            boolean cancelStaleAlarms,
            boolean showNotification,
            boolean markDelivered,
            boolean scheduleNextOccurrence,
            long effectiveTaskTime,
            int notificationId
    ) {
    }

    @VisibleForTesting
    @NonNull
    static AlarmAction evaluateAlarmAction(
            @Nullable Task task,
            int intentTaskId,
            long intentTaskTime,
            boolean isEarly
    ) {
        int resolvedTaskId = task != null && task.getId() > 0 ? task.getId() : intentTaskId;
        int notificationId = isEarly
                ? AlarmHelper.getEarlyNotificationId(resolvedTaskId)
                : AlarmHelper.getMainNotificationId(resolvedTaskId);

        if (task == null) {
            return new AlarmAction(false, false, false, false, intentTaskTime, notificationId);
        }

        if (task.isDeleted() || task.isCompleted()) {
            return new AlarmAction(true, false, false, false, intentTaskTime, notificationId);
        }

        if (task.getReminderType() == null || "NONE".equals(task.getReminderType())) {
            return new AlarmAction(false, false, false, false, intentTaskTime, notificationId);
        }

        long effectiveTaskTime = intentTaskTime > 0 ? intentTaskTime : task.getDateTime();
        boolean isRecurring = task.getRecurrenceType() != null && !"NONE".equals(task.getRecurrenceType());
        boolean completed = RecurrenceUtils.isOccurrenceCompleted(task, effectiveTaskTime);

        if (completed) {
            return new AlarmAction(
                    false,
                    false,
                    false,
                    isRecurring,
                    effectiveTaskTime,
                    notificationId
            );
        }

        return new AlarmAction(
                false,
                true,
                !isEarly,
                !isEarly && isRecurring,
                effectiveTaskTime,
                notificationId
        );
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final PendingResult pendingResult = goAsync();
        final Context appContext = context.getApplicationContext();
        final String title = intent.getStringExtra("task_title");
        final String desc = intent.getStringExtra("task_desc");
        final int taskId = intent.getIntExtra("task_id", 0);
        final long taskTime = intent.getLongExtra("task_time", 0);
        final boolean isEarly = intent.getBooleanExtra("is_early_reminder", false);

        ZoneId zoneId = ZoneId.systemDefault();
        Log.d(TAG, "=== onReceive ALARM RECEIVED ==="
                + " ID=" + taskId
                + ", title=[" + title + "]"
                + ", taskTime=" + (taskTime > 0
                        ? LOG_TIME_FORMAT.format(Instant.ofEpochMilli(taskTime).atZone(zoneId))
                        : "0")
                + ", isEarly=" + isEarly
                + ", now=" + LOG_TIME_FORMAT.format(Instant.now().atZone(zoneId)));

        AppDatabase.databaseExecutor.execute(() -> {
            try {
                Task task = AppDatabase.getInstance(appContext).taskDao().getTaskById(taskId);
                AlarmAction action = evaluateAlarmAction(task, taskId, taskTime, isEarly);

                if (task == null) {
                    Log.w(TAG, "Task not found in database for ID=" + taskId + ", skipping notification.");
                    return;
                }

                if (action.cancelStaleAlarms()) {
                    Log.w(TAG, "Task inactive in database for ID=" + taskId + ", cancelling stale alarms.");
                    AlarmHelper.cancelNotification(appContext, task);
                    return;
                }

                if (action.showNotification()) {
                    String displayTitleSource = task.getTitle() != null ? task.getTitle() : title;
                    String displayDescSource = task.getDescription() != null ? task.getDescription() : desc;
                    showNotification(
                            appContext,
                            displayTitleSource,
                            displayDescSource,
                            taskId,
                            action.effectiveTaskTime(),
                            isEarly,
                            action.notificationId()
                    );
                } else {
                    Log.d(TAG, "Skipping notification display for [" + task.getTitle() + "] (ID=" + taskId + ")");
                }

                if (action.markDelivered()) {
                    AlarmHelper.markNotificationDelivered(appContext, taskId, action.effectiveTaskTime());
                }

                if (action.scheduleNextOccurrence()) {
                    Log.d(TAG, "Scheduling next occurrence for recurring task ID=" + taskId);
                    AlarmHelper.scheduleNextOccurrence(appContext, task, action.effectiveTaskTime());
                }
            } catch (Exception e) {
                Log.e(TAG, "Error in onReceive: " + e.getMessage(), e);
            } finally {
                pendingResult.finish();
            }
        });
    }

    private void showNotification(
            @NonNull Context context,
            @Nullable String title,
            @Nullable String desc,
            int taskId,
            long occurrenceDate,
            boolean isEarly,
            int notificationId
    ) {
        String safeTitle = title != null ? title : "";
        String displayTitle = isEarly
                ? context.getString(R.string.notification_early_reminder_prefix, safeTitle)
                : safeTitle;

        AlarmHelper.ensureNotificationChannel(context);

        Intent intentTask = new Intent(context, TaskViewActivity.class);
        intentTask.putExtra("task_id", taskId);
        if (occurrenceDate > 0) {
            intentTask.putExtra("occurrence_date", occurrenceDate);
        }
        intentTask.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                intentTask,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(displayTitle)
                .setContentText(desc)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true);

        NotificationManager notificationManager = context.getSystemService(NotificationManager.class);
        if (notificationManager != null) {
            boolean notificationsEnabled = notificationManager.areNotificationsEnabled();
            Log.d(TAG, "Calling notificationManager.notify() for: [" + displayTitle
                    + "] (notificationId=" + notificationId + ", taskId=" + taskId
                    + ", areNotificationsEnabled=" + notificationsEnabled + ")");
            notificationManager.notify(notificationId, builder.build());
        } else {
            Log.e(TAG, "NotificationManager is null!");
        }
    }
}
