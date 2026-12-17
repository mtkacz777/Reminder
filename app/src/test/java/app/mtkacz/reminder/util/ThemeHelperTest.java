package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import android.app.UiModeManager;

import androidx.appcompat.app.AppCompatDelegate;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import app.mtkacz.reminder.testutil.InMemoryTestFakes;

class ThemeHelperTest {

    @Nested
    class NormalizationAndPickerMappingTests {

        @ParameterizedTest
        @CsvSource({
                "SYSTEM, SYSTEM",
                "system, SYSTEM",
                "  light  , LIGHT",
                "Dark, DARK",
                "LIGHT, LIGHT",
                "DARK, DARK",
                "UNKNOWN, SYSTEM"
        })
        void normalizeThemeMode_canonicalizesValidValuesAndDefaultsUnknownToSystem(
                String rawMode,
                String expectedMode
        ) {
            assertEquals(expectedMode, ThemeHelper.normalizeThemeMode(rawMode));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t"})
        void normalizeThemeMode_returnsSystemForNullOrBlank(String rawMode) {
            assertEquals(ThemeHelper.THEME_SYSTEM, ThemeHelper.normalizeThemeMode(rawMode));
        }

        @ParameterizedTest
        @CsvSource({
                "0, SYSTEM",
                "1, LIGHT",
                "2, DARK"
        })
        void themeModeForPickerPosition_mapsValidIndices(int position, String expectedMode) {
            assertEquals(expectedMode, ThemeHelper.themeModeForPickerPosition(position));
        }

        @ParameterizedTest
        @ValueSource(ints = {-1, 3, 42})
        void themeModeForPickerPosition_returnsNullOutOfBounds(int invalidPosition) {
            assertNull(ThemeHelper.themeModeForPickerPosition(invalidPosition));
        }

        @ParameterizedTest
        @CsvSource({
                "SYSTEM, 0",
                "LIGHT, 1",
                "DARK, 2",
                "light, 1",
                "UNKNOWN, 0"
        })
        void pickerPositionForThemeMode_returnsExpectedIndex(String mode, int expectedPosition) {
            assertEquals(expectedPosition, ThemeHelper.pickerPositionForThemeMode(mode));
        }

        @Test
        void pickerPositionForThemeMode_nullDefaultsToZero() {
            assertEquals(0, ThemeHelper.pickerPositionForThemeMode(null));
        }
    }

    @Nested
    class NightModeConversionTests {

        @ParameterizedTest
        @CsvSource({
                "SYSTEM, " + UiModeManager.MODE_NIGHT_AUTO + ", " + AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                "LIGHT, " + UiModeManager.MODE_NIGHT_NO + ", " + AppCompatDelegate.MODE_NIGHT_NO,
                "DARK, " + UiModeManager.MODE_NIGHT_YES + ", " + AppCompatDelegate.MODE_NIGHT_YES,
                "INVALID, " + UiModeManager.MODE_NIGHT_AUTO + ", " + AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        })
        void nightModeConversions_matchUiModeManagerAndAppCompatConstants(
                String mode,
                int expectedUiModeValue,
                int expectedAppCompatValue
        ) {
            assertAll(
                    () -> assertEquals(expectedUiModeValue, ThemeHelper.toUiModeNightValue(mode)),
                    () -> assertEquals(expectedAppCompatValue, ThemeHelper.toAppCompatNightMode(mode))
            );
        }

        @Test
        void nightModeConversions_nullUsesFollowSystemDefaults() {
            assertAll(
                    () -> assertEquals(UiModeManager.MODE_NIGHT_AUTO, ThemeHelper.toUiModeNightValue(null)),
                    () -> assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, ThemeHelper.toAppCompatNightMode(null))
            );
        }
    }

    @Nested
    class PreferencesPersistenceTests {

        @Test
        void defaultStateHasNoPersistedThemeAndDefaultsToSystem() {
            PreferencesManager prefs = new PreferencesManager(new InMemoryTestFakes.InMemorySharedPreferences());

            assertAll(
                    () -> assertFalse(prefs.hasThemeMode()),
                    () -> assertEquals(ThemeHelper.THEME_SYSTEM, prefs.getThemeMode())
            );
        }

        @ParameterizedTest
        @CsvSource({
                "SYSTEM, SYSTEM",
                "LIGHT, LIGHT",
                "DARK, DARK",
                "  dark , DARK",
                "garbage, SYSTEM"
        })
        void setThemeMode_marksExplicitSelectionAndNormalizesValue(String input, String expectedStored) {
            PreferencesManager prefs = new PreferencesManager(new InMemoryTestFakes.InMemorySharedPreferences());

            prefs.setThemeMode(input);

            assertAll(
                    () -> assertTrue(prefs.hasThemeMode()),
                    () -> assertEquals(expectedStored, prefs.getThemeMode())
            );
        }
    }
}
