package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;

class PreferencesManagerTest {

    @Nested
    class LegacyMigrationTests {

        @ParameterizedTest(name = "syncMode={0}, email={1}, seenOnboarding={2}, autoSync={3}, wifiOnly={4}, authReq={5}")
        @CsvSource(nullValues = "NULL", value = {
                "GOOGLE_DRIVE, user@example.com, true, true, false, false, file-123, rev-9, NULL, 1750000000000",
                "GOOGLE_DRIVE, work@example.com, true, false, true, true, file-999, rev-1, 401 unauthorized, 1750000123456",
                "LOCAL_ONLY, NULL, true, true, false, false, NULL, NULL, NULL, 0"
        })
        void migrateLegacySyncPrefs_movesSyncKeysAndPreservesUiPrefs(
                String syncMode,
                String email,
                boolean seenOnboarding,
                boolean autoSync,
                boolean wifiOnly,
                boolean authRequired,
                String driveFileId,
                String headRevId,
                String lastError,
                long lastSyncTime
        ) {
            InMemorySharedPreferences appPrefs = new InMemorySharedPreferences();
            InMemorySharedPreferences syncPrefs = new InMemorySharedPreferences();

            // UI preferences stored in reminder_prefs
            appPrefs.edit()
                    .putInt("default_hour", 10)
                    .putInt("default_minute", 45)
                    .putInt("app_text_color", 0xFF336699)
                    .putString("app_theme_mode", ThemeHelper.THEME_DARK)
                    // Legacy sync keys previously mixed into reminder_prefs
                    .putBoolean("has_seen_sync_onboarding", seenOnboarding)
                    .putString("sync_mode", syncMode)
                    .putString("google_account_email", email)
                    .putBoolean("auto_sync_enabled", autoSync)
                    .putBoolean("sync_wifi_only", wifiOnly)
                    .putString("drive_file_id", driveFileId)
                    .putString("last_synced_head_revision_id", headRevId)
                    .putLong("last_sync_time", lastSyncTime)
                    .putString("last_sync_error", lastError)
                    .putBoolean("last_sync_auth_required", authRequired)
                    .apply();

            PreferencesManager manager = new PreferencesManager(appPrefs, syncPrefs);

            boolean expectedDriveMode = PreferencesManager.SYNC_MODE_GOOGLE_DRIVE.equals(syncMode)
                    && email != null && !email.isEmpty();

            assertAll(
                    // Migrated values read accurately via PreferencesManager
                    () -> assertEquals(syncMode, manager.getSyncMode()),
                    () -> assertEquals(email, manager.getGoogleAccountEmail()),
                    () -> assertEquals(seenOnboarding, manager.hasSeenSyncOnboarding()),
                    () -> assertEquals(autoSync, manager.isAutoSyncEnabled()),
                    () -> assertEquals(wifiOnly, manager.isSyncWifiOnly()),
                    () -> assertEquals(authRequired, manager.isLastSyncAuthRequired()),
                    () -> assertEquals(driveFileId, manager.getDriveFileId()),
                    () -> assertEquals(headRevId, manager.getLastSyncedHeadRevisionId()),
                    () -> assertEquals(lastError, manager.getLastSyncError()),
                    () -> assertEquals(lastSyncTime, manager.getLastSyncTime()),
                    () -> assertEquals(expectedDriveMode, manager.isGoogleDriveMode()),

                    // UI preferences remain untouched in appPrefs
                    () -> assertEquals(10, manager.getDefaultHour()),
                    () -> assertEquals(45, manager.getDefaultMinute()),
                    () -> assertEquals(0xFF336699, manager.getSavedAppTextColor(0)),
                    () -> assertEquals(ThemeHelper.THEME_DARK, manager.getThemeMode()),

                    // Legacy sync keys were removed from appPrefs
                    () -> assertFalse(appPrefs.contains("has_seen_sync_onboarding")),
                    () -> assertFalse(appPrefs.contains("sync_mode")),
                    () -> assertFalse(appPrefs.contains("google_account_email")),
                    () -> assertFalse(appPrefs.contains("auto_sync_enabled")),
                    () -> assertFalse(appPrefs.contains("sync_wifi_only")),
                    () -> assertFalse(appPrefs.contains("drive_file_id")),
                    () -> assertFalse(appPrefs.contains("last_synced_head_revision_id")),
                    () -> assertFalse(appPrefs.contains("last_sync_time")),
                    () -> assertFalse(appPrefs.contains("last_sync_error")),
                    () -> assertFalse(appPrefs.contains("last_sync_auth_required"))
            );
        }

        @Test
        void migrateLegacySyncPrefs_isIdempotentAndDoesNotOverwriteExistingSyncValues() {
            InMemorySharedPreferences appPrefs = new InMemorySharedPreferences();
            InMemorySharedPreferences syncPrefs = new InMemorySharedPreferences();

            appPrefs.edit()
                    .putString("sync_mode", PreferencesManager.SYNC_MODE_LOCAL_ONLY)
                    .putString("google_account_email", "old@example.com")
                    .apply();

            syncPrefs.edit()
                    .putString("sync_mode", PreferencesManager.SYNC_MODE_GOOGLE_DRIVE)
                    .putString("google_account_email", "new@example.com")
                    .apply();

            PreferencesManager first = new PreferencesManager(appPrefs, syncPrefs);
            assertAll(
                    () -> assertEquals(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE, first.getSyncMode()),
                    () -> assertEquals("new@example.com", first.getGoogleAccountEmail()),
                    () -> assertFalse(appPrefs.contains("sync_mode")),
                    () -> assertFalse(appPrefs.contains("google_account_email"))
            );

            // Second instantiation must not regress if appPrefs somehow retains unrelated keys
            appPrefs.edit().putString("google_account_email", "stale@example.com").apply();
            PreferencesManager second = new PreferencesManager(appPrefs, syncPrefs);
            assertEquals("new@example.com", second.getGoogleAccountEmail());
        }
    }

