package app.mtkacz.reminder.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.ContextThemeWrapper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;

import app.mtkacz.reminder.R;

/**
 * Wrapper around {@link SharedPreferences} managing user appearance/default settings
 * ({@link #PREF_NAME}) and isolated Google Drive synchronization state ({@link #SYNC_PREF_NAME}).
 *
 * <p>Handles default task time, custom app accent color and Material 3 Dynamic Color contrast
 * resolution, 3-way theme mode, exact-alarm onboarding flags, and Google Drive sync metadata
 * (account email, remote {@code fileId}, {@code headRevisionId}, auto-sync/Wi-Fi flags, and last
 * sync timestamps/errors), including transparent one-time migration from legacy preference keys.
 */
public class PreferencesManager {
    public static final String PREF_NAME = "reminder_prefs";
    public static final String SYNC_PREF_NAME = "reminder_sync_state";
    private static final String KEY_SYNC_PREFS_MIGRATED = "sync_prefs_migrated_v1";

    private static final String KEY_DEFAULT_HOUR = "default_hour";
    private static final String KEY_DEFAULT_MINUTE = "default_minute";
    private static final String KEY_HEADER_TEXT_COLOR = "app_text_color";
    private static final String KEY_DYNAMIC_COLOR = "dynamic_color_enabled";
    private static final String KEY_THEME_MODE = "app_theme_mode";

    // Sync preferences
    public static final String SYNC_MODE_LOCAL_ONLY = "LOCAL_ONLY";
    public static final String SYNC_MODE_GOOGLE_DRIVE = "GOOGLE_DRIVE";

    private static final String KEY_SEEN_SYNC_ONBOARDING = "has_seen_sync_onboarding";
    private static final String KEY_SEEN_EXACT_ALARM_STARTUP_PROMPT = "has_seen_exact_alarm_startup_prompt";
    private static final String KEY_SEEN_EXACT_ALARM_FIRST_ALERT_PROMPT = "has_seen_exact_alarm_first_alert_prompt";
    private static final String KEY_SYNC_MODE = "sync_mode";
    private static final String KEY_GOOGLE_ACCOUNT_EMAIL = "google_account_email";
    private static final String KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled";
    private static final String KEY_SYNC_WIFI_ONLY = "sync_wifi_only";
    private static final String KEY_DRIVE_FILE_ID = "drive_file_id";
    private static final String KEY_LAST_SYNCED_HEAD_REVISION_ID = "last_synced_head_revision_id";
    private static final String KEY_LAST_SYNC_TIME = "last_sync_time";
    private static final String KEY_LAST_SYNC_ERROR = "last_sync_error";
    private static final String KEY_LAST_SYNC_AUTH_REQUIRED = "last_sync_auth_required";

    private static final String[] LEGACY_BOOLEAN_SYNC_KEYS = {
            KEY_SEEN_SYNC_ONBOARDING,
            KEY_AUTO_SYNC_ENABLED,
            KEY_SYNC_WIFI_ONLY,
            KEY_LAST_SYNC_AUTH_REQUIRED
    };

    private static final String[] LEGACY_STRING_SYNC_KEYS = {
            KEY_SYNC_MODE,
            KEY_GOOGLE_ACCOUNT_EMAIL,
            KEY_DRIVE_FILE_ID,
            KEY_LAST_SYNCED_HEAD_REVISION_ID,
            KEY_LAST_SYNC_ERROR
    };

    private final Context context;
    private final SharedPreferences prefs;
    private final SharedPreferences syncPrefs;

    public PreferencesManager(@Nullable Context context) {
        this.context = context;
        if (context != null) {
            this.prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            this.syncPrefs = context.getSharedPreferences(SYNC_PREF_NAME, Context.MODE_PRIVATE);
            migrateLegacySyncPrefsIfNeeded(this.prefs, this.syncPrefs);
        } else {
            this.prefs = null;
            this.syncPrefs = null;
        }
    }

    public PreferencesManager(@NonNull SharedPreferences prefs) {
        this.context = null;
        this.prefs = prefs;
        this.syncPrefs = prefs;
    }

    @VisibleForTesting
    public PreferencesManager(@NonNull SharedPreferences appPrefs, @NonNull SharedPreferences syncPrefs) {
        this.context = null;
        this.prefs = appPrefs;
        this.syncPrefs = syncPrefs;
        migrateLegacySyncPrefsIfNeeded(this.prefs, this.syncPrefs);
    }

