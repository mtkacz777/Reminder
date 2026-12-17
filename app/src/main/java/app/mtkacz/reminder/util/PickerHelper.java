package app.mtkacz.reminder.util;

import android.content.Context;
import android.graphics.Color;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.StyleRes;
import androidx.annotation.VisibleForTesting;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Locale;

import app.mtkacz.reminder.R;

/**
 * Factory and presentation helper for Material 3 {@link MaterialDatePicker} and
 * {@link MaterialTimePicker} dialogs, applying custom accent theme overlays when Dynamic Colors
 * are disabled and adapting 12h/24h clock format to the device configuration.
 */
public final class PickerHelper {

    public interface OnDateSelectedListener {
        void onDateSelected(@NonNull LocalDate date);
    }

    public interface OnTimeSelectedListener {
        void onTimeSelected(int hourOfDay, int minute);
    }

    private PickerHelper() {
    }

    public static void showDatePicker(
            @NonNull Context context,
            @NonNull FragmentManager fragmentManager,
            @NonNull String tag,
            @StringRes int titleResId,
            @NonNull LocalDate initialDate,
            @Nullable OnDateSelectedListener listener) {
        if (fragmentManager.findFragmentByTag(tag) != null) {
            return;
        }

        long initialSelectionUtc = initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();

        MaterialDatePicker.Builder<Long> builder = MaterialDatePicker.Builder.datePicker()
                .setTitleText(titleResId)
                .setSelection(initialSelectionUtc);
        if (!new PreferencesManager(context).isDynamicColorEnabled()) {
            builder.setTheme(getDatePickerTheme(context));
        }
        MaterialDatePicker<Long> picker = builder.build();

        picker.addOnPositiveButtonClickListener(selection -> {
            if (selection == null || listener == null) {
                return;
            }
            LocalDate selectedDate = Instant.ofEpochMilli(selection).atZone(ZoneOffset.UTC).toLocalDate();
            listener.onDateSelected(selectedDate);
        });

        picker.show(fragmentManager, tag);
    }

    public static void showTimePicker(
            Context context,
            FragmentManager fragmentManager,
            String tag,
            @StringRes int titleResId,
            int hourOfDay,
            int minute,
            OnTimeSelectedListener listener) {
        if (fragmentManager.findFragmentByTag(tag) != null) {
            return;
        }

        MaterialTimePicker.Builder builder = new MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setHour(hourOfDay)
                .setMinute(minute)
                .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
                .setTitleText(titleResId);
        if (!new PreferencesManager(context).isDynamicColorEnabled()) {
            builder.setTheme(getTimePickerTheme(context));
        }
        MaterialTimePicker picker = builder.build();

        picker.addOnPositiveButtonClickListener(v -> {
            if (listener != null) {
                listener.onTimeSelected(picker.getHour(), picker.getMinute());
            }
        });

        picker.show(fragmentManager, tag);
    }

    @VisibleForTesting
    enum AccentFamily {
        GRAY, BLACK, RED, PINK, PURPLE, DEEP_PURPLE, INDIGO, BLUE, LIGHT_BLUE,
        CYAN, TEAL, GREEN, LIGHT_GREEN, YELLOW, AMBER, ORANGE, DEEP_ORANGE, BROWN
    }

    @VisibleForTesting
    @NonNull
    static AccentFamily resolveAccentFamily(int color) {
        if (color == Color.GRAY) return AccentFamily.GRAY;
        String hexColor = String.format(Locale.ROOT, "#%06X", (0xFFFFFF & color));
        switch (hexColor) {
            case "#000000": return AccentFamily.BLACK;
            case "#F44336": return AccentFamily.RED;
            case "#E91E63": return AccentFamily.PINK;
            case "#9C27B0": return AccentFamily.PURPLE;
            case "#673AB7": return AccentFamily.DEEP_PURPLE;
            case "#3F51B5": return AccentFamily.INDIGO;
            case "#2196F3": return AccentFamily.BLUE;
            case "#03A9F4": return AccentFamily.LIGHT_BLUE;
            case "#00BCD4": return AccentFamily.CYAN;
            case "#009688": return AccentFamily.TEAL;
            case "#4CAF50": return AccentFamily.GREEN;
            case "#8BC34A": return AccentFamily.LIGHT_GREEN;
            case "#FFEB3B": return AccentFamily.YELLOW;
            case "#FFC107": return AccentFamily.AMBER;
            case "#FF9800": return AccentFamily.ORANGE;
            case "#FF5722": return AccentFamily.DEEP_ORANGE;
            case "#795548": return AccentFamily.BROWN;
            default: break;
        }

        float[] hsl = new float[3];
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        androidx.core.graphics.ColorUtils.RGBToHSL(r, g, b, hsl);
        float hue = hsl[0];
        float sat = hsl[1];
        float light = hsl[2];

        if (sat < 0.14f) {
            return light < 0.25f ? AccentFamily.BLACK : AccentFamily.GRAY;
        }
        if (sat < 0.25f && hue >= 185f && hue <= 225f) {
            return AccentFamily.GRAY;
        }
        if (hue >= 10f && hue <= 35f && light < 0.45f && sat < 0.55f) {
            return AccentFamily.BROWN;
        }
        if (hue < 10f || hue >= 352f) return AccentFamily.RED;
        if (hue < 24f) return AccentFamily.DEEP_ORANGE;
        if (hue < 40f) return AccentFamily.ORANGE;
        if (hue < 50f) return AccentFamily.AMBER;
        if (hue < 68f) return AccentFamily.YELLOW;
        if (hue < 105f) return AccentFamily.LIGHT_GREEN;
        if (hue < 155f) return AccentFamily.GREEN;
        if (hue < 180f) return AccentFamily.TEAL;
        if (hue < 194f) return AccentFamily.CYAN;
        if (hue < 208f) return AccentFamily.LIGHT_BLUE;
        if (hue < 224f) return AccentFamily.BLUE;
        if (hue < 248f) return AccentFamily.INDIGO;
        if (hue < 275f) return AccentFamily.DEEP_PURPLE;
        if (hue < 318f) return AccentFamily.PURPLE;
        return AccentFamily.PINK;
    }

