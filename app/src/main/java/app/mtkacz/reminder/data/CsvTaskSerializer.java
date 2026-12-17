package app.mtkacz.reminder.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Serializes and parses {@link Task} lists in the backward-compatible semicolon-delimited CSV format.
 */
public final class CsvTaskSerializer {

    public static final String CSV_HEADER =
            "title;description;dateTime;isCompleted;recurrenceType;recurrenceInterval;"
                    + "recurrenceDays;excludedDates;completedDates;endType;endDate;"
                    + "endOccurrences;backgroundColor;reminderType;reminderInterval;reminderUnit";

    private static final String[] CSV_BASE_COLUMNS = {
            "title", "description", "dateTime", "isCompleted", "recurrenceType",
            "recurrenceInterval", "recurrenceDays", "excludedDates", "completedDates",
            "endType", "endDate", "endOccurrences", "backgroundColor"
    };

    private static final String[] CSV_REMINDER_COLUMNS = {
            "reminderType", "reminderInterval", "reminderUnit"
    };

    private CsvTaskSerializer() {
    }

    /**
     * Serializes a list of tasks into a semicolon-delimited CSV document including the header row.
     *
     * @param tasks active tasks to export
     * @return UTF-8 compatible CSV text representation
     */
    @NonNull
    public static String serialize(@NonNull List<Task> tasks) {
        StringBuilder sb = new StringBuilder();
        sb.append(CSV_HEADER).append('\n');
        for (Task t : tasks) {
            String recType = t.getRecurrenceType() != null && !t.getRecurrenceType().isEmpty()
                    ? t.getRecurrenceType()
                    : TaskConstants.RECURRENCE_NONE;
            String endType = t.getEndType() != null && !t.getEndType().isEmpty()
                    ? t.getEndType()
                    : TaskConstants.END_FOREVER;
            String reminderType = t.getReminderType() != null && !t.getReminderType().isEmpty()
                    ? t.getReminderType()
                    : TaskConstants.REMINDER_NONE;
            String reminderUnit = t.getReminderUnit() != null && !t.getReminderUnit().isEmpty()
                    ? t.getReminderUnit()
                    : TaskConstants.UNIT_DAYS;

            sb.append(escapeField(t.getTitle())).append(';')
                    .append(escapeField(t.getDescription())).append(';')
                    .append(t.getDateTime()).append(';')
                    .append(t.isCompleted()).append(';')
                    .append(recType).append(';')
                    .append(t.getRecurrenceInterval()).append(';')
                    .append(escapeField(t.getRecurrenceDays())).append(';')
                    .append(escapeField(t.getExcludedDates())).append(';')
                    .append(escapeField(t.getCompletedDates())).append(';')
                    .append(endType).append(';')
                    .append(t.getEndDate()).append(';')
                    .append(t.getEndOccurrences()).append(';')
                    .append(t.getBackgroundColor()).append(';')
                    .append(reminderType).append(';')
                    .append(t.getReminderInterval()).append(';')
                    .append(reminderUnit).append('\n');
        }
        return sb.toString();
    }

