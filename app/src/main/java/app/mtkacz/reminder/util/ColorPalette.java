package app.mtkacz.reminder.util;

import android.content.Context;
import android.graphics.Color;

import androidx.annotation.ColorInt;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;
import androidx.core.graphics.ColorUtils;

import java.util.Locale;

import app.mtkacz.reminder.R;

/**
 * Curated color palettes and WCAG-aware foreground contrast helpers for task card background colors
 * and custom application accent colors.
 */
public final class ColorPalette {

    public static final class PaletteData {
        public final int[] colors;
        public final String[] names;

        public PaletteData(int[] colors, String[] names) {
            this.colors = colors;
            this.names = names;
        }
    }

    // 30 curated task background colors (6 rows x 5 columns), keeping all 14 legacy task colors
    private static final int[] TASK_COLOR_VALUES = {
            // Reds & Pinks
            0xFFC62828, 0xFF973737, 0xFFE57373, 0xFFAD1457, 0xFFF06292,
            // Purples & Indigo
            0xFF863595, 0xFFBA68C8, 0xFF4527A0, 0xFF7E57C2, 0xFF283593,
            // Blues
            0xFF1565C0, 0xFF1E88E5, 0xFF4BA8F2, 0xFF0288D1, 0xFF0097A7,
            // Cyans & Greens
            0xFF348894, 0xFF00796B, 0xFF26A69A, 0xFF1D5B1F, 0xFF558B2F,
            // Olives, Yellows & Oranges
            0xFF827717, 0xFFA89A15, 0xFFF9A825, 0xFFBD8025, 0xFFD84315,
            // Ambers, Browns & Neutrals
            0xFF955401, 0xFF6D4C41, 0xFF8D6E63, 0xFF37474F, 0xFF607D8B
    };

    private static final int[] TASK_COLOR_NAME_RES = {
            R.string.color_crimson, R.string.color_red, R.string.color_coral, R.string.color_pink, R.string.color_raspberry,
            R.string.color_purple, R.string.color_lavender, R.string.color_deep_purple_alt, R.string.color_amethyst, R.string.color_indigo,
            R.string.color_royal_blue, R.string.color_blue, R.string.color_light_blue_alt, R.string.color_ocean, R.string.color_turquoise,
            R.string.color_cyan, R.string.color_teal, R.string.color_mint, R.string.color_green, R.string.color_light_green_alt,
            R.string.color_olive, R.string.color_yellow, R.string.color_gold, R.string.color_orange, R.string.color_terracotta,
            R.string.color_amber, R.string.color_brown, R.string.color_coffee, R.string.color_blue_grey, R.string.color_graphite
    };

    // 30 curated app accent colors (6 rows x 5 columns), keeping all 17 legacy non-gray accent colors
    private static final int[] APP_ACCENT_VALUES = {
            // Reds & Pinks
            0xFFD32F2F, 0xFFF44336, 0xFFFF5252, 0xFFE91E63, 0xFFF06292,
            // Purples & Indigo
            0xFF9C27B0, 0xFFAB47BC, 0xFF673AB7, 0xFF5E35B1, 0xFF3F51B5,
            // Blues
            0xFF1E88E5, 0xFF2196F3, 0xFF03A9F4, 0xFF0288D1, 0xFF00ACC1,
            // Cyans & Greens
            0xFF00BCD4, 0xFF009688, 0xFF26A69A, 0xFF4CAF50, 0xFF2E7D32,
            // Limes, Yellows & Oranges
            0xFF8BC34A, 0xFFC0CA33, 0xFFFFEB3B, 0xFFFFC107, 0xFFFF9800,
            // Warm & Neutrals
            0xFFFF5722, 0xFF795548, 0xFF607D8B, 0xFF455A64, 0xFF000000
    };

    private static final int[] APP_ACCENT_NAME_RES = {
            R.string.color_crimson, R.string.color_red, R.string.color_coral, R.string.color_pink, R.string.color_raspberry,
            R.string.color_purple, R.string.color_orchid, R.string.color_deep_purple, R.string.color_amethyst, R.string.color_indigo,
            R.string.color_royal_blue, R.string.color_blue, R.string.color_light_blue, R.string.color_ocean, R.string.color_turquoise,
            R.string.color_cyan, R.string.color_teal, R.string.color_mint, R.string.color_green, R.string.color_emerald,
            R.string.color_light_green, R.string.color_lime, R.string.color_yellow, R.string.color_amber, R.string.color_orange,
            R.string.color_deep_orange, R.string.color_brown, R.string.color_blue_grey, R.string.color_graphite, R.string.color_black
    };

    private ColorPalette() {
    }

    public static PaletteData getTaskColors(Context context) {
        return buildPalette(context, TASK_COLOR_VALUES, TASK_COLOR_NAME_RES);
    }

    public static PaletteData getAppAccentColors(Context context) {
        return buildPalette(context, APP_ACCENT_VALUES, APP_ACCENT_NAME_RES);
    }

    private static PaletteData buildPalette(Context context, int[] values, int[] nameResIds) {
        int[] colors = values.clone();
        String[] names = new String[nameResIds.length];
        for (int i = 0; i < nameResIds.length; i++) {
            names[i] = context.getString(nameResIds[i]);
        }
        return new PaletteData(colors, names);
    }

    @VisibleForTesting
    static int[] getTaskColorValues() {
        return TASK_COLOR_VALUES.clone();
    }

    @VisibleForTesting
    static int[] getTaskColorNameResIds() {
        return TASK_COLOR_NAME_RES.clone();
    }

    @VisibleForTesting
    static int[] getAppAccentValues() {
        return APP_ACCENT_VALUES.clone();
    }

    @VisibleForTesting
    static int[] getAppAccentNameResIds() {
        return APP_ACCENT_NAME_RES.clone();
    }

    @VisibleForTesting
    @StringRes
    static int findTaskColorNameRes(@ColorInt int color) {
        if (color == 0) {
            return R.string.color_default;
        }
        for (int i = 0; i < TASK_COLOR_VALUES.length; i++) {
            if (TASK_COLOR_VALUES[i] == color) {
                return TASK_COLOR_NAME_RES[i];
            }
        }
        return 0;
    }

    @VisibleForTesting
    @StringRes
    static int findAppAccentColorNameRes(@ColorInt int color) {
        if (color == Color.GRAY) {
            return R.string.color_grey_default;
        }
        for (int i = 0; i < APP_ACCENT_VALUES.length; i++) {
            if (APP_ACCENT_VALUES[i] == color) {
                return APP_ACCENT_NAME_RES[i];
            }
        }
        return 0;
    }

    public static String getTaskColorName(Context context, @ColorInt int color) {
        int nameRes = findTaskColorNameRes(color);
        if (nameRes != 0) {
            return context.getString(nameRes);
        }
        return context.getString(R.string.color_custom_hex_format, toHex(color));
    }

    public static String getAppAccentColorName(Context context, @ColorInt int color) {
        int nameRes = findAppAccentColorNameRes(color);
        if (nameRes != 0) {
            return context.getString(nameRes);
        }
        return context.getString(R.string.color_custom_hex_format, toHex(color));
    }

    public static String toHex(@ColorInt int color) {
        return String.format(Locale.ROOT, "#%06X", (0xFFFFFF & color));
    }

    @ColorInt
    public static int getSecondaryContrastColor(@ColorInt int backgroundColor) {
        int primary = PreferencesManager.getContrastColor(backgroundColor);
        return ColorUtils.setAlphaComponent(primary, 210);
    }
}
