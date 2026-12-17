package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.stream.Stream;

import app.mtkacz.reminder.data.CsvTaskSerializer;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;

class CsvImportExportTest {

    private static final String HEADER_16 = CsvTaskSerializer.CSV_HEADER;

    private static final String HEADER_13 =
            "title;description;dateTime;isCompleted;recurrenceType;recurrenceInterval;"
                    + "recurrenceDays;excludedDates;completedDates;endType;endDate;"
                    + "endOccurrences;backgroundColor";

    @Nested
    class CsvEscapingTests {

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "NULL, ''",
                        "'', ''",
                        "Simple title, Simple title",
                        "'A;B;C', 'A[semic]B[semic]C'",
                        "'Line1\nLine2', 'Line1[newline]Line2'",
                        "'Line1\r\nLine2', 'Line1[newline]Line2'",
                        "'Line1\rLine2', 'Line1[newline]Line2'",
                        "'Mix;1\r\nMix;2', 'Mix[semic]1[newline]Mix[semic]2'"
                }
        )
        void escapeCsvFieldNormalizesNewlinesAndReplacesSemicolons(String raw, String expectedEscaped) {
            assertEquals(expectedEscaped, CsvTaskSerializer.escapeField(raw));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {
                "Plain text",
                "Buy; milk; eggs",
                "First line\nSecond line",
                "Semi;and\nmultiline;notes"
        })
        void escapeAndUnescapeRoundTripsCleanly(String original) {
            String escaped = CsvTaskSerializer.escapeField(original);
            String expected = original == null ? "" : original;
            assertAll(
                    () -> assertFalse(escaped.contains(";")),
                    () -> assertFalse(escaped.contains("\n")),
                    () -> assertFalse(escaped.contains("\r")),
                    () -> assertEquals(expected, CsvTaskSerializer.unescapeField(escaped))
            );
        }

        @ParameterizedTest
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "NULL, ''",
                        "'', ''",
                        "'A[semic]B[newline]C\r', 'A;B\nC'"
                }
        )
        void unescapeCsvFieldStripsCarriageReturnAndRestoresTokens(String escaped, String expected) {
            assertEquals(expected, CsvTaskSerializer.unescapeField(escaped));
        }
    }

    @Nested
    class CsvHeaderValidationTests {

        @ParameterizedTest
        @ValueSource(strings = {
                CsvTaskSerializer.CSV_HEADER,
                HEADER_13,
                "\uFEFF" + CsvTaskSerializer.CSV_HEADER,
                "\uFEFF" + HEADER_13 + "\r",
                "TITLE;Description;datetime;ISCOMPLETED;recurrencetype;recurrenceinterval;"
                        + "recurrencedays;excludeddates;completeddates;endtype;enddate;"
                        + "endoccurrences;backgroundcolor;remindertype;reminderinterval;reminderunit",
                " " + CsvTaskSerializer.CSV_HEADER + " \r"
        })
        void isValidCsvHeaderAccepts16And13ColumnHeadersWithOptionalBomAndCrlf(String header) {
            assertTrue(CsvTaskSerializer.isValidHeader(header));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {
                "   ",
                "title,description,dateTime,isCompleted,recurrenceType,recurrenceInterval,recurrenceDays,excludedDates,completedDates,endType,endDate,endOccurrences,backgroundColor",
                "{\"tasks\":[]}",
                "wrong;description;dateTime;isCompleted;recurrenceType;recurrenceInterval;recurrenceDays;excludedDates;completedDates;endType;endDate;endOccurrences;backgroundColor",
                HEADER_13 + ";extra1",
                HEADER_13 + ";extra1;extra2",
                "title;description;dateTime"
        })
        void isValidCsvHeaderRejectsMalformedOrWrongSchemaHeaders(String header) {
            assertFalse(CsvTaskSerializer.isValidHeader(header));
        }
    }

    @Nested
    class CsvParsingTests {

        static Stream<Arguments> validCsvPayloads() {
            String row16Lf = HEADER_16 + "\n"
                    + "Pay[semic] rent;Line1[newline]Line2;1700000000000;true;WEEKLY;2;2[semic]4;;1700000000000;UNTIL_DATE;1750000000000;5;-16711936;CUSTOM;3;DAYS\n";

            String row16BomCrlf = "\uFEFF" + HEADER_16 + "\r\n"
                    + "Pay[semic] rent;Line1[newline]Line2;1700000000000;true;WEEKLY;2;2[semic]4;;1700000000000;UNTIL_DATE;1750000000000;5;-16711936;CUSTOM;3;DAYS\r\n\r\n";

            String row13Crlf = HEADER_13 + "\r\n"
                    + "Dentist;Checkup;1710000000000;false;NONE;1;;;;FOREVER;0;0;0\r\n";

            String row16EmptyReminderCols = HEADER_16 + "\r\n"
                    + "Call Bob;;1720000000000;false;;0;;;;;0;1;0;;;\r\n";

            return Stream.of(
                    Arguments.of(row16Lf, 1, "Pay; rent", "Line1\nLine2", 1700000000000L, true,
                            "WEEKLY", 2, "UNTIL_DATE", 1750000000000L, 5, -16711936, "CUSTOM", 3, "DAYS"),
                    Arguments.of(row16BomCrlf, 1, "Pay; rent", "Line1\nLine2", 1700000000000L, true,
                            "WEEKLY", 2, "UNTIL_DATE", 1750000000000L, 5, -16711936, "CUSTOM", 3, "DAYS"),
                    Arguments.of(row13Crlf, 1, "Dentist", "Checkup", 1710000000000L, false,
                            "NONE", 1, "FOREVER", 0L, 0, 0, "NONE", 0, "DAYS"),
                    Arguments.of(row16EmptyReminderCols, 1, "Call Bob", "", 1720000000000L, false,
                            "NONE", 1, "FOREVER", 0L, 1, 0, "NONE", 0, "DAYS")
            );
        }

        @ParameterizedTest
        @MethodSource("validCsvPayloads")
        void parseTasksCsvParsesLfCrlfBomAndLegacyRows(
                String csv,
                int expectedCount,
                String expectedTitle,
                String expectedDesc,
                long expectedDateTime,
                boolean expectedCompleted,
                String expectedRecType,
                int expectedInterval,
                String expectedEndType,
                long expectedEndDate,
                int expectedEndOccurrences,
                int expectedColor,
                String expectedReminderType,
                int expectedReminderInterval,
                String expectedReminderUnit
        ) throws IOException {
            List<Task> tasks = CsvTaskSerializer.parse(new BufferedReader(new StringReader(csv)));

            assertEquals(expectedCount, tasks.size());
            Task t = tasks.get(0);
            assertAll(
                    () -> assertEquals(expectedTitle, t.getTitle()),
                    () -> assertEquals(expectedDesc, t.getDescription()),
                    () -> assertEquals(expectedDateTime, t.getDateTime()),
                    () -> assertEquals(expectedCompleted, t.isCompleted()),
                    () -> assertEquals(expectedRecType, t.getRecurrenceType()),
                    () -> assertEquals(expectedInterval, t.getRecurrenceInterval()),
                    () -> assertEquals(expectedEndType, t.getEndType()),
                    () -> assertEquals(expectedEndDate, t.getEndDate()),
                    () -> assertEquals(expectedEndOccurrences, t.getEndOccurrences()),
                    () -> assertEquals(expectedColor, t.getBackgroundColor()),
                    () -> assertEquals(expectedReminderType, t.getReminderType()),
                    () -> assertEquals(expectedReminderInterval, t.getReminderInterval()),
                    () -> assertEquals(expectedReminderUnit, t.getReminderUnit())
            );
        }

        @ParameterizedTest
        @ValueSource(strings = {CsvTaskSerializer.CSV_HEADER, HEADER_13 + "\r\n\r\n"})
        void parseTasksCsvReturnsEmptyListForHeaderOnlyFiles(String headerOnlyCsv) throws IOException {
            List<Task> tasks = CsvTaskSerializer.parse(new BufferedReader(new StringReader(headerOnlyCsv)));
            assertTrue(tasks.isEmpty());
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "",
                "bad;header",
                CsvTaskSerializer.CSV_HEADER + "\ntoo;few;columns",
                CsvTaskSerializer.CSV_HEADER + "\nTitle;Desc;not_a_timestamp;false;NONE;1;;;;FOREVER;0;0;0;NONE;0;DAYS",
                CsvTaskSerializer.CSV_HEADER + "\nTitle;Desc;1700000000000;false;NONE;bad_int;;;;FOREVER;0;0;0;NONE;0;DAYS",
                CsvTaskSerializer.CSV_HEADER + "\nTitle;Desc;1700000000000;false;NONE;1;;;;FOREVER;bad_end;0;0;NONE;0;DAYS",
                CsvTaskSerializer.CSV_HEADER + "\nTitle;Desc;1700000000000;false;NONE;1;;;;FOREVER;0;bad_occ;0;NONE;0;DAYS",
                CsvTaskSerializer.CSV_HEADER + "\nTitle;Desc;1700000000000;false;NONE;1;;;;FOREVER;0;0;bad_color;NONE;0;DAYS",
                CsvTaskSerializer.CSV_HEADER + "\nTitle;Desc;1700000000000;false;NONE;1;;;;FOREVER;0;0;0;CUSTOM;bad_rem;DAYS"
        })
        void parseTasksCsvRejectsInvalidHeaderOrMalformedRows(String malformedCsv) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> CsvTaskSerializer.parse(new BufferedReader(new StringReader(malformedCsv)))
            );
        }
    }

    @Nested
    class CsvSerializationTests {

        static Stream<Arguments> serializeRoundTripCases() {
            Task oneTimeWithEscapes = new Task("Buy; bread", "Line 1\nLine 2", 1_700_000_000_000L,
                    TaskConstants.RECURRENCE_NONE, 1);
            oneTimeWithEscapes.setCompleted(true);
            oneTimeWithEscapes.setBackgroundColor(-123456);

            Task fullRecurring = new Task("Weekly sync", "Notes", 1_710_000_000_000L,
                    TaskConstants.RECURRENCE_WEEKLY, 2);
            fullRecurring.setRecurrenceDays("2,4");
            fullRecurring.setExcludedDates("1710000000000");
            fullRecurring.setCompletedDates("1710604800000");
            fullRecurring.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            fullRecurring.setEndOccurrences(8);
            fullRecurring.setReminderType(TaskConstants.REMINDER_CUSTOM);
            fullRecurring.setReminderInterval(3);
            fullRecurring.setReminderUnit(TaskConstants.UNIT_HOURS);

            return Stream.of(
                    Arguments.of(List.of()),
                    Arguments.of(List.of(oneTimeWithEscapes)),
                    Arguments.of(List.of(oneTimeWithEscapes, fullRecurring))
            );
        }

        @ParameterizedTest
        @MethodSource("serializeRoundTripCases")
        void serializeAndParseRoundTripsTasksAndDefaults(List<Task> sourceTasks) throws IOException {
            String csv = CsvTaskSerializer.serialize(sourceTasks);
            List<Task> parsed = CsvTaskSerializer.parse(new BufferedReader(new StringReader(csv)));

            assertEquals(sourceTasks.size(), parsed.size());
            for (int i = 0; i < sourceTasks.size(); i++) {
                assertTaskCsvFieldsEqual(sourceTasks.get(i), parsed.get(i));
            }
        }

        private static void assertTaskCsvFieldsEqual(Task expected, Task actual) {
            String expectedRecDays = expected.getRecurrenceDays() == null ? "" : expected.getRecurrenceDays();
            String expectedExcl = expected.getExcludedDates() == null ? "" : expected.getExcludedDates();
            String expectedComp = expected.getCompletedDates() == null ? "" : expected.getCompletedDates();
            String expectedRemType = expected.getReminderType() == null
                    ? TaskConstants.REMINDER_NONE : expected.getReminderType();
            String expectedRemUnit = expected.getReminderUnit() == null
                    ? TaskConstants.UNIT_DAYS : expected.getReminderUnit();

            assertAll(
                    () -> assertEquals(expected.getTitle(), actual.getTitle()),
                    () -> assertEquals(expected.getDescription(), actual.getDescription()),
                    () -> assertEquals(expected.getDateTime(), actual.getDateTime()),
                    () -> assertEquals(expected.isCompleted(), actual.isCompleted()),
                    () -> assertEquals(expected.getRecurrenceType(), actual.getRecurrenceType()),
                    () -> assertEquals(expected.getRecurrenceInterval(), actual.getRecurrenceInterval()),
                    () -> assertEquals(expectedRecDays, actual.getRecurrenceDays()),
                    () -> assertEquals(expectedExcl, actual.getExcludedDates()),
                    () -> assertEquals(expectedComp, actual.getCompletedDates()),
                    () -> assertEquals(expected.getEndType(), actual.getEndType()),
                    () -> assertEquals(expected.getEndDate(), actual.getEndDate()),
                    () -> assertEquals(expected.getEndOccurrences(), actual.getEndOccurrences()),
                    () -> assertEquals(expected.getBackgroundColor(), actual.getBackgroundColor()),
                    () -> assertEquals(expectedRemType, actual.getReminderType()),
                    () -> assertEquals(expected.getReminderInterval(), actual.getReminderInterval()),
                    () -> assertEquals(expectedRemUnit, actual.getReminderUnit())
            );
        }
    }
}
