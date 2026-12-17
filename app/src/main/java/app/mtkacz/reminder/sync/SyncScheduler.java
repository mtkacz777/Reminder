package app.mtkacz.reminder.sync;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.OutOfQuotaPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Coordinates {@link WorkManager} scheduling for manual, debounced post-mutation, and periodic
 * background Google Drive synchronization via {@link SyncWorker}.
 *
 * <p>Respects user preferences in {@link PreferencesManager} ({@code GOOGLE_DRIVE} mode,
 * automatic sync toggle, and Wi-Fi-only network constraints).
 */
public class SyncScheduler {
    public static final String UNIQUE_MANUAL_SYNC = "reminder_manual_sync";
    public static final String UNIQUE_AUTO_SYNC = "reminder_auto_sync";
    public static final String UNIQUE_PERIODIC_SYNC = "reminder_periodic_sync";
    public static final String TAG_SYNC_WORK = "reminder_drive_sync";

    private static final long DEBOUNCE_DELAY_SECONDS = 8L;
    private static final long PERIODIC_INTERVAL_HOURS = 2L;

    @VisibleForTesting
    static boolean shouldRunManualSync(@NonNull PreferencesManager prefs) {
        return prefs.isGoogleDriveMode();
    }

    @VisibleForTesting
    static boolean shouldRunAutoOrPeriodicSync(@NonNull PreferencesManager prefs) {
        return prefs.isGoogleDriveMode() && prefs.isAutoSyncEnabled();
    }

    @VisibleForTesting
    @NonNull
    static NetworkType resolveAutoSyncNetworkType(@NonNull PreferencesManager prefs) {
        return prefs.isSyncWifiOnly() ? NetworkType.UNMETERED : NetworkType.CONNECTED;
    }

    /**
     * Enqueues an expedited one-time manual synchronization request when Google Drive mode is enabled,
     * requiring any active network connection regardless of the Wi-Fi-only auto-sync preference.
     */
    public static void scheduleImmediateSync(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        PreferencesManager prefs = new PreferencesManager(appContext);
        if (!shouldRunManualSync(prefs)) {
            return;
        }

        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SyncWorker.class)
                .setConstraints(constraints)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG_SYNC_WORK)
                .build();

        WorkManager.getInstance(appContext)
                .enqueueUniqueWork(UNIQUE_MANUAL_SYNC, ExistingWorkPolicy.KEEP, request);
    }

    /**
     * Schedules (or resets) a debounced automatic sync request after a local task mutation,
     * coalescing rapid edits within an 8-second window and honoring Wi-Fi-only constraints.
     */
    public static void scheduleDebouncedSync(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        PreferencesManager prefs = new PreferencesManager(appContext);
        if (!shouldRunAutoOrPeriodicSync(prefs)) {
            return;
        }

        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(resolveAutoSyncNetworkType(prefs))
                .build();

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SyncWorker.class)
                .setConstraints(constraints)
                .setInitialDelay(DEBOUNCE_DELAY_SECONDS, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG_SYNC_WORK)
                .build();

        WorkManager.getInstance(appContext)
                .enqueueUniqueWork(UNIQUE_AUTO_SYNC, ExistingWorkPolicy.REPLACE, request);
    }

    /**
     * Registers, updates, or cancels the 2-hour periodic background sync work based on current
     * Google Drive mode, auto-sync, and Wi-Fi-only preferences.
     */
    public static void updatePeriodicSync(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        PreferencesManager prefs = new PreferencesManager(appContext);
        WorkManager wm = WorkManager.getInstance(appContext);

        if (!shouldRunAutoOrPeriodicSync(prefs)) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_SYNC);
            return;
        }

        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(resolveAutoSyncNetworkType(prefs))
                .build();

        PeriodicWorkRequest periodicRequest = new PeriodicWorkRequest.Builder(
                SyncWorker.class,
                PERIODIC_INTERVAL_HOURS,
                TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG_SYNC_WORK)
                .build();

        wm.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_SYNC,
                ExistingPeriodicWorkPolicy.UPDATE,
                periodicRequest
        );
    }

    /**
     * Cancels all pending and active manual, debounced, and periodic sync {@link WorkManager} jobs
     * (invoked when disconnecting a Google account).
     */
    public static void cancelAllSync(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        WorkManager wm = WorkManager.getInstance(appContext);
        wm.cancelUniqueWork(UNIQUE_MANUAL_SYNC);
        wm.cancelUniqueWork(UNIQUE_AUTO_SYNC);
        wm.cancelUniqueWork(UNIQUE_PERIODIC_SYNC);
        wm.cancelAllWorkByTag(TAG_SYNC_WORK);
    }
}