    @VisibleForTesting
    static void migrateLegacySyncPrefsIfNeeded(
            @Nullable SharedPreferences appPrefs,
            @Nullable SharedPreferences syncPrefs
    ) {
        if (appPrefs == null || syncPrefs == null || appPrefs == syncPrefs) {
            return;
        }
        if (syncPrefs.getBoolean(KEY_SYNC_PREFS_MIGRATED, false)) {
            return;
        }
        synchronized (PreferencesManager.class) {
            if (syncPrefs.getBoolean(KEY_SYNC_PREFS_MIGRATED, false)) {
                return;
            }
            SharedPreferences.Editor syncEditor = syncPrefs.edit();
            for (String key : LEGACY_BOOLEAN_SYNC_KEYS) {
                if (appPrefs.contains(key) && !syncPrefs.contains(key)) {
                    syncEditor.putBoolean(key, appPrefs.getBoolean(key, false));
                }
            }
            for (String key : LEGACY_STRING_SYNC_KEYS) {
                if (appPrefs.contains(key) && !syncPrefs.contains(key)) {
                    syncEditor.putString(key, appPrefs.getString(key, null));
                }
            }
            if (appPrefs.contains(KEY_LAST_SYNC_TIME) && !syncPrefs.contains(KEY_LAST_SYNC_TIME)) {
                syncEditor.putLong(KEY_LAST_SYNC_TIME, appPrefs.getLong(KEY_LAST_SYNC_TIME, 0L));
            }
            syncEditor.putBoolean(KEY_SYNC_PREFS_MIGRATED, true).apply();

            SharedPreferences.Editor appEditor = appPrefs.edit();
            boolean hasLegacyKeys = false;
            for (String key : LEGACY_BOOLEAN_SYNC_KEYS) {
                if (appPrefs.contains(key)) {
                    appEditor.remove(key);
                    hasLegacyKeys = true;
                }
            }
            for (String key : LEGACY_STRING_SYNC_KEYS) {
                if (appPrefs.contains(key)) {
                    appEditor.remove(key);
                    hasLegacyKeys = true;
                }
            }
            if (appPrefs.contains(KEY_LAST_SYNC_TIME)) {
                appEditor.remove(KEY_LAST_SYNC_TIME);
                hasLegacyKeys = true;
            }
            if (hasLegacyKeys) {
                appEditor.apply();
            }
        }
    }

    public void setDefaultTime(int hour, int minute) {
        prefs.edit().putInt(KEY_DEFAULT_HOUR, hour).putInt(KEY_DEFAULT_MINUTE, minute).apply();
    }

    public int getDefaultHour() {
        return prefs.getInt(KEY_DEFAULT_HOUR, 8); // Default 08:00
    }

    public int getDefaultMinute() {
        return prefs.getInt(KEY_DEFAULT_MINUTE, 0);
    }

    public boolean isDynamicColorEnabled() {
        return DynamicColors.isDynamicColorAvailable()
                && prefs.getBoolean(KEY_DYNAMIC_COLOR, false);
    }

