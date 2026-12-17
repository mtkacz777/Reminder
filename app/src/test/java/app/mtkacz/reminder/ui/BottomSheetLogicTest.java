package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import app.mtkacz.reminder.testutil.InMemoryTestFakes;
import app.mtkacz.reminder.util.LocaleHelper;
import app.mtkacz.reminder.util.PreferencesManager;

class BottomSheetLogicTest {

    @Nested
    class ListPickerBottomSheetTests {

        static Stream<Arguments> selectionCases() {
            String[] sample = {"One", "Two", "Three"};
            return Stream.of(
                    Arguments.of(0, sample, true),
                    Arguments.of(1, sample, true),
                    Arguments.of(2, sample, true),
                    Arguments.of(-1, sample, false),
                    Arguments.of(3, sample, false),
                    Arguments.of(0, new String[0], false),
                    Arguments.of(0, null, false)
            );
        }

        @ParameterizedTest
        @MethodSource("selectionCases")
        void isValidSelectionChecksBoundsAndNullSafety(int position, String[] items, boolean expected) {
            assertEquals(expected, ListPickerBottomSheet.isValidSelection(position, items));
        }

        static Stream<Arguments> iconCases() {
            int[] icons = {101, 0, 303};
            return Stream.of(
                    Arguments.of(0, icons, 101),
                    Arguments.of(1, icons, 0),
                    Arguments.of(2, icons, 303),
                    Arguments.of(-1, icons, 0),
                    Arguments.of(3, icons, 0),
                    Arguments.of(0, new int[0], 0),
                    Arguments.of(0, null, 0)
            );
        }

        @ParameterizedTest
        @MethodSource("iconCases")
        void resolveIconResReturnsDrawableOrZeroWhenUnavailable(int position, int[] icons, int expectedRes) {
            assertEquals(expectedRes, ListPickerBottomSheet.resolveIconRes(position, icons));
        }
    }

