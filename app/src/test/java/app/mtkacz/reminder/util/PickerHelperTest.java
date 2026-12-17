package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import android.graphics.Color;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.FieldSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PickerHelper.AccentFamily;

class PickerHelperTest {

    @Nested
    class ExactPresetMappingTests {

        static final List<Arguments> exactPresetCases = List.of(
                Arguments.of(Color.GRAY, AccentFamily.GRAY,
                        R.style.ThemeOverlay_Reminder_DatePicker_Gray,
                        R.style.ThemeOverlay_Reminder_TimePicker_Gray),
                Arguments.of(0xFF000000, AccentFamily.BLACK,
                        R.style.ThemeOverlay_Reminder_DatePicker_Black,
                        R.style.ThemeOverlay_Reminder_TimePicker_Black),
                Arguments.of(0xFFF44336, AccentFamily.RED,
                        R.style.ThemeOverlay_Reminder_DatePicker_Red,
                        R.style.ThemeOverlay_Reminder_TimePicker_Red),
                Arguments.of(0xFFE91E63, AccentFamily.PINK,
                        R.style.ThemeOverlay_Reminder_DatePicker_Pink,
                        R.style.ThemeOverlay_Reminder_TimePicker_Pink),
                Arguments.of(0xFF9C27B0, AccentFamily.PURPLE,
                        R.style.ThemeOverlay_Reminder_DatePicker_Purple,
                        R.style.ThemeOverlay_Reminder_TimePicker_Purple),
                Arguments.of(0xFF673AB7, AccentFamily.DEEP_PURPLE,
                        R.style.ThemeOverlay_Reminder_DatePicker_DeepPurple,
                        R.style.ThemeOverlay_Reminder_TimePicker_DeepPurple),
                Arguments.of(0xFF3F51B5, AccentFamily.INDIGO,
                        R.style.ThemeOverlay_Reminder_DatePicker_Indigo,
                        R.style.ThemeOverlay_Reminder_TimePicker_Indigo),
                Arguments.of(0xFF2196F3, AccentFamily.BLUE,
                        R.style.ThemeOverlay_Reminder_DatePicker_Blue,
                        R.style.ThemeOverlay_Reminder_TimePicker_Blue),
                Arguments.of(0xFF03A9F4, AccentFamily.LIGHT_BLUE,
                        R.style.ThemeOverlay_Reminder_DatePicker_LightBlue,
                        R.style.ThemeOverlay_Reminder_TimePicker_LightBlue),
                Arguments.of(0xFF00BCD4, AccentFamily.CYAN,
                        R.style.ThemeOverlay_Reminder_DatePicker_Cyan,
                        R.style.ThemeOverlay_Reminder_TimePicker_Cyan),
                Arguments.of(0xFF009688, AccentFamily.TEAL,
                        R.style.ThemeOverlay_Reminder_DatePicker_Teal,
                        R.style.ThemeOverlay_Reminder_TimePicker_Teal),
                Arguments.of(0xFF4CAF50, AccentFamily.GREEN,
                        R.style.ThemeOverlay_Reminder_DatePicker_Green,
                        R.style.ThemeOverlay_Reminder_TimePicker_Green),
                Arguments.of(0xFF8BC34A, AccentFamily.LIGHT_GREEN,
                        R.style.ThemeOverlay_Reminder_DatePicker_LightGreen,
                        R.style.ThemeOverlay_Reminder_TimePicker_LightGreen),
                Arguments.of(0xFFFFEB3B, AccentFamily.YELLOW,
                        R.style.ThemeOverlay_Reminder_DatePicker_Yellow,
                        R.style.ThemeOverlay_Reminder_TimePicker_Yellow),
                Arguments.of(0xFFFFC107, AccentFamily.AMBER,
                        R.style.ThemeOverlay_Reminder_DatePicker_Amber,
                        R.style.ThemeOverlay_Reminder_TimePicker_Amber),
                Arguments.of(0xFFFF9800, AccentFamily.ORANGE,
                        R.style.ThemeOverlay_Reminder_DatePicker_Orange,
                        R.style.ThemeOverlay_Reminder_TimePicker_Orange),
                Arguments.of(0xFFFF5722, AccentFamily.DEEP_ORANGE,
                        R.style.ThemeOverlay_Reminder_DatePicker_DeepOrange,
                        R.style.ThemeOverlay_Reminder_TimePicker_DeepOrange),
                Arguments.of(0xFF795548, AccentFamily.BROWN,
                        R.style.ThemeOverlay_Reminder_DatePicker_Brown,
                        R.style.ThemeOverlay_Reminder_TimePicker_Brown)
        );