    @Nested
    class AutoBackupRestoreSimulationTests {

        @Test
        void restoredUiPrefsWithoutExcludedSyncPrefs_startsSafelyInLocalOnlyMode() {
            InMemorySharedPreferences restoredAppPrefs = new InMemorySharedPreferences();
            // Simulate device restore: reminder_prefs restored, reminder_sync_state excluded
            restoredAppPrefs.edit()
                    .putInt("default_hour", 9)
                    .putInt("default_minute", 30)
                    .putInt("app_text_color", 0xFF00897B)
                    .putString("app_theme_mode", ThemeHelper.THEME_DARK)
                    .apply();
            InMemorySharedPreferences freshSyncPrefs = new InMemorySharedPreferences();

            PreferencesManager manager = new PreferencesManager(restoredAppPrefs, freshSyncPrefs);

            assertAll(
                    () -> assertEquals(PreferencesManager.SYNC_MODE_LOCAL_ONLY, manager.getSyncMode()),
                    () -> assertFalse(manager.isGoogleDriveMode()),
                    () -> assertFalse(manager.hasSeenSyncOnboarding()),
                    () -> assertFalse(manager.hasSeenExactAlarmStartupPrompt()),
                    () -> assertFalse(manager.hasSeenExactAlarmFirstAlertPrompt()),
                    () -> assertNull(manager.getGoogleAccountEmail()),
                    () -> assertNull(manager.getDriveFileId()),
                    () -> assertEquals(0L, manager.getLastSyncTime()),
                    // Restored UI settings intact
                    () -> assertEquals(9, manager.getDefaultHour()),
                    () -> assertEquals(30, manager.getDefaultMinute()),
                    () -> assertEquals(0xFF00897B, manager.getSavedAppTextColor(0)),
                    () -> assertEquals(ThemeHelper.THEME_DARK, manager.getThemeMode())
            );
        }
    }

    @Nested
    class SeparationAndCompatibilityTests {

        @Test
        void writingSyncSettings_neverPollutesUiPrefs() {
            InMemorySharedPreferences appPrefs = new InMemorySharedPreferences();
            InMemorySharedPreferences syncPrefs = new InMemorySharedPreferences();
            PreferencesManager manager = new PreferencesManager(appPrefs, syncPrefs);

            manager.setDefaultTime(7, 15);
            manager.setHasSeenSyncOnboarding(true);
            manager.setHasSeenExactAlarmStartupPrompt(true);
            manager.setHasSeenExactAlarmFirstAlertPrompt(true);
            manager.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            manager.setGoogleAccountEmail("sync@example.com");
            manager.setAutoSyncEnabled(false);
            manager.setSyncWifiOnly(true);
            manager.setDriveFileId("drive-1");
            manager.setLastSyncedHeadRevisionId("rev-5");
            manager.setLastSyncTime(123456L);
            manager.setLastSyncError("network");
            manager.setLastSyncAuthRequired(true);

            assertAll(
                    () -> assertEquals(7, manager.getDefaultHour()),
                    () -> assertEquals(15, manager.getDefaultMinute()),
                    () -> assertFalse(appPrefs.contains("sync_mode")),
                    () -> assertFalse(appPrefs.contains("google_account_email")),
                    () -> assertFalse(appPrefs.contains("drive_file_id")),
                    () -> assertFalse(appPrefs.contains("last_sync_time")),
                    () -> assertFalse(appPrefs.contains("has_seen_exact_alarm_startup_prompt")),
                    () -> assertFalse(appPrefs.contains("has_seen_exact_alarm_first_alert_prompt")),
                    () -> assertTrue(syncPrefs.contains("google_account_email")),
                    () -> assertTrue(manager.hasSeenExactAlarmStartupPrompt()),
                    () -> assertTrue(manager.hasSeenExactAlarmFirstAlertPrompt()),
                    () -> assertTrue(manager.isGoogleDriveMode())
            );

            manager.clearGoogleSyncState();

            assertAll(
                    () -> assertFalse(manager.isGoogleDriveMode()),
                    () -> assertEquals(PreferencesManager.SYNC_MODE_LOCAL_ONLY, manager.getSyncMode()),
                    () -> assertNull(manager.getGoogleAccountEmail()),
                    () -> assertTrue(manager.hasSeenExactAlarmStartupPrompt()),
                    () -> assertTrue(manager.hasSeenExactAlarmFirstAlertPrompt()),
                    () -> assertEquals(7, manager.getDefaultHour()),
                    () -> assertEquals(15, manager.getDefaultMinute())
            );
        }

        @Test
        void singlePrefsConstructor_remainsBackwardCompatibleForExistingTests() {
            InMemorySharedPreferences singlePrefs = new InMemorySharedPreferences();
            PreferencesManager manager = new PreferencesManager(singlePrefs);

            manager.setDefaultTime(11, 20);
            manager.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            manager.setGoogleAccountEmail("single@example.com");

            assertAll(
                    () -> assertEquals(11, manager.getDefaultHour()),
                    () -> assertEquals(20, manager.getDefaultMinute()),
                    () -> assertTrue(manager.isGoogleDriveMode()),
                    () -> assertEquals("single@example.com", manager.getGoogleAccountEmail())
            );
        }
    }
}
