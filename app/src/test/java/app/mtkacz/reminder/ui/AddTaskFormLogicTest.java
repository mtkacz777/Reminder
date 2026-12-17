package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AddTaskFormLogicTest {

    @Nested
    class RecurrenceMappingTests {

        @ParameterizedTest
        @CsvSource({
                "0, NONE",
                "1, DAILY",
                "2, WEEKLY",
                "3, MONTHLY",
                "4, YEARLY",
                "5, NONE",
                "-1, NONE",
                "99, NONE"
        })
        void recurrenceTypeForPickerPositionMapsStandardIndices(int position, String expectedType) {
            assertEquals(expectedType, AddTaskViewModel.recurrenceTypeForPickerPosition(position));
        }

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "DAILY, DAILY",
                        "WEEKLY, WEEKLY",
                        "MONTHLY, MONTHLY",
                        "YEARLY, YEARLY",
                        "NONE, NONE",
                        "CUSTOM, NONE",
                        "'', NONE",
                        "NULL, NONE"
                }
        )
        void normalizeRecurrenceTypeFallsBackToNoneForUnsupportedValues(String input, String expected) {
            assertEquals(expected, AddTaskViewModel.normalizeRecurrenceType(input));
        }

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "FOREVER, FOREVER",
                        "UNTIL_DATE, UNTIL_DATE",
                        "AFTER_OCCURRENCES, AFTER_OCCURRENCES",
                        "UNKNOWN, FOREVER",
                        "'', FOREVER",
                        "NULL, FOREVER"
                }
        )
        void normalizeEndTypeDefaultsToForeverOnUnknownValues(String input, String expected) {
            assertEquals(expected, AddTaskViewModel.normalizeEndType(input));
        }
    }

    @Nested
    class EndOptionsAndOccurrencesTests {

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "true, true, false, UNTIL_DATE, UNTIL_DATE",
                        "true, false, false, AFTER_OCCURRENCES, AFTER_OCCURRENCES",
                        "true, true, false, FOREVER, FOREVER",
                        "true, false, true, INVALID, FOREVER",
                        "true, false, false, NULL, FOREVER",
                        "false, true, false, FOREVER, UNTIL_DATE",
                        "false, false, true, UNTIL_DATE, AFTER_OCCURRENCES",
                        "false, false, false, AFTER_OCCURRENCES, FOREVER"
                }
        )
        void resolveEndTypeForSaveSelectsCustomOrStandardSourceCorrectly(
                boolean managedByCustomDialog,
                boolean untilDateSelected,
                boolean afterOccurrencesSelected,
                String customEndType,
                String expectedEndType
        ) {
            assertEquals(
                    expectedEndType,
                    AddTaskViewModel.resolveEndTypeForSave(
                            managedByCustomDialog,
                            untilDateSelected,
                            afterOccurrencesSelected,
                            customEndType
                    )
            );
        }

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "1, 10, 1",
                        "12, 10, 12",
                        "' 25 ', 10, 25",
                        "0, 10, 1",
                        "-5, 10, 1",
                        "'', 10, 10",
                        "'   ', 5, 5",
                        "abc, 7, 7",
                        "NULL, 10, 10",
                        "NULL, 0, 1",
                        "abc, -3, 1"
                }
        )
        void parseEndOccurrencesClampsMinimumAndFallsBackSafely(
                String rawText,
                int defaultValue,
                int expected
        ) {
            assertEquals(expected, AddTaskViewModel.parseEndOccurrences(rawText, defaultValue));
        }
    }
}
