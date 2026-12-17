package app.mtkacz.reminder.sync;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import androidx.work.NetworkType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.util.PreferencesManager;

class SyncSchedulerTest {

    @ParameterizedTest(name = "mode={0}, email={1}, autoSync={2} -> manual={3}, autoOrPeriodic={4}")
    @CsvSource(nullValues = "NULL", value = {
            "LOCAL_ONLY, NULL, true, false, false",
            "LOCAL_ONLY, user@example.com, true, false, false",
            "GOOGLE_DRIVE, NULL, true, false, false",
            "GOOGLE_DRIVE, '', true, false, false",
            "GOOGLE_DRIVE, user@example.com, false, true, false",
            "GOOGLE_DRIVE, user@example.com, true, true, true"
    })
    void schedulingPredicates_honorDriveModeAccountPresenceAndAutoSyncToggle(
            String syncMode,
            String email,
            boolean autoSyncEnabled,
            boolean expectedManual,
            boolean expectedAutoOrPeriodic
    ) {
        PreferencesManager prefs = new PreferencesManager(
                new InMemorySharedPreferences(),
                new InMemorySharedPreferences()
        );
        prefs.setSyncMode(syncMode);
        prefs.setGoogleAccountEmail(email);
        prefs.setAutoSyncEnabled(autoSyncEnabled);

        assertAll(
                () -> assertEquals(expectedManual, SyncScheduler.shouldRunManualSync(prefs)),
                () -> assertEquals(expectedAutoOrPeriodic, SyncScheduler.shouldRunAutoOrPeriodicSync(prefs))
        );
    }

    @ParameterizedTest
    @CsvSource({
            "false, CONNECTED",
            "true, UNMETERED"
    })
    void resolveAutoSyncNetworkType_mapsWifiOnlyPreferenceToWorkManagerConstraint(
            boolean wifiOnly,
            NetworkType expectedNetworkType
    ) {
        PreferencesManager prefs = new PreferencesManager(
                new InMemorySharedPreferences(),
                new InMemorySharedPreferences()
        );
        prefs.setSyncWifiOnly(wifiOnly);

        assertEquals(expectedNetworkType, SyncScheduler.resolveAutoSyncNetworkType(prefs));
    }

    @Test
    void nullContextGuards_doNotThrowOnAnyEntryPoint() {
        assertAll(
                () -> assertDoesNotThrow(() -> SyncScheduler.scheduleImmediateSync(null)),
                () -> assertDoesNotThrow(() -> SyncScheduler.scheduleDebouncedSync(null)),
                () -> assertDoesNotThrow(() -> SyncScheduler.updatePeriodicSync(null)),
                () -> assertDoesNotThrow(() -> SyncScheduler.cancelAllSync(null))
        );
    }
}
