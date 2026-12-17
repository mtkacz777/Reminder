package app.mtkacz.reminder.sync;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.work.ListenableWorker.Result;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.util.PreferencesManager;

class SyncWorkerTest {

    private PreferencesManager prefs;

    @BeforeEach
    void setUp() {
        prefs = new PreferencesManager(new InMemorySharedPreferences(), new InMemorySharedPreferences());
    }

    private void enableGoogleDriveMode() {
        prefs.setGoogleAccountEmail("user@example.com");
        prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
    }

    @Test
    void executeSyncWork_inLocalOnlyModeSkipsSyncActionAndReturnsSuccess() {
        AtomicBoolean invoked = new AtomicBoolean(false);

        Result result = SyncWorker.executeSyncWork(prefs, () -> invoked.set(true), 0);

        assertAll(
                () -> assertEquals(Result.success(), result),
                () -> assertFalse(invoked.get())
        );
    }

    @Test
    void executeSyncWork_onSuccessfulSyncReturnsSuccessWithoutRecordingErrors() {
        enableGoogleDriveMode();
        AtomicBoolean invoked = new AtomicBoolean(false);

        Result result = SyncWorker.executeSyncWork(prefs, () -> invoked.set(true), 0);

        assertAll(
                () -> assertEquals(Result.success(), result),
                () -> assertTrue(invoked.get()),
                () -> assertNull(prefs.getLastSyncError()),
                () -> assertFalse(prefs.isLastSyncAuthRequired())
        );
    }

    @Test
    void executeSyncWork_onAuthRequiredExceptionMarksAuthRequiredAndFailsWithoutRetry() {
        enableGoogleDriveMode();

        Result result = SyncWorker.executeSyncWork(
                prefs,
                () -> {
                    throw new AuthRequiredException(401, "Token revoked");
                },
                0
        );

        assertAll(
                () -> assertEquals(Result.failure(), result),
                () -> assertEquals("Token revoked", prefs.getLastSyncError()),
                () -> assertTrue(prefs.isLastSyncAuthRequired())
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void executeSyncWork_onIoExceptionBelowMaxRetriesClearsAuthFlagAndRequestsRetry(int attempt) {
        enableGoogleDriveMode();
        prefs.setLastSyncAuthRequired(true);

        Result result = SyncWorker.executeSyncWork(
                prefs,
                () -> {
                    throw new IOException("Timeout on attempt " + attempt);
                },
                attempt
        );

        assertAll(
                () -> assertEquals(Result.retry(), result),
                () -> assertEquals("Timeout on attempt " + attempt, prefs.getLastSyncError()),
                () -> assertFalse(prefs.isLastSyncAuthRequired())
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 5, 10})
    void executeSyncWork_onIoExceptionAtOrAboveMaxRetriesReturnsTerminalFailure(int attempt) {
        enableGoogleDriveMode();

        Result result = SyncWorker.executeSyncWork(
                prefs,
                () -> {
                    throw new DriveSyncClient.TransientDriveException(503, "Service Unavailable");
                },
                attempt
        );

        assertAll(
                () -> assertEquals(Result.failure(), result),
                () -> assertEquals("Service Unavailable", prefs.getLastSyncError()),
                () -> assertFalse(prefs.isLastSyncAuthRequired())
        );
    }

    @Test
    void executeSyncWork_onUnexpectedRuntimeExceptionRecordsErrorAndFailsImmediately() {
        enableGoogleDriveMode();
        prefs.setLastSyncAuthRequired(true);

        Result result = SyncWorker.executeSyncWork(
                prefs,
                () -> {
                    throw new IllegalStateException("Corrupted state");
                },
                0
        );

        assertAll(
                () -> assertEquals(Result.failure(), result),
                () -> assertEquals("Corrupted state", prefs.getLastSyncError()),
                () -> assertFalse(prefs.isLastSyncAuthRequired())
        );
    }
}
