package app.mtkacz.reminder.util;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;

import java.util.Locale;

import app.mtkacz.reminder.R;

/**
 * Helper for managing the 3-way app theme mode (System default, Light, Dark).
 */
public final class ThemeHelper {

    public static final String THEME_SYSTEM = "SYSTEM";
    public static final String THEME_LIGHT = "LIGHT";
    public static final String THEME_DARK = "DARK";

    private ThemeHelper() {
    }

    @NonNull
    public static String normalizeThemeMode(@Nullable String rawMode) {
        if (rawMode == null) {
            return THEME_SYSTEM;
        }
        String normalized = rawMode.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case THEME_LIGHT -> THEME_LIGHT;
            case THEME_DARK -> THEME_DARK;
            default -> THEME_SYSTEM;
        };
    }

    @Nullable
    public static String themeModeForPickerPosition(int position) {
        return switch (position) {
            case 0 -> THEME_SYSTEM;
            case 1 -> THEME_LIGHT;
            case 2 -> THEME_DARK;
            default -> null;
        };
    }

    public static int pickerPositionForThemeMode(@Nullable String mode) {
        return switch (normalizeThemeMode(mode)) {
            case THEME_LIGHT -> 1;
            case THEME_DARK -> 2;
            default -> 0;
        };
    }

    public static int toUiModeNightValue(@Nullable String mode) {
        return switch (normalizeThemeMode(mode)) {
            case THEME_LIGHT -> UiModeManager.MODE_NIGHT_NO;
            case THEME_DARK -> UiModeManager.MODE_NIGHT_YES;
            default -> UiModeManager.MODE_NIGHT_AUTO;
        };
    }

    public static int toAppCompatNightMode(@Nullable String mode) {
        return switch (normalizeThemeMode(mode)) {
            case THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO;
            case THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES;
            default -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        };
    }

    public static void applyThemeMode(@NonNull Context context, @Nullable String mode) {
        UiModeManager uiModeManager = context.getSystemService(UiModeManager.class);
        if (uiModeManager != null) {
            uiModeManager.setApplicationNightMode(toUiModeNightValue(mode));
        } else {
            AppCompatDelegate.setDefaultNightMode(toAppCompatNightMode(mode));
        }
    }

    public static boolean isNightModeActive(@NonNull Context context) {
        int nightModeFlags = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return nightModeFlags == Configuration.UI_MODE_NIGHT_YES;
    }

    @NonNull
    public static String getCurrentThemeDisplayLabel(@NonNull Context context, @Nullable String selectedMode) {
        String normalized = normalizeThemeMode(selectedMode);
        if (THEME_LIGHT.equals(normalized)) {
            return context.getString(R.string.theme_light);
        }
        if (THEME_DARK.equals(normalized)) {
            return context.getString(R.string.theme_dark);
        }
        String activeName = context.getString(
                isNightModeActive(context) ? R.string.theme_dark : R.string.theme_light);
        return context.getString(R.string.theme_system_default_format, activeName);
    }
}
