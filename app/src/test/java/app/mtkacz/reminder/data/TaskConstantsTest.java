package app.mtkacz.reminder.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class TaskConstantsTest {

    @Nested
    class RecurrenceConstantsTests {

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "NONE, false",
                        "DAILY, true",
                        "WEEKLY, true",
                        "MONTHLY, true",
                        "YEARLY, true",
                        "CUSTOM, true",
                        "'', true",
                        "NULL, false"
                }
        )
        void isRecurringMatchesNonNullNonNoneValues(String recurrenceType, boolean expected) {
            assertEquals(expected, TaskConstants.isRecurring(recurrenceType));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                TaskConstants.RECURRENCE_NONE,
                TaskConstants.RECURRENCE_DAILY,
                TaskConstants.RECURRENCE_WEEKLY,
                TaskConstants.RECURRENCE_MONTHLY,
                TaskConstants.RECURRENCE_YEARLY
        })
        void normalizeRecurrenceTypePreservesSupportedValues(String supported) {
            assertEquals(supported, TaskConstants.normalizeRecurrenceType(supported));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"HOURLY", "custom", "daily", "   "})
        void normalizeRecurrenceTypeFallsBackToNoneOnInvalidInputs(String invalid) {
            assertEquals(TaskConstants.RECURRENCE_NONE, TaskConstants.normalizeRecurrenceType(invalid));
        }
    }

    @Nested
    class EndAndReminderConstantsTests {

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
        void normalizeEndTypeReturnsExpectedConstant(String input, String expected) {
            assertEquals(expected, TaskConstants.normalizeEndType(input));
        }

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "NONE, false",
                        "AT_TIME, true",
                        "5M_BEFORE, true",
                        "10M_BEFORE, true",
                        "15M_BEFORE, true",
                        "30M_BEFORE, true",
                        "1H_BEFORE, true",
                        "DAY_BEFORE, true",
                        "WEEK_BEFORE, true",
                        "CUSTOM, true",
                        "NULL, false"
                }
        )
        void hasReminderReflectsActiveReminderTypes(String reminderType, boolean expected) {
            assertEquals(expected, TaskConstants.hasReminder(reminderType));
        }

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "NONE, NONE",
                        "AT_TIME, AT_TIME",
                        "5M_BEFORE, 5M_BEFORE",
                        "10M_BEFORE, 10M_BEFORE",
                        "15M_BEFORE, 15M_BEFORE",
                        "30M_BEFORE, 30M_BEFORE",
                        "1H_BEFORE, 1H_BEFORE",
                        "DAY_BEFORE, DAY_BEFORE",
                        "WEEK_BEFORE, WEEK_BEFORE",
                        "CUSTOM, CUSTOM",
                        "INVALID, NONE",
                        "'', NONE",
                        "NULL, NONE"
                }
        )
        void normalizeReminderTypeDefaultsToNoneOnUnknownValues(String input, String expected) {
            assertEquals(expected, TaskConstants.normalizeReminderType(input));
        }

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "MINUTES, MINUTES",
                        "HOURS, HOURS",
                        "DAYS, DAYS",
                        "WEEKS, WEEKS",
                        "MONTHS, DAYS",
                        "'', DAYS",
                        "NULL, DAYS"
                }
        )
        void normalizeReminderUnitDefaultsToDaysOnUnknownValues(String input, String expected) {
            assertEquals(expected, TaskConstants.normalizeReminderUnit(input));
        }
    }
}
