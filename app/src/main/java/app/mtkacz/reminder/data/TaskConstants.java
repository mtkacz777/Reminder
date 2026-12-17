package app.mtkacz.reminder.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringDef;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Strongly typed domain constants and normalization helpers for {@link Task} fields.
 */
public final class TaskConstants {

    public static final String RECURRENCE_NONE = "NONE";
    public static final String RECURRENCE_DAILY = "DAILY";
    public static final String RECURRENCE_WEEKLY = "WEEKLY";
    public static final String RECURRENCE_MONTHLY = "MONTHLY";
    public static final String RECURRENCE_YEARLY = "YEARLY";

    @Retention(RetentionPolicy.SOURCE)
    @StringDef({
            RECURRENCE_NONE,
            RECURRENCE_DAILY,
            RECURRENCE_WEEKLY,
            RECURRENCE_MONTHLY,
            RECURRENCE_YEARLY
    })
    public @interface RecurrenceType {
    }

    public static final String END_FOREVER = "FOREVER";
    public static final String END_UNTIL_DATE = "UNTIL_DATE";
    public static final String END_AFTER_OCCURRENCES = "AFTER_OCCURRENCES";

    @Retention(RetentionPolicy.SOURCE)
    @StringDef({
            END_FOREVER,
            END_UNTIL_DATE,
            END_AFTER_OCCURRENCES
    })
    public @interface EndType {
    }

    public static final String REMINDER_NONE = "NONE";
    public static final String REMINDER_AT_TIME = "AT_TIME";
    public static final String REMINDER_5M_BEFORE = "5M_BEFORE";
    public static final String REMINDER_10M_BEFORE = "10M_BEFORE";
    public static final String REMINDER_15M_BEFORE = "15M_BEFORE";
    public static final String REMINDER_30M_BEFORE = "30M_BEFORE";
    public static final String REMINDER_1H_BEFORE = "1H_BEFORE";
    public static final String REMINDER_DAY_BEFORE = "DAY_BEFORE";
    public static final String REMINDER_WEEK_BEFORE = "WEEK_BEFORE";
    public static final String REMINDER_CUSTOM = "CUSTOM";

    @Retention(RetentionPolicy.SOURCE)
    @StringDef({
            REMINDER_NONE,
            REMINDER_AT_TIME,
            REMINDER_5M_BEFORE,
            REMINDER_10M_BEFORE,
            REMINDER_15M_BEFORE,
            REMINDER_30M_BEFORE,
            REMINDER_1H_BEFORE,
            REMINDER_DAY_BEFORE,
            REMINDER_WEEK_BEFORE,
            REMINDER_CUSTOM
    })
    public @interface ReminderType {
    }

    public static final String UNIT_MINUTES = "MINUTES";
    public static final String UNIT_HOURS = "HOURS";
    public static final String UNIT_DAYS = "DAYS";
    public static final String UNIT_WEEKS = "WEEKS";

    @Retention(RetentionPolicy.SOURCE)
    @StringDef({
            UNIT_MINUTES,
            UNIT_HOURS,
            UNIT_DAYS,
            UNIT_WEEKS
    })
    public @interface ReminderUnit {
    }

    private TaskConstants() {
    }

    public static boolean isRecurring(@Nullable String recurrenceType) {
        return recurrenceType != null && !RECURRENCE_NONE.equals(recurrenceType);
    }

    public static boolean hasReminder(@Nullable String reminderType) {
        return reminderType != null && !REMINDER_NONE.equals(reminderType);
    }

    @NonNull
    @RecurrenceType
    public static String normalizeRecurrenceType(@Nullable String type) {
        if (type == null) {
            return RECURRENCE_NONE;
        }
        return switch (type) {
            case RECURRENCE_DAILY -> RECURRENCE_DAILY;
            case RECURRENCE_WEEKLY -> RECURRENCE_WEEKLY;
            case RECURRENCE_MONTHLY -> RECURRENCE_MONTHLY;
            case RECURRENCE_YEARLY -> RECURRENCE_YEARLY;
            default -> RECURRENCE_NONE;
        };
    }

    @NonNull
    @EndType
    public static String normalizeEndType(@Nullable String endType) {
        if (endType == null) {
            return END_FOREVER;
        }
        return switch (endType) {
            case END_UNTIL_DATE -> END_UNTIL_DATE;
            case END_AFTER_OCCURRENCES -> END_AFTER_OCCURRENCES;
            default -> END_FOREVER;
        };
    }

    @NonNull
    @ReminderType
    public static String normalizeReminderType(@Nullable String reminderType) {
        if (reminderType == null) {
            return REMINDER_NONE;
        }
        return switch (reminderType) {
            case REMINDER_AT_TIME -> REMINDER_AT_TIME;
            case REMINDER_5M_BEFORE -> REMINDER_5M_BEFORE;
            case REMINDER_10M_BEFORE -> REMINDER_10M_BEFORE;
            case REMINDER_15M_BEFORE -> REMINDER_15M_BEFORE;
            case REMINDER_30M_BEFORE -> REMINDER_30M_BEFORE;
            case REMINDER_1H_BEFORE -> REMINDER_1H_BEFORE;
            case REMINDER_DAY_BEFORE -> REMINDER_DAY_BEFORE;
            case REMINDER_WEEK_BEFORE -> REMINDER_WEEK_BEFORE;
            case REMINDER_CUSTOM -> REMINDER_CUSTOM;
            default -> REMINDER_NONE;
        };
    }

    @NonNull
    @ReminderUnit
    public static String normalizeReminderUnit(@Nullable String reminderUnit) {
        if (reminderUnit == null) {
            return UNIT_DAYS;
        }
        return switch (reminderUnit) {
            case UNIT_MINUTES -> UNIT_MINUTES;
            case UNIT_HOURS -> UNIT_HOURS;
            case UNIT_WEEKS -> UNIT_WEEKS;
            default -> UNIT_DAYS;
        };
    }
}