    /**
     * Parses tasks from a semicolon-delimited CSV stream, supporting both the current 16-column
     * schema (with reminder fields) and legacy 13-column exports.
     *
     * @param reader buffered character stream positioned at the CSV header row
     * @return list of parsed {@link Task} entities ready for repository import
     * @throws IOException              if reading from {@code reader} fails
     * @throws IllegalArgumentException if the header is invalid or any row is malformed
     */
    @NonNull
    public static List<Task> parse(@NonNull BufferedReader reader) throws IOException {
        String headerLine = reader.readLine();
        if (!isValidHeader(headerLine)) {
            throw new IllegalArgumentException("Invalid CSV header");
        }

        List<Task> parsedTasks = new ArrayList<>();
        String line;
        while ((line = reader.readLine()) != null) {
            String normalizedLine = line.replace("\r", "");
            if (normalizedLine.trim().isEmpty()) {
                continue;
            }
            String[] parts = normalizedLine.split(";", -1);
            if (parts.length < CSV_BASE_COLUMNS.length) {
                throw new IllegalArgumentException(
                        "Malformed CSV row: expected at least " + CSV_BASE_COLUMNS.length
                                + " columns, got " + parts.length);
            }

            String title = unescapeField(parts[0]);
            String description = unescapeField(parts[1]);
            long dateTime = Long.parseLong(parts[2].trim());
            boolean completed = Boolean.parseBoolean(parts[3].trim());
            String recTypeRaw = parts[4].trim();
            String recType = recTypeRaw.isEmpty() ? TaskConstants.RECURRENCE_NONE : recTypeRaw;
            int recInterval = Math.max(1, Integer.parseInt(parts[5].trim()));

            Task task = new Task(title, description, dateTime, recType, recInterval);
            task.setCompleted(completed);
            task.setRecurrenceDays(unescapeField(parts[6]));
            task.setExcludedDates(unescapeField(parts[7]));
            task.setCompletedDates(unescapeField(parts[8]));
            String endTypeRaw = parts[9].trim();
            task.setEndType(endTypeRaw.isEmpty() ? TaskConstants.END_FOREVER : endTypeRaw);
            task.setEndDate(Long.parseLong(parts[10].trim()));
            task.setEndOccurrences(Integer.parseInt(parts[11].trim()));
            task.setBackgroundColor(Integer.parseInt(parts[12].trim()));

            if (parts.length >= CSV_BASE_COLUMNS.length + CSV_REMINDER_COLUMNS.length) {
                String remType = parts[13].trim();
                String remInterval = parts[14].trim();
                String remUnit = parts[15].trim();
                task.setReminderType(remType.isEmpty() ? TaskConstants.REMINDER_NONE : remType);
                task.setReminderInterval(remInterval.isEmpty() ? 0 : Integer.parseInt(remInterval));
                task.setReminderUnit(remUnit.isEmpty() ? TaskConstants.UNIT_DAYS : remUnit);
            } else {
                task.setReminderType(TaskConstants.REMINDER_NONE);
                task.setReminderInterval(0);
                task.setReminderUnit(TaskConstants.UNIT_DAYS);
            }
            parsedTasks.add(task);
        }
        return parsedTasks;
    }

    /**
     * Checks whether a CSV header line matches either the 13-column legacy schema or the full
     * 16-column schema (ignoring an optional UTF-8 BOM and case differences).
     */
    public static boolean isValidHeader(@Nullable String headerLine) {
        if (headerLine == null) {
            return false;
        }
        String cleaned = headerLine;
        if (cleaned.startsWith("\uFEFF")) {
            cleaned = cleaned.substring(1);
        }
        cleaned = cleaned.replace("\r", "").trim();
        if (cleaned.isEmpty()) {
            return false;
        }
        String[] columns = cleaned.split(";", -1);
        if (columns.length != CSV_BASE_COLUMNS.length
                && columns.length < CSV_BASE_COLUMNS.length + CSV_REMINDER_COLUMNS.length) {
            return false;
        }
        for (int i = 0; i < CSV_BASE_COLUMNS.length; i++) {
            if (!CSV_BASE_COLUMNS[i].equalsIgnoreCase(columns[i].trim())) {
                return false;
            }
        }
        if (columns.length >= CSV_BASE_COLUMNS.length + CSV_REMINDER_COLUMNS.length) {
            for (int i = 0; i < CSV_REMINDER_COLUMNS.length; i++) {
                String actual = columns[CSV_BASE_COLUMNS.length + i].trim();
                if (!CSV_REMINDER_COLUMNS[i].equalsIgnoreCase(actual)) {
                    return false;
                }
            }
        }
        return true;
    }

    @NonNull
    public static String escapeField(@Nullable String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\r\n", "\n")
                .replace("\r", "\n")
                .replace(";", "[semic]")
                .replace("\n", "[newline]");
    }

    @NonNull
    public static String unescapeField(@Nullable String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\r", "")
                .replace("[semic]", ";")
                .replace("[newline]", "\n");
    }
}