    @StyleRes
    private static int getDatePickerTheme(Context context) {
        int color = new PreferencesManager(context).getAppTextColor(Color.GRAY);
        return resolveDatePickerTheme(color);
    }

    @VisibleForTesting
    @StyleRes
    static int resolveDatePickerTheme(int color) {
        return switch (resolveAccentFamily(color)) {
            case BLACK -> R.style.ThemeOverlay_Reminder_DatePicker_Black;
            case RED -> R.style.ThemeOverlay_Reminder_DatePicker_Red;
            case PINK -> R.style.ThemeOverlay_Reminder_DatePicker_Pink;
            case PURPLE -> R.style.ThemeOverlay_Reminder_DatePicker_Purple;
            case DEEP_PURPLE -> R.style.ThemeOverlay_Reminder_DatePicker_DeepPurple;
            case INDIGO -> R.style.ThemeOverlay_Reminder_DatePicker_Indigo;
            case BLUE -> R.style.ThemeOverlay_Reminder_DatePicker_Blue;
            case LIGHT_BLUE -> R.style.ThemeOverlay_Reminder_DatePicker_LightBlue;
            case CYAN -> R.style.ThemeOverlay_Reminder_DatePicker_Cyan;
            case TEAL -> R.style.ThemeOverlay_Reminder_DatePicker_Teal;
            case GREEN -> R.style.ThemeOverlay_Reminder_DatePicker_Green;
            case LIGHT_GREEN -> R.style.ThemeOverlay_Reminder_DatePicker_LightGreen;
            case YELLOW -> R.style.ThemeOverlay_Reminder_DatePicker_Yellow;
            case AMBER -> R.style.ThemeOverlay_Reminder_DatePicker_Amber;
            case ORANGE -> R.style.ThemeOverlay_Reminder_DatePicker_Orange;
            case DEEP_ORANGE -> R.style.ThemeOverlay_Reminder_DatePicker_DeepOrange;
            case BROWN -> R.style.ThemeOverlay_Reminder_DatePicker_Brown;
            case GRAY -> R.style.ThemeOverlay_Reminder_DatePicker_Gray;
        };
    }

    @StyleRes
    private static int getTimePickerTheme(Context context) {
        int color = new PreferencesManager(context).getAppTextColor(Color.GRAY);
        return resolveTimePickerTheme(color);
    }

    @VisibleForTesting
    @StyleRes
    static int resolveTimePickerTheme(int color) {
        return switch (resolveAccentFamily(color)) {
            case BLACK -> R.style.ThemeOverlay_Reminder_TimePicker_Black;
            case RED -> R.style.ThemeOverlay_Reminder_TimePicker_Red;
            case PINK -> R.style.ThemeOverlay_Reminder_TimePicker_Pink;
            case PURPLE -> R.style.ThemeOverlay_Reminder_TimePicker_Purple;
            case DEEP_PURPLE -> R.style.ThemeOverlay_Reminder_TimePicker_DeepPurple;
            case INDIGO -> R.style.ThemeOverlay_Reminder_TimePicker_Indigo;
            case BLUE -> R.style.ThemeOverlay_Reminder_TimePicker_Blue;
            case LIGHT_BLUE -> R.style.ThemeOverlay_Reminder_TimePicker_LightBlue;
            case CYAN -> R.style.ThemeOverlay_Reminder_TimePicker_Cyan;
            case TEAL -> R.style.ThemeOverlay_Reminder_TimePicker_Teal;
            case GREEN -> R.style.ThemeOverlay_Reminder_TimePicker_Green;
            case LIGHT_GREEN -> R.style.ThemeOverlay_Reminder_TimePicker_LightGreen;
            case YELLOW -> R.style.ThemeOverlay_Reminder_TimePicker_Yellow;
            case AMBER -> R.style.ThemeOverlay_Reminder_TimePicker_Amber;
            case ORANGE -> R.style.ThemeOverlay_Reminder_TimePicker_Orange;
            case DEEP_ORANGE -> R.style.ThemeOverlay_Reminder_TimePicker_DeepOrange;
            case BROWN -> R.style.ThemeOverlay_Reminder_TimePicker_Brown;
            case GRAY -> R.style.ThemeOverlay_Reminder_TimePicker_Gray;
        };
    }
}