    public void setDynamicColorEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply();
    }

    public boolean hasThemeMode() {
        return prefs.contains(KEY_THEME_MODE);
    }

    @NonNull
    public String getThemeMode() {
        return ThemeHelper.normalizeThemeMode(prefs.getString(KEY_THEME_MODE, ThemeHelper.THEME_SYSTEM));
    }

    public void setThemeMode(@Nullable String mode) {
        prefs.edit().putString(KEY_THEME_MODE, ThemeHelper.normalizeThemeMode(mode)).apply();
    }

    public void setAppTextColor(int color) {
        prefs.edit().putInt(KEY_HEADER_TEXT_COLOR, color).apply();
    }

    public int getSavedAppTextColor(int defaultColor) {
        return prefs.getInt(KEY_HEADER_TEXT_COLOR, defaultColor);
    }

    public int getAppTextColor(int defaultColor) {
        if (isDynamicColorEnabled()) {
            Context themedContext = new ContextThemeWrapper(context, R.style.Theme_Reminder);
            Context dynamicContext = DynamicColors.wrapContextIfAvailable(themedContext);
            return MaterialColors.getColor(
                    dynamicContext, androidx.appcompat.R.attr.colorPrimary, defaultColor);
        }
        return prefs.getInt(KEY_HEADER_TEXT_COLOR, defaultColor);
    }

    public static int getContrastColor(int color) {
        return androidx.core.graphics.ColorUtils.calculateLuminance(color) > 0.5
                ? android.graphics.Color.BLACK
                : android.graphics.Color.WHITE;
    }

    public boolean hasSeenSyncOnboarding() {
        return syncPrefs.getBoolean(KEY_SEEN_SYNC_ONBOARDING, false);
    }

    public void setHasSeenSyncOnboarding(boolean seen) {
        syncPrefs.edit().putBoolean(KEY_SEEN_SYNC_ONBOARDING, seen).apply();
    }

    public boolean hasSeenExactAlarmStartupPrompt() {
        return syncPrefs.getBoolean(KEY_SEEN_EXACT_ALARM_STARTUP_PROMPT, false);
    }

    public void setHasSeenExactAlarmStartupPrompt(boolean seen) {
        syncPrefs.edit().putBoolean(KEY_SEEN_EXACT_ALARM_STARTUP_PROMPT, seen).apply();
    }

    public boolean hasSeenExactAlarmFirstAlertPrompt() {
        return syncPrefs.getBoolean(KEY_SEEN_EXACT_ALARM_FIRST_ALERT_PROMPT, false);
    }

    public void setHasSeenExactAlarmFirstAlertPrompt(boolean seen) {
        syncPrefs.edit().putBoolean(KEY_SEEN_EXACT_ALARM_FIRST_ALERT_PROMPT, seen).apply();
    }

    public String getSyncMode() {
        return syncPrefs.getString(KEY_SYNC_MODE, SYNC_MODE_LOCAL_ONLY);
    }

    public void setSyncMode(String mode) {
        syncPrefs.edit().putString(KEY_SYNC_MODE, mode).apply();
    }

    public boolean isGoogleDriveMode() {
        String email = getGoogleAccountEmail();
        return SYNC_MODE_GOOGLE_DRIVE.equals(getSyncMode()) && email != null && !email.isEmpty();
    }

    public String getGoogleAccountEmail() {
        return syncPrefs.getString(KEY_GOOGLE_ACCOUNT_EMAIL, null);
    }

    public void setGoogleAccountEmail(String email) {
        syncPrefs.edit().putString(KEY_GOOGLE_ACCOUNT_EMAIL, email).apply();
    }

    public boolean isAutoSyncEnabled() {
        return syncPrefs.getBoolean(KEY_AUTO_SYNC_ENABLED, true);
    }

    public void setAutoSyncEnabled(boolean enabled) {
        syncPrefs.edit().putBoolean(KEY_AUTO_SYNC_ENABLED, enabled).apply();
    }

    public boolean isSyncWifiOnly() {
        return syncPrefs.getBoolean(KEY_SYNC_WIFI_ONLY, false);
    }

    public void setSyncWifiOnly(boolean wifiOnly) {
        syncPrefs.edit().putBoolean(KEY_SYNC_WIFI_ONLY, wifiOnly).apply();
    }

    public String getDriveFileId() {
        return syncPrefs.getString(KEY_DRIVE_FILE_ID, null);
    }

    public void setDriveFileId(String fileId) {
        syncPrefs.edit().putString(KEY_DRIVE_FILE_ID, fileId).apply();
    }

    public String getLastSyncedHeadRevisionId() {
        return syncPrefs.getString(KEY_LAST_SYNCED_HEAD_REVISION_ID, null);
    }

    public void setLastSyncedHeadRevisionId(String revisionId) {
        syncPrefs.edit().putString(KEY_LAST_SYNCED_HEAD_REVISION_ID, revisionId).apply();
    }

    public long getLastSyncTime() {
        return syncPrefs.getLong(KEY_LAST_SYNC_TIME, 0L);
    }

    public void setLastSyncTime(long timeMillis) {
        syncPrefs.edit().putLong(KEY_LAST_SYNC_TIME, timeMillis).apply();
    }

    public String getLastSyncError() {
        return syncPrefs.getString(KEY_LAST_SYNC_ERROR, null);
    }

    public void setLastSyncError(String error) {
        SharedPreferences.Editor editor = syncPrefs.edit().putString(KEY_LAST_SYNC_ERROR, error);
        if (error == null || error.isEmpty()) {
            editor.putBoolean(KEY_LAST_SYNC_AUTH_REQUIRED, false);
        }
        editor.apply();
    }

    public boolean isLastSyncAuthRequired() {
        return syncPrefs.getBoolean(KEY_LAST_SYNC_AUTH_REQUIRED, false);
    }

    public void setLastSyncAuthRequired(boolean authRequired) {
        syncPrefs.edit().putBoolean(KEY_LAST_SYNC_AUTH_REQUIRED, authRequired).apply();
    }

    public void clearGoogleSyncState() {
        syncPrefs.edit()
                .remove(KEY_GOOGLE_ACCOUNT_EMAIL)
                .remove(KEY_DRIVE_FILE_ID)
                .remove(KEY_LAST_SYNCED_HEAD_REVISION_ID)
                .remove(KEY_LAST_SYNC_TIME)
                .remove(KEY_LAST_SYNC_ERROR)
                .remove(KEY_LAST_SYNC_AUTH_REQUIRED)
                .putString(KEY_SYNC_MODE, SYNC_MODE_LOCAL_ONLY)
                .apply();
    }
}

