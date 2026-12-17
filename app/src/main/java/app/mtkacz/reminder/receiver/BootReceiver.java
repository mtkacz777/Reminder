package app.mtkacz.reminder.receiver;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.app.NotificationCompat;

import java.util.List;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.ui.MainActivity;
import app.mtkacz.reminder.util.AlarmHelper;

/**
 * System {@link BroadcastReceiver} restoring task alarms after device reboot
 * ({@link Intent#ACTION_BOOT_COMPLETED}) or upgrading inexact alarms when the user grants exact
 * alarm permission ({@link AlarmManager#ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED}).
 *
 * <p>After reboot, surfaces missed one-time reminders from the preceding 24-hour grace period
 * (individually up to {@link #MAX_MISSED_NOTIFICATIONS}, or as a single grouped summary notification
 * when more were missed) and reschedules all remaining upcoming alarms via {@link AlarmHelper}.
 */
public class BootReceiver extends BroadcastReceiver {

    @VisibleForTesting
    static final int MAX_MISSED_NOTIFICATIONS = 5;
    @VisibleForTesting
    static final long MISSED_GRACE_PERIOD_MS = 24 * 60 * 60 * 1000L;

    @VisibleForTesting
    enum BroadcastAction {
        BOOT_COMPLETED,
        EXACT_ALARM_PERMISSION_GRANTED,
        IGNORE
    }

    @VisibleForTesting
    @NonNull
    static BroadcastAction resolveBroadcastAction(
            @Nullable String action,
            boolean canScheduleExactAlarms
    ) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            return BroadcastAction.BOOT_COMPLETED;
        }
        if (AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(action)) {
            return canScheduleExactAlarms
                    ? BroadcastAction.EXACT_ALARM_PERMISSION_GRANTED
                    : BroadcastAction.IGNORE;
        }
        return BroadcastAction.IGNORE;
    }

    @VisibleForTesting
    static boolean isMissedOneTimeWithinGracePeriod(
            @NonNull Task task,
            long currentTime,
            boolean alreadyDelivered
    ) {
        if (task.isDeleted() || task.isCompleted() || alreadyDelivered) {
            return false;
        }
        boolean hasReminder = task.getReminderType() != null && !"NONE".equals(task.getReminderType());
        boolean isOneTime = task.getRecurrenceType() == null || "NONE".equals(task.getRecurrenceType());
        return hasReminder
                && isOneTime
                && task.getDateTime() < currentTime
                && task.getDateTime() > (currentTime - MISSED_GRACE_PERIOD_MS);
    }

    @VisibleForTesting
    static boolean shouldShowMissedSummary(int missedCount) {
        return missedCount > MAX_MISSED_NOTIFICATIONS;
    }

    @VisibleForTesting
    static boolean shouldScheduleTaskAfterBoot(
            @NonNull Task task,
            long currentTime,
            boolean summaryShown
    ) {
        if (task.isDeleted() || task.isCompleted()) {
            return false;
        }
        if (!summaryShown) {
            return true;
        }
        boolean isRecurring = task.getRecurrenceType() != null && !"NONE".equals(task.getRecurrenceType());
        return isRecurring || task.getDateTime() >= currentTime;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        BroadcastAction broadcastAction = resolveBroadcastAction(
                intent.getAction(),
                AlarmHelper.canScheduleExactAlarms(appContext)
        );
        if (broadcastAction == BroadcastAction.BOOT_COMPLETED) {
            final PendingResult pendingResult = goAsync();
            AppDatabase.databaseExecutor.execute(() -> {
                try {
                    List<Task> tasks = AppDatabase.getInstance(appContext).taskDao().getAllTasks();
                    long currentTime = System.currentTimeMillis();

                    int missedCount = 0;
                    for (Task task : tasks) {
                        boolean delivered = AlarmHelper.wasNotificationDelivered(
                                appContext,
                                task.getId(),
                                task.getDateTime()
                        );
                        if (isMissedOneTimeWithinGracePeriod(task, currentTime, delivered)) {
                            missedCount++;
                        }
                    }

                    boolean showSummary = shouldShowMissedSummary(missedCount);
                    if (showSummary) {
                        showSummaryNotification(appContext, missedCount);
                    }

                    for (Task task : tasks) {
                        if (shouldScheduleTaskAfterBoot(task, currentTime, showSummary)) {
                            AlarmHelper.scheduleNotification(appContext, task, !showSummary);
                        }
                    }
                } finally {
                    pendingResult.finish();
                }
            });
        } else if (broadcastAction == BroadcastAction.EXACT_ALARM_PERMISSION_GRANTED) {
            final PendingResult pendingResult = goAsync();
            AppDatabase.databaseExecutor.execute(() -> {
                try {
                    AlarmHelper.rescheduleAllSync(appContext);
                } finally {
                    pendingResult.finish();
                }
            });
        }
    }

    private void showSummaryNotification(@NonNull Context context, int count) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }

        AlarmHelper.ensureNotificationChannel(context);

        Intent intentMain = new Intent(context, MainActivity.class);
        intentMain.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                AlarmHelper.SUMMARY_NOTIFICATION_ID,
                intentMain,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, AlarmHelper.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.missed_reminders_title))
                .setContentText(context.getResources().getQuantityString(
                        R.plurals.missed_reminders_text, count, count))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true);

        nm.notify(AlarmHelper.SUMMARY_NOTIFICATION_ID, builder.build());
    }
}
