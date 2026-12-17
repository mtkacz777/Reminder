package app.mtkacz.reminder.sync;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.io.IOException;

import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Background {@link Worker} executing {@link SyncEngine#synchronize()} under {@link androidx.work.WorkManager}.
 *
 * <p>Maps transient {@link IOException} errors to {@link Result#retry()} up to
 * {@link #MAX_RETRY_ATTEMPTS} attempts with exponential backoff, while recording fatal or
 * re-authentication errors ({@link AuthRequiredException}) in {@link PreferencesManager}.
 */
public class SyncWorker extends Worker {

    private static final String TAG = "SyncWorker";

    @VisibleForTesting
    static final int MAX_RETRY_ATTEMPTS = 4;

    @VisibleForTesting
    @FunctionalInterface
    interface SyncAction {
        void run() throws AuthRequiredException, IOException;
    }

    public SyncWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context appContext = getApplicationContext();
        PreferencesManager prefs = new PreferencesManager(appContext);
        return executeSyncWork(
                prefs,
                () -> new SyncEngine(appContext).synchronize(),
                getRunAttemptCount()
        );
    }

    @VisibleForTesting
    @NonNull
    static Result executeSyncWork(
            @NonNull PreferencesManager prefs,
            @NonNull SyncAction syncAction,
            int runAttemptCount
    ) {
        if (!prefs.isGoogleDriveMode()) {
            return Result.success();
        }

        try {
            syncAction.run();
            return Result.success();
        } catch (AuthRequiredException e) {
            Log.w(TAG, "Sync requires re-authentication: " + e.getMessage());
            prefs.setLastSyncError(e.getMessage());
            prefs.setLastSyncAuthRequired(true);
            return Result.failure();
        } catch (IOException e) {
            Log.w(TAG, "Sync network/IO error (attempt " + runAttemptCount + "): " + e.getMessage());
            prefs.setLastSyncError(e.getMessage());
            prefs.setLastSyncAuthRequired(false);
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                return Result.retry();
            }
            return Result.failure();
        } catch (Exception e) {
            Log.e(TAG, "Unexpected sync error", e);
            prefs.setLastSyncError(e.getMessage());
            prefs.setLastSyncAuthRequired(false);
            return Result.failure();
        }
    }
}