        @ParameterizedTest
        @FieldSource("exactPresetCases")
        void exactPresetColors_mapToExpectedFamilyAndPickerThemes(
                int color,
                AccentFamily expectedFamily,
                int expectedDateTheme,
                int expectedTimeTheme
        ) {
            assertAll(
                    () -> assertEquals(expectedFamily, PickerHelper.resolveAccentFamily(color)),
                    () -> assertEquals(expectedDateTheme, PickerHelper.resolveDatePickerTheme(color)),
                    () -> assertEquals(expectedTimeTheme, PickerHelper.resolveTimePickerTheme(color))
            );
        }

        @Test
        void allAccentFamilies_haveDistinctDateAndTimePickerThemeOverlays() {
            Set<Integer> dateThemes = new HashSet<>();
            Set<Integer> timeThemes = new HashSet<>();

            for (Arguments args : exactPresetCases) {
                int color = (int) args.get()[0];
                int dateTheme = PickerHelper.resolveDatePickerTheme(color);
                int timeTheme = PickerHelper.resolveTimePickerTheme(color);
                assertNotEquals(0, dateTheme);
                assertNotEquals(0, timeTheme);
                dateThemes.add(dateTheme);
                timeThemes.add(timeTheme);
            }

            assertAll(
                    () -> assertEquals(AccentFamily.values().length, dateThemes.size()),
                    () -> assertEquals(AccentFamily.values().length, timeThemes.size())
            );
        }
    }

    @Nested
    class HslCustomColorClassificationTests {

        static final List<Arguments> customHslCases = List.of(
                // Low saturation -> BLACK (dark) or GRAY (mid/light)
                Arguments.of(0xFF1A1A1A, AccentFamily.BLACK),
                Arguments.of(0xFFB0B0B0, AccentFamily.GRAY),
                // Blue-grey low saturation -> GRAY
                Arguments.of(0xFF607D8B, AccentFamily.GRAY),
                // Dark desaturated warm hue -> BROWN
                Arguments.of(0xFF5D4037, AccentFamily.BROWN),
                // Hue buckets across 0..360
                Arguments.of(0xFFD32F2F, AccentFamily.RED),
                Arguments.of(0xFFE64A19, AccentFamily.DEEP_ORANGE),
                Arguments.of(0xFFFB8C00, AccentFamily.ORANGE),
                Arguments.of(0xFFFFB300, AccentFamily.AMBER),
                Arguments.of(0xFFFFEE58, AccentFamily.YELLOW),
                Arguments.of(0xFF7CB342, AccentFamily.LIGHT_GREEN),
                Arguments.of(0xFF2E7D32, AccentFamily.GREEN),
                Arguments.of(0xFF00796B, AccentFamily.TEAL),
                Arguments.of(0xFF00ACC1, AccentFamily.CYAN),
                Arguments.of(0xFF0288D1, AccentFamily.LIGHT_BLUE),
                Arguments.of(0xFF1E88E5, AccentFamily.BLUE),
                Arguments.of(0xFF3949AB, AccentFamily.INDIGO),
                Arguments.of(0xFF5E35B1, AccentFamily.DEEP_PURPLE),
                Arguments.of(0xFFAB47BC, AccentFamily.PURPLE),
                Arguments.of(0xFFD81B60, AccentFamily.PINK)
        );

        @ParameterizedTest
        @FieldSource("customHslCases")
        void customColors_areClassifiedByHslIntoExpectedAccentFamily(
                int customColor,
                AccentFamily expectedFamily
        ) {
            assertEquals(expectedFamily, PickerHelper.resolveAccentFamily(customColor));
        }
    }
}