    @Nested
    class CustomRecurrenceDialogTests {

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "DAILY, DAILY",
                        "WEEKLY, WEEKLY",
                        "MONTHLY, MONTHLY",
                        "YEARLY, YEARLY",
                        "NONE, WEEKLY",
                        "'', WEEKLY",
                        "INVALID, WEEKLY",
                        "NULL, WEEKLY"
                }
        )
        void normalizeUnitTypeFallsBackToWeeklyForUnsupportedValues(String input, String expected) {
            assertEquals(expected, CustomRecurrenceDialog.normalizeUnitType(input));
        }

        @ParameterizedTest
        @CsvSource({
                "0, DAILY",
                "1, WEEKLY",
                "2, MONTHLY",
                "3, YEARLY",
                "-1, WEEKLY",
                "4, WEEKLY",
                "99, WEEKLY"
        })
        void unitTypeForIndexMapsAllPositionsSafely(int index, String expected) {
            assertEquals(expected, CustomRecurrenceDialog.unitTypeForIndex(index));
        }

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "1, 5, 1",
                        "12, 1, 12",
                        "'  7  ', 1, 7",
                        "0, 5, 1",
                        "-4, 5, 1",
                        "'', 10, 10",
                        "'   ', 3, 3",
                        "abc, 4, 4",
                        "NULL, 6, 6",
                        "NULL, 0, 1",
                        "abc, -2, 1"
                }
        )
        void parsePositiveIntClampsToAtLeastOneAndUsesFallbackOnInvalidText(
                String rawText,
                int fallback,
                int expected
        ) {
            assertEquals(expected, CustomRecurrenceDialog.parsePositiveInt(rawText, fallback));
        }

        static Stream<Arguments> parseDaysCases() {
            return Stream.of(
                    Arguments.of(null, Collections.emptySet()),
                    Arguments.of("", Collections.emptySet()),
                    Arguments.of("   ", Collections.emptySet()),
                    Arguments.of("2,4,6", new LinkedHashSet<>(List.of(
                            Calendar.MONDAY, Calendar.WEDNESDAY, Calendar.FRIDAY))),
                    Arguments.of(" 1 , 7 , 2 , 1 ", new LinkedHashSet<>(List.of(
                            Calendar.SUNDAY, Calendar.SATURDAY, Calendar.MONDAY))),
                    Arguments.of("0,2,8,-1,abc,,7", new LinkedHashSet<>(List.of(
                            Calendar.MONDAY, Calendar.SATURDAY)))
            );
        }

        @ParameterizedTest
        @MethodSource("parseDaysCases")
        void parseCalendarDaysCsvFiltersInvalidTokensAndPreservesOrder(String csv, Set<Integer> expected) {
            assertEquals(expected, CustomRecurrenceDialog.parseCalendarDaysCsv(csv));
        }

        static Stream<Arguments> formatDaysCases() {
            return Stream.of(
                    Arguments.of("WEEKLY", List.of(Calendar.MONDAY, Calendar.FRIDAY), "2,6"),
                    Arguments.of("WEEKLY", Arrays.asList(Calendar.MONDAY, null, 0, 9, Calendar.MONDAY, Calendar.SUNDAY), "2,1"),
                    Arguments.of("WEEKLY", Collections.emptyList(), ""),
                    Arguments.of("WEEKLY", null, ""),
                    Arguments.of("DAILY", List.of(Calendar.MONDAY, Calendar.TUESDAY), ""),
                    Arguments.of("MONTHLY", List.of(Calendar.WEDNESDAY), ""),
                    Arguments.of("YEARLY", List.of(Calendar.SUNDAY), ""),
                    Arguments.of(null, List.of(Calendar.MONDAY), "")
            );
        }

        @ParameterizedTest
        @MethodSource("formatDaysCases")
        void formatCalendarDaysCsvEmitsValidDaysOnlyForWeeklyRecurrence(
                String unitType,
                List<Integer> selectedDays,
                String expectedCsv
        ) {
            assertEquals(expectedCsv, CustomRecurrenceDialog.formatCalendarDaysCsv(unitType, selectedDays));
        }
    }

    @Nested
    class CustomReminderBottomSheetTests {

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "MINUTES, 0",
                        "HOURS, 1",
                        "DAYS, 2",
                        "WEEKS, 3",
                        "UNKNOWN, 2",
                        "'', 2",
                        "NULL, 2"
                }
        )
        void resolveUnitIndexDefaultsToDaysOnUnknownValues(String unit, int expectedIndex) {
            assertEquals(expectedIndex, CustomReminderBottomSheet.resolveUnitIndex(unit));
        }

        @ParameterizedTest
        @CsvSource({
                "0, MINUTES",
                "1, HOURS",
                "2, DAYS",
                "3, WEEKS",
                "-1, DAYS",
                "4, DAYS"
        })
        void unitValueForIndexMapsValidAndOutOfRangeIndices(int index, String expectedUnit) {
            assertEquals(expectedUnit, CustomReminderBottomSheet.unitValueForIndex(index));
        }

        @ParameterizedTest
        @CsvSource({
                "1, 1",
                "15, 15",
                "' 30 ', 30",
                "0, 1",
                "-10, 1",
                "not_a_number, 1"
        })
        void parseReminderIntervalParsesOrClampsToMinimumOne(String rawText, int expected) {
            assertEquals(expected, CustomReminderBottomSheet.parseReminderInterval(rawText));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t"})
        void parseReminderIntervalReturnsOneForBlankOrNullInput(String blankOrNull) {
            assertEquals(1, CustomReminderBottomSheet.parseReminderInterval(blankOrNull));
        }
    }

    @Nested
    class SyncOnboardingAndActivityPickerMappingTests {

        @ParameterizedTest
        @ValueSource(strings = {PreferencesManager.SYNC_MODE_LOCAL_ONLY, PreferencesManager.SYNC_MODE_GOOGLE_DRIVE})
        void applyLocalOnlyOnboardingChoiceMarksSeenAndSetsLocalMode(String initialMode) {
            PreferencesManager prefs = new PreferencesManager(new InMemoryTestFakes.InMemorySharedPreferences());
            prefs.setHasSeenSyncOnboarding(false);
            prefs.setSyncMode(initialMode);

            SyncOnboardingBottomSheet.applyLocalOnlyOnboardingChoice(prefs);

            assertTrue(prefs.hasSeenSyncOnboarding());
            assertEquals(PreferencesManager.SYNC_MODE_LOCAL_ONLY, prefs.getSyncMode());
        }

        @ParameterizedTest
        @CsvSource({
                "0, NONE",
                "1, AT_TIME",
                "2, 5M_BEFORE",
                "3, 10M_BEFORE",
                "4, 15M_BEFORE",
                "5, 30M_BEFORE",
                "6, 1H_BEFORE",
                "7, DAY_BEFORE",
                "8, WEEK_BEFORE",
                "9, CUSTOM",
                "-1, NONE",
                "10, NONE"
        })
        void reminderTypeForPickerPositionMapsAllReminderOptions(int position, String expectedType) {
            assertEquals(expectedType, AddTaskViewModel.reminderTypeForPickerPosition(position));
        }

        @ParameterizedTest
        @CsvSource({
                "0, ''",
                "1, de",
                "2, en",
                "3, es",
                "4, fr",
                "5, pl"
        })
        void languageTagForPickerPositionReturnsExpectedBcp47Tag(int position, String expectedTag) {
            assertEquals(expectedTag, SettingsViewModel.languageTagForPickerPosition(position));
        }

        @ParameterizedTest
        @ValueSource(ints = {-1, 6, 42})
        void languageTagForPickerPositionReturnsNullOutOfBounds(int invalidPosition) {
            assertNull(SettingsViewModel.languageTagForPickerPosition(invalidPosition));
        }

        @Test
        void languagePickerConstantsMatchLocaleHelperTags() {
            assertEquals(LocaleHelper.LANG_SYSTEM, SettingsViewModel.languageTagForPickerPosition(0));
            assertEquals(LocaleHelper.LANG_GERMAN, SettingsViewModel.languageTagForPickerPosition(1));
            assertEquals(LocaleHelper.LANG_ENGLISH, SettingsViewModel.languageTagForPickerPosition(2));
            assertEquals(LocaleHelper.LANG_SPANISH, SettingsViewModel.languageTagForPickerPosition(3));
            assertEquals(LocaleHelper.LANG_FRENCH, SettingsViewModel.languageTagForPickerPosition(4));
            assertEquals(LocaleHelper.LANG_POLISH, SettingsViewModel.languageTagForPickerPosition(5));
        }
    }

    @Nested
    class ColorPickerBottomSheetTests {

        @ParameterizedTest
        @CsvSource({
                "1E88E5, -14776091",
                "  ff00aa  , -65366",
                "000000, -16777216",
                "FFFFFF, -1"
        })
        void parseSixDigitHexColorParsesValidSixDigitHexWithFullAlpha(String raw, int expectedColor) {
            assertEquals(expectedColor, ColorPickerBottomSheet.parseSixDigitHexColor(raw));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "12345", "1234567", "#1E88E5", "GGGGGG", "+12345", "-12345"})
        void parseSixDigitHexColorRejectsInvalidOrWrongLengthInputs(String invalid) {
            assertNull(ColorPickerBottomSheet.parseSixDigitHexColor(invalid));
        }

        @Test
        void isColorInPaletteAndResolveColorNameHandleDefaultPaletteCustomAndNullArrays() {
            int[] palette = {0xFFC62828, 0xFF1E88E5};
            String[] labels = {"Crimson", "Blue"};

            org.junit.jupiter.api.Assertions.assertTrue(
                    ColorPickerBottomSheet.isColorInPalette(palette, 0xFF1E88E5));
            org.junit.jupiter.api.Assertions.assertFalse(
                    ColorPickerBottomSheet.isColorInPalette(palette, 0xFF000000));
            org.junit.jupiter.api.Assertions.assertFalse(
                    ColorPickerBottomSheet.isColorInPalette(null, 0xFF1E88E5));

            assertEquals("Default", ColorPickerBottomSheet.resolveColorName(
                    palette, labels, 0, 0, "Default", "Custom"));
            assertEquals("Blue", ColorPickerBottomSheet.resolveColorName(
                    palette, labels, 0xFF1E88E5, 0, "Default", "Custom"));
            assertEquals("Custom", ColorPickerBottomSheet.resolveColorName(
                    palette, labels, 0xFF123456, 0, "Default", "Custom"));
            assertEquals("Custom", ColorPickerBottomSheet.resolveColorName(
                    palette, null, 0xFF1E88E5, 0, "Default", "Custom"));
        }
    }

    @Nested
    class ExactAlarmPermissionBottomSheetTests {

        @ParameterizedTest(name = "reason={0} -> expected startup description")
        @NullAndEmptySource
        @ValueSource(strings = {ExactAlarmPermissionBottomSheet.REASON_STARTUP, "unknown"})
        void resolveDescriptionResDefaultsToStartupDescription(String reason) {
            assertEquals(
                    app.mtkacz.reminder.R.string.exact_alarms_prompt_startup_description,
                    ExactAlarmPermissionBottomSheet.resolveDescriptionRes(reason)
            );
        }

        @Test
        void resolveDescriptionResReturnsFirstAlertDescriptionForFirstAlertReason() {
            assertEquals(
                    app.mtkacz.reminder.R.string.exact_alarms_prompt_first_alert_description,
                    ExactAlarmPermissionBottomSheet.resolveDescriptionRes(
                            ExactAlarmPermissionBottomSheet.REASON_FIRST_ALERT
                    )
            );
        }
    }

    @Nested
    class AboutBottomSheetTests {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t\n"})
        void sanitizeValueFallsBackToUnknownOnNullOrBlank(String rawValue) {
            assertEquals("unknown", AboutBottomSheet.sanitizeValue(rawValue));
        }

        @ParameterizedTest
        @CsvSource({
                "0.4.0, 0.4.0",
                "'  0.4.0  ', 0.4.0",
                "20261217193000, 20261217193000",
                "' a1b2c3d ', a1b2c3d"
        })
        void sanitizeValueTrimsNonEmptyValues(String rawValue, String expected) {
            assertEquals(expected, AboutBottomSheet.sanitizeValue(rawValue));
        }

        static Stream<Arguments> versionDetailCases() {
            return Stream.of(
                    Arguments.of(
                            "0.4.0",
                            "20261217193000",
                            "a1b2c3d",
                            "Version 0.4.0",
                            "Build: 20261217193000",
                            "Git: a1b2c3d"
                    ),
                    Arguments.of(
                            "  1.0.2  ",
                            " 20260101120000 ",
                            " deadbeef ",
                            "Version 1.0.2",
                            "Build: 20260101120000",
                            "Git: deadbeef"
                    ),
                    Arguments.of(
                            null,
                            "",
                            "   ",
                            "Version unknown",
                            "Build: unknown",
                            "Git: unknown"
                    )
            );
        }

        @ParameterizedTest
        @MethodSource("versionDetailCases")
        void buildVersionDetailsFormatsThreeSeparateLines(
                String rawVersionName,
                String rawBuildTime,
                String rawGitHash,
                String expectedVersionLine,
                String expectedBuildLine,
                String expectedGitLine
        ) {
            AboutBottomSheet.VersionDetails details = AboutBottomSheet.buildVersionDetails(
                    "Version %1$s",
                    "Build: %1$s",
                    "Git: %1$s",
                    rawVersionName,
                    rawBuildTime,
                    rawGitHash
            );

            org.junit.jupiter.api.Assertions.assertAll(
                    () -> assertEquals(expectedVersionLine, details.versionName()),
                    () -> assertEquals(expectedBuildLine, details.buildTime()),
                    () -> assertEquals(expectedGitLine, details.gitHash()),
                    () -> assertEquals(
                            List.of(expectedVersionLine, expectedBuildLine, expectedGitLine),
                            details.asLines()
                    )
            );
        }
    }
}

