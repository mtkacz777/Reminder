package app.mtkacz.reminder.util;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.PluralsRes;
import androidx.annotation.VisibleForTesting;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;

/**
 * Domain utility for recurrence rule evaluation, next-occurrence resolution, per-occurrence
 * completion/exclusion CSV sets, and localized recurrence/reminder descriptions built on {@code java.time}.
 *
 * <p>Supports {@code DAILY}, {@code WEEKLY} (multi-weekday masks), {@code MONTHLY}, and {@code YEARLY}
 * schedules with {@code FOREVER}, {@code UNTIL_DATE}, and {@code AFTER_OCCURRENCES} termination modes,
 * as well as {@link PreparedRecurringTask} pre-parsing for fast multi-day calendar range queries.
 */
public final class RecurrenceUtils {

    // Stored day-of-week codes matching java.util.Calendar constants (1 = Sunday .. 7 = Saturday)
    // preserved for backward compatibility with Room, CSV exports, and Google Drive sync payloads.
    public static final int DAY_SUNDAY = 1;
    public static final int DAY_MONDAY = 2;
    public static final int DAY_TUESDAY = 3;
    public static final int DAY_WEDNESDAY = 4;
    public static final int DAY_THURSDAY = 5;
    public static final int DAY_FRIDAY = 6;
    public static final int DAY_SATURDAY = 7;

    private static final long MAX_SEARCH_YEARS = 100L;

    private RecurrenceUtils() {
    }

    /**
     * Pre-parsed recurring task descriptor allowing repeated per-day checks without
     * re-parsing CSV date lists or weekday tokens inside loops.
     */
    public static final class PreparedRecurringTask {
        private final Task task;
        private final ZoneId zoneId;
        private final LocalDate startDate;
        private final LocalTime targetTime;
        private final String recurrenceType;
        private final int interval;
        @Nullable
        private final Set<DayOfWeek> weeklyDays;
        private final String endType;
        @Nullable
        private final LocalDate untilDate;
        private final int endOccurrences;
        private final Set<LocalDate> excludedDates;
        private final Set<LocalDate> completedDates;

        private PreparedRecurringTask(@NonNull Task task, @NonNull ZoneId zoneId) {
            this.task = task;
            this.zoneId = zoneId;
            ZonedDateTime startZdt = Instant.ofEpochMilli(task.getDateTime()).atZone(zoneId);
            this.startDate = startZdt.toLocalDate();
            this.targetTime = startZdt.toLocalTime().truncatedTo(ChronoUnit.MINUTES);
            this.recurrenceType = TaskConstants.normalizeRecurrenceType(task.getRecurrenceType());
            this.interval = Math.max(1, task.getRecurrenceInterval());
            this.weeklyDays = TaskConstants.RECURRENCE_WEEKLY.equals(this.recurrenceType)
                    ? parseSelectedDaysOfWeek(task.getRecurrenceDays(), startDate.getDayOfWeek())
                    : null;
            this.endType = TaskConstants.normalizeEndType(task.getEndType());
            this.untilDate = TaskConstants.END_UNTIL_DATE.equals(this.endType)
                    ? toLocalDate(task.getEndDate(), zoneId)
                    : null;
            this.endOccurrences = task.getEndOccurrences();
            String excludedCsv = task.getExcludedDates();
            this.excludedDates = (excludedCsv != null && !excludedCsv.isEmpty())
                    ? Set.copyOf(parseDateSet(excludedCsv, zoneId))
                    : Set.of();
            String completedCsv = task.getCompletedDates();
            this.completedDates = (completedCsv != null && !completedCsv.isEmpty())
                    ? Set.copyOf(parseDateSet(completedCsv, zoneId))
                    : Set.of();
        }

        @NonNull
        public Task getTask() {
            return task;
        }

        public boolean occursOn(@Nullable LocalDate targetDate) {
            if (targetDate == null || excludedDates.contains(targetDate)) {
                return false;
            }
            if (targetDate.isBefore(startDate)) {
                return false;
            }
            if (untilDate != null && targetDate.isAfter(untilDate)) {
                return false;
            }
            if (TaskConstants.RECURRENCE_NONE.equals(recurrenceType)) {
                return startDate.equals(targetDate);
            }
            long occurrenceIndex = calculateOccurrenceIndex(
                    recurrenceType,
                    interval,
                    weeklyDays,
                    null,
                    startDate,
                    targetDate
            );
            if (occurrenceIndex != -1L) {
                if (TaskConstants.END_AFTER_OCCURRENCES.equals(endType)) {
                    return occurrenceIndex < endOccurrences;
                }
                return true;
            }
            return false;
        }

        @NonNull
        public Task createOccurrence(@NonNull LocalDate targetDate) {
            return createOccurrence(targetDate, this.zoneId);
        }

        @NonNull
        public Task createOccurrence(@NonNull LocalDate targetDate, @NonNull ZoneId zoneId) {
            boolean isDone = completedDates.contains(targetDate);
            return task.createOccurrence(targetDate, targetTime, zoneId, isDone);
        }
    }

    @NonNull
    public static PreparedRecurringTask prepareRecurringTask(@NonNull Task task, @NonNull ZoneId zoneId) {
        return new PreparedRecurringTask(task, zoneId);
    }

    public static boolean isTaskOccurringOn(@Nullable Task task, @Nullable LocalDate targetDate) {
        return isTaskOccurringOn(task, targetDate, ZoneId.systemDefault());
    }

    @VisibleForTesting
    static boolean isTaskOccurringOn(
            @Nullable Task task,
            @Nullable LocalDate targetDate,
            @NonNull ZoneId zoneId
    ) {
        if (task == null || targetDate == null) {
            return false;
        }

        // 1. Check excluded dates
        if (task.getExcludedDates() != null && !task.getExcludedDates().isEmpty()) {
            if (parseDateSet(task.getExcludedDates(), zoneId).contains(targetDate)) {
                return false;
            }
        }

        LocalDate startDate = toLocalDate(task.getDateTime(), zoneId);

        // 2. Check if target date is before start date
        if (targetDate.isBefore(startDate)) {
            return false;
        }

        // 3. Check end date condition
        if (TaskConstants.END_UNTIL_DATE.equals(task.getEndType())) {
            LocalDate endLocalDate = toLocalDate(task.getEndDate(), zoneId);
            if (targetDate.isAfter(endLocalDate)) {
                return false;
            }
        }

        String recurrenceType = task.getRecurrenceType();
        if (recurrenceType == null || TaskConstants.RECURRENCE_NONE.equals(recurrenceType)) {
            return startDate.equals(targetDate);
        }

        int interval = Math.max(1, task.getRecurrenceInterval());
        long occurrenceIndex = calculateOccurrenceIndex(
                recurrenceType,
                interval,
                null,
                task.getRecurrenceDays(),
                startDate,
                targetDate
        );

        // 4. Check end condition (number of occurrences)
        if (occurrenceIndex != -1L) {
            if (TaskConstants.END_AFTER_OCCURRENCES.equals(task.getEndType())) {
                return occurrenceIndex < task.getEndOccurrences();
            }
            return true;
        }

        return false;
    }

    private static long calculateOccurrenceIndex(
            @NonNull String recurrenceType,
            int interval,
            @Nullable Set<DayOfWeek> preParsedWeeklyDays,
            @Nullable String recurrenceDays,
            @NonNull LocalDate startDate,
            @NonNull LocalDate targetDate
    ) {
        return switch (recurrenceType) {
            case TaskConstants.RECURRENCE_DAILY -> {
                long diffDays = ChronoUnit.DAYS.between(startDate, targetDate);
                yield (diffDays >= 0 && diffDays % interval == 0) ? (diffDays / interval) : -1L;
            }
            case TaskConstants.RECURRENCE_WEEKLY -> {
                Set<DayOfWeek> selectedDays = preParsedWeeklyDays != null
                        ? preParsedWeeklyDays
                        : parseSelectedDaysOfWeek(recurrenceDays, startDate.getDayOfWeek());
                yield calculateWeeklyOccurrenceIndex(interval, selectedDays, startDate, targetDate);
            }
            case TaskConstants.RECURRENCE_MONTHLY -> {
                if (startDate.getDayOfMonth() == targetDate.getDayOfMonth()) {
                    long diffMonths = ChronoUnit.MONTHS.between(
                            YearMonth.from(startDate),
                            YearMonth.from(targetDate)
                    );
                    if (diffMonths >= 0 && diffMonths % interval == 0) {
                        yield diffMonths / interval;
                    }
                }
                yield -1L;
            }
            case TaskConstants.RECURRENCE_YEARLY -> {
                if (startDate.getMonthValue() == targetDate.getMonthValue()
                        && startDate.getDayOfMonth() == targetDate.getDayOfMonth()) {
                    long diffYears = targetDate.getYear() - startDate.getYear();
                    if (diffYears >= 0 && diffYears % interval == 0) {
                        yield diffYears / interval;
                    }
                }
                yield -1L;
            }
            default -> -1L;
        };
    }

    private static long calculateWeeklyOccurrenceIndex(
            int interval,
            @NonNull Set<DayOfWeek> selectedDays,
            @NonNull LocalDate startDate,
            @NonNull LocalDate targetDate
    ) {
        if (selectedDays.isEmpty() || !selectedDays.contains(targetDate.getDayOfWeek())) {
            return -1L;
        }
        LocalDate startWeekMonday = startDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate targetWeekMonday = targetDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        long calendarWeeksDiff = ChronoUnit.WEEKS.between(startWeekMonday, targetWeekMonday);
        if (calendarWeeksDiff < 0 || calendarWeeksDiff % interval != 0) {
            return -1L;
        }

        long activeWeekNumber = calendarWeeksDiff / interval;
        int startDow = startDate.getDayOfWeek().getValue();
        int targetDow = targetDate.getDayOfWeek().getValue();
        if (activeWeekNumber == 0) {
            long beforeInStartWeek = 0;
            for (DayOfWeek day : selectedDays) {
                int dow = day.getValue();
                if (dow >= startDow && dow < targetDow) {
                    beforeInStartWeek++;
                }
            }
            return beforeInStartWeek;
        }

        long firstWeekCount = 0;
        long beforeInTargetWeek = 0;
        for (DayOfWeek day : selectedDays) {
            int dow = day.getValue();
            if (dow >= startDow) {
                firstWeekCount++;
            }
            if (dow < targetDow) {
                beforeInTargetWeek++;
            }
        }
        return firstWeekCount
                + (activeWeekNumber - 1) * selectedDays.size()
                + beforeInTargetWeek;
    }

    @NonNull
    public static String getRecurrenceSummary(@NonNull Context context, @NonNull Task task) {
        String type = task.getRecurrenceType();
        if (type == null || TaskConstants.RECURRENCE_NONE.equals(type)) {
            return context.getString(R.string.recurrence_none);
        }

        int interval = task.getRecurrenceInterval();
        String days = task.getRecurrenceDays();

        // Check if it's a simple recurrence
        if (interval <= 1 && (days == null || days.trim().isEmpty())) {
            String simpleSummary = switch (type) {
                case TaskConstants.RECURRENCE_DAILY -> context.getString(R.string.recurrence_daily);
                case TaskConstants.RECURRENCE_WEEKLY -> context.getString(R.string.recurrence_weekly);
                case TaskConstants.RECURRENCE_MONTHLY -> context.getString(R.string.recurrence_monthly);
                case TaskConstants.RECURRENCE_YEARLY -> context.getString(R.string.recurrence_yearly);
                default -> null;
            };
            if (simpleSummary != null) {
                return simpleSummary;
            }
        }

        int safeInterval = Math.max(1, interval);
        String summary = context.getResources().getQuantityString(
                getRecurrencePluralsResId(type), safeInterval, safeInterval);
        if (days != null && !days.trim().isEmpty()) {
            if (TaskConstants.RECURRENCE_WEEKLY.equals(type)) {
                String[] dayArray = days.split(",");
                List<String> dayNames = new ArrayList<>();
                for (String d : dayArray) {
                    try {
                        int dayInt = Integer.parseInt(d.trim());
                        switch (dayInt) {
                            case DAY_MONDAY -> dayNames.add(context.getString(R.string.day_mon_cap_abbr));
                            case DAY_TUESDAY -> dayNames.add(context.getString(R.string.day_tue_cap_abbr));
                            case DAY_WEDNESDAY -> dayNames.add(context.getString(R.string.day_wed_cap_abbr));
                            case DAY_THURSDAY -> dayNames.add(context.getString(R.string.day_thu_cap_abbr));
                            case DAY_FRIDAY -> dayNames.add(context.getString(R.string.day_fri_cap_abbr));
                            case DAY_SATURDAY -> dayNames.add(context.getString(R.string.day_sat_cap_abbr));
                            case DAY_SUNDAY -> dayNames.add(context.getString(R.string.day_sun_cap_abbr));
                            default -> { /* Ignore invalid day code */ }
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (!dayNames.isEmpty()) {
                    summary += " (" + String.join(", ", dayNames) + ")";
                }
            } else {
                summary += " (" + context.getString(R.string.recurrence_selected_days) + ")";
            }
        }
        return summary;
    }

    @VisibleForTesting
    @PluralsRes
    static int getRecurrencePluralsResId(@Nullable String recurrenceType) {
        if (recurrenceType == null) {
            return R.plurals.recurrence_every_years;
        }
        return switch (recurrenceType) {
            case TaskConstants.RECURRENCE_DAILY -> R.plurals.recurrence_every_days;
            case TaskConstants.RECURRENCE_WEEKLY -> R.plurals.recurrence_every_weeks;
            case TaskConstants.RECURRENCE_MONTHLY -> R.plurals.recurrence_every_months;
            default -> R.plurals.recurrence_every_years;
        };
    }

    @VisibleForTesting
    @PluralsRes
    static int getReminderPluralsResId(@Nullable String reminderUnit) {
        if (reminderUnit == null) {
            return R.plurals.notify_custom_days_before;
        }
        return switch (reminderUnit) {
            case TaskConstants.UNIT_MINUTES -> R.plurals.notify_custom_minutes_before;
            case TaskConstants.UNIT_HOURS -> R.plurals.notify_custom_hours_before;
            case TaskConstants.UNIT_WEEKS -> R.plurals.notify_custom_weeks_before;
            default -> R.plurals.notify_custom_days_before;
        };
    }

    public static long getNextOccurrence(@Nullable Task task, long fromMillis) {
        return getNextOccurrence(task, fromMillis, ZoneId.systemDefault());
    }

    @VisibleForTesting
    static long getNextOccurrence(@Nullable Task task, long fromMillis, @NonNull ZoneId zoneId) {
        if (task == null || task.isCompleted()) {
            return -1L;
        }

        ZonedDateTime startZdt = Instant.ofEpochMilli(task.getDateTime()).atZone(zoneId);
        LocalDate startDate = startZdt.toLocalDate();
        LocalTime targetTime = startZdt.toLocalTime().truncatedTo(ChronoUnit.MINUTES);
        Set<LocalDate> excludedDates = parseDateSet(task.getExcludedDates(), zoneId);

        String recurrenceType = task.getRecurrenceType();
        if (recurrenceType == null || TaskConstants.RECURRENCE_NONE.equals(recurrenceType)) {
            if (excludedDates.contains(startDate)) {
                return -1L;
            }
            if (TaskConstants.END_UNTIL_DATE.equals(task.getEndType())) {
                LocalDate untilDate = toLocalDate(task.getEndDate(), zoneId);
                if (startDate.isAfter(untilDate)) {
                    return -1L;
                }
            }
            long candidateMillis = occurrenceMillis(startDate, targetTime, zoneId);
            return candidateMillis > fromMillis ? candidateMillis : -1L;
        }

        String endType = task.getEndType();
        LocalDate untilDate = TaskConstants.END_UNTIL_DATE.equals(endType)
                ? toLocalDate(task.getEndDate(), zoneId)
                : null;
        if (untilDate != null && untilDate.isBefore(startDate)) {
            return -1L;
        }

        boolean hasLimit = TaskConstants.END_AFTER_OCCURRENCES.equals(endType);
        int maxOccurrences = hasLimit ? task.getEndOccurrences() : -1;
        if (hasLimit && maxOccurrences <= 0) {
            return -1L;
        }

        LocalDate fromDate = toLocalDate(fromMillis, zoneId);
        LocalDate searchStartDate = fromDate.isAfter(startDate) ? fromDate : startDate;
        LocalDate maxHorizonDate = searchStartDate.plusYears(MAX_SEARCH_YEARS);
        LocalDate effectiveEndDate = (untilDate != null && untilDate.isBefore(maxHorizonDate))
                ? untilDate
                : maxHorizonDate;
        if (searchStartDate.isAfter(effectiveEndDate)) {
            return -1L;
        }

        int interval = Math.max(1, task.getRecurrenceInterval());
        Set<LocalDate> completedDates = parseDateSet(task.getCompletedDates(), zoneId);

        return switch (recurrenceType) {
            case TaskConstants.RECURRENCE_DAILY -> findNextDailyOccurrence(
                    startDate, targetTime, zoneId, fromMillis, searchStartDate, effectiveEndDate,
                    interval, hasLimit, maxOccurrences, excludedDates, completedDates
            );
            case TaskConstants.RECURRENCE_WEEKLY -> findNextWeeklyOccurrence(
                    startDate, targetTime, zoneId, fromMillis, searchStartDate, effectiveEndDate,
                    interval, task.getRecurrenceDays(), hasLimit, maxOccurrences, excludedDates, completedDates
            );
            case TaskConstants.RECURRENCE_MONTHLY -> findNextMonthlyOccurrence(
                    startDate, targetTime, zoneId, fromMillis, searchStartDate, effectiveEndDate,
                    interval, hasLimit, maxOccurrences, excludedDates, completedDates
            );
            case TaskConstants.RECURRENCE_YEARLY -> findNextYearlyOccurrence(
                    startDate, targetTime, zoneId, fromMillis, searchStartDate, effectiveEndDate,
                    interval, hasLimit, maxOccurrences, excludedDates, completedDates
            );
            default -> -1L;
        };
    }

    private static long ceilDiv(long value, int divisor) {
        return (value % divisor == 0) ? (value / divisor) : (value / divisor + 1L);
    }

    private static boolean isCandidateEligible(
            @NonNull LocalDate candidate,
            long candidateMillis,
            long fromMillis,
            @NonNull Set<LocalDate> excludedDates,
            @NonNull Set<LocalDate> completedDates
    ) {
        return candidateMillis > fromMillis
                && !excludedDates.contains(candidate)
                && !completedDates.contains(candidate);
    }

    private static long findNextDailyOccurrence(
            @NonNull LocalDate startDate,
            @NonNull LocalTime targetTime,
            @NonNull ZoneId zoneId,
            long fromMillis,
            @NonNull LocalDate searchStartDate,
            @NonNull LocalDate effectiveEndDate,
            int interval,
            boolean hasLimit,
            int maxOccurrences,
            @NonNull Set<LocalDate> excludedDates,
            @NonNull Set<LocalDate> completedDates
    ) {
        long diffDays = ChronoUnit.DAYS.between(startDate, searchStartDate);
        long maxK = ChronoUnit.DAYS.between(startDate, effectiveEndDate) / interval;
        long k = ceilDiv(diffDays, interval);

        while (k <= maxK && (!hasLimit || k < maxOccurrences)) {
            LocalDate candidate = startDate.plusDays(k * interval);
            long candidateMillis = occurrenceMillis(candidate, targetTime, zoneId);
            if (isCandidateEligible(candidate, candidateMillis, fromMillis, excludedDates, completedDates)) {
                return candidateMillis;
            }
            k++;
        }
        return -1L;
    }

    private static long findNextWeeklyOccurrence(
            @NonNull LocalDate startDate,
            @NonNull LocalTime targetTime,
            @NonNull ZoneId zoneId,
            long fromMillis,
            @NonNull LocalDate searchStartDate,
            @NonNull LocalDate effectiveEndDate,
            int interval,
            @Nullable String recurrenceDays,
            boolean hasLimit,
            int maxOccurrences,
            @NonNull Set<LocalDate> excludedDates,
            @NonNull Set<LocalDate> completedDates
    ) {
        Set<DayOfWeek> selectedDays = parseSelectedDaysOfWeek(recurrenceDays, startDate.getDayOfWeek());
        if (selectedDays.isEmpty()) {
            return -1L;
        }

        LocalDate startWeekMonday = startDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate searchWeekMonday = searchStartDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate endWeekMonday = effectiveEndDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        long maxActiveWeek = ChronoUnit.WEEKS.between(startWeekMonday, endWeekMonday) / interval;
        long weeksDiff = ChronoUnit.WEEKS.between(startWeekMonday, searchWeekMonday);
        long activeWeek = ceilDiv(weeksDiff, interval);

        int startDow = startDate.getDayOfWeek().getValue();
        long firstWeekCount = 0;
        for (DayOfWeek day : selectedDays) {
            if (day.getValue() >= startDow) {
                firstWeekCount++;
            }
        }

        while (activeWeek <= maxActiveWeek) {
            LocalDate weekMonday = startWeekMonday.plusWeeks(activeWeek * interval);
            long baseIndex = (activeWeek == 0)
                    ? 0L
                    : firstWeekCount + (activeWeek - 1L) * selectedDays.size();
            if (hasLimit && baseIndex >= maxOccurrences) {
                return -1L;
            }

            long indexInWeek = 0;
            for (DayOfWeek day : selectedDays) {
                if (activeWeek == 0 && day.getValue() < startDow) {
                    continue;
                }
                long occIndex = baseIndex + indexInWeek++;
                if (hasLimit && occIndex >= maxOccurrences) {
                    return -1L;
                }
                LocalDate candidate = weekMonday.plusDays(day.getValue() - 1L);
                if (candidate.isAfter(effectiveEndDate)) {
                    return -1L;
                }
                if (candidate.isBefore(searchStartDate)) {
                    continue;
                }
                long candidateMillis = occurrenceMillis(candidate, targetTime, zoneId);
                if (isCandidateEligible(candidate, candidateMillis, fromMillis, excludedDates, completedDates)) {
                    return candidateMillis;
                }
            }
            activeWeek++;
        }
        return -1L;
    }

    private static long findNextMonthlyOccurrence(
            @NonNull LocalDate startDate,
            @NonNull LocalTime targetTime,
            @NonNull ZoneId zoneId,
            long fromMillis,
            @NonNull LocalDate searchStartDate,
            @NonNull LocalDate effectiveEndDate,
            int interval,
            boolean hasLimit,
            int maxOccurrences,
            @NonNull Set<LocalDate> excludedDates,
            @NonNull Set<LocalDate> completedDates
    ) {
        YearMonth startYm = YearMonth.from(startDate);
        YearMonth searchYm = YearMonth.from(searchStartDate);
        YearMonth endYm = YearMonth.from(effectiveEndDate);
        int targetDay = startDate.getDayOfMonth();

        long diffMonths = ChronoUnit.MONTHS.between(startYm, searchYm);
        long maxK = ChronoUnit.MONTHS.between(startYm, endYm) / interval;
        long k = ceilDiv(diffMonths, interval);

        while (k <= maxK && (!hasLimit || k < maxOccurrences)) {
            YearMonth ym = startYm.plusMonths(k * interval);
            if (targetDay <= ym.lengthOfMonth()) {
                LocalDate candidate = ym.atDay(targetDay);
                if (candidate.isAfter(effectiveEndDate)) {
                    return -1L;
                }
                if (!candidate.isBefore(searchStartDate)) {
                    long candidateMillis = occurrenceMillis(candidate, targetTime, zoneId);
                    if (isCandidateEligible(candidate, candidateMillis, fromMillis, excludedDates, completedDates)) {
                        return candidateMillis;
                    }
                }
            }
            k++;
        }
        return -1L;
    }

    private static long findNextYearlyOccurrence(
            @NonNull LocalDate startDate,
            @NonNull LocalTime targetTime,
            @NonNull ZoneId zoneId,
            long fromMillis,
            @NonNull LocalDate searchStartDate,
            @NonNull LocalDate effectiveEndDate,
            int interval,
            boolean hasLimit,
            int maxOccurrences,
            @NonNull Set<LocalDate> excludedDates,
            @NonNull Set<LocalDate> completedDates
    ) {
        int startYear = startDate.getYear();
        int targetMonth = startDate.getMonthValue();
        int targetDay = startDate.getDayOfMonth();

        long diffYears = searchStartDate.getYear() - startYear;
        long maxK = (effectiveEndDate.getYear() - startYear) / interval;
        long k = ceilDiv(diffYears, interval);

        while (k <= maxK && (!hasLimit || k < maxOccurrences)) {
            int year = (int) (startYear + k * interval);
            YearMonth ym = YearMonth.of(year, targetMonth);
            if (targetDay <= ym.lengthOfMonth()) {
                LocalDate candidate = LocalDate.of(year, targetMonth, targetDay);
                if (candidate.isAfter(effectiveEndDate)) {
                    return -1L;
                }
                if (!candidate.isBefore(searchStartDate)) {
                    long candidateMillis = occurrenceMillis(candidate, targetTime, zoneId);
                    if (isCandidateEligible(candidate, candidateMillis, fromMillis, excludedDates, completedDates)) {
                        return candidateMillis;
                    }
                }
            }
            k++;
        }
        return -1L;
    }

    @Nullable
    public static String getReminderText(@NonNull Context context, @NonNull Task task) {
        String reminderType = task.getReminderType();
        if (reminderType == null || TaskConstants.REMINDER_NONE.equals(reminderType)) {
            return null;
        }

        return switch (reminderType) {
            case TaskConstants.REMINDER_AT_TIME -> context.getString(R.string.notify_at_time);
            case TaskConstants.REMINDER_5M_BEFORE -> context.getString(R.string.notify_5m_before);
            case TaskConstants.REMINDER_10M_BEFORE -> context.getString(R.string.notify_10m_before);
            case TaskConstants.REMINDER_15M_BEFORE -> context.getString(R.string.notify_15m_before);
            case TaskConstants.REMINDER_30M_BEFORE -> context.getString(R.string.notify_30m_before);
            case TaskConstants.REMINDER_1H_BEFORE -> context.getString(R.string.notify_1h_before);
            case TaskConstants.REMINDER_DAY_BEFORE -> context.getString(R.string.notify_day_before);
            case TaskConstants.REMINDER_WEEK_BEFORE -> context.getString(R.string.notify_week_before);
            case TaskConstants.REMINDER_CUSTOM -> {
                int safeInterval = Math.max(1, task.getReminderInterval());
                yield context.getResources().getQuantityString(
                        getReminderPluralsResId(task.getReminderUnit()), safeInterval, safeInterval);
            }
            default -> null;
        };
    }

    public static boolean isOccurrenceCompleted(@Nullable Task task, long dateMillis) {
        if (task == null) {
            return false;
        }
        String recurrenceType = task.getRecurrenceType();
        if (recurrenceType == null || TaskConstants.RECURRENCE_NONE.equals(recurrenceType)) {
            return task.isCompleted();
        }
        return isOccurrenceCompleted(task, toLocalDate(dateMillis, ZoneId.systemDefault()), ZoneId.systemDefault());
    }

    public static boolean isOccurrenceCompleted(@Nullable Task task, @Nullable LocalDate date) {
        return isOccurrenceCompleted(task, date, ZoneId.systemDefault());
    }

    public static boolean isOccurrenceCompleted(
            @Nullable Task task,
            @Nullable LocalDate date,
            @NonNull ZoneId zoneId
    ) {
        if (task == null) {
            return false;
        }
        String recurrenceType = task.getRecurrenceType();
        if (recurrenceType == null || TaskConstants.RECURRENCE_NONE.equals(recurrenceType)) {
            return task.isCompleted();
        }
        if (date == null || task.getCompletedDates() == null || task.getCompletedDates().isEmpty()) {
            return false;
        }
        return parseDateSet(task.getCompletedDates(), zoneId).contains(date);
    }

    @NonNull
    public static String addDateToCsv(@Nullable String csv, long dateMillis) {
        ZoneId zoneId = ZoneId.systemDefault();
        return addDateToCsv(csv, toLocalDate(dateMillis, zoneId), zoneId);
    }

    @NonNull
    public static String addDateToCsv(@Nullable String csv, @NonNull LocalDate date) {
        return addDateToCsv(csv, date, ZoneId.systemDefault());
    }

    @VisibleForTesting
    @NonNull
    static String addDateToCsv(@Nullable String csv, @NonNull LocalDate date, @NonNull ZoneId zoneId) {
        Set<LocalDate> dates = parseDateSet(csv, zoneId);
        dates.add(date);
        return formatDateSet(dates);
    }

    @NonNull
    public static String removeDateFromCsv(@Nullable String csv, long dateMillis) {
        ZoneId zoneId = ZoneId.systemDefault();
        return removeDateFromCsv(csv, toLocalDate(dateMillis, zoneId), zoneId);
    }

    @NonNull
    public static String removeDateFromCsv(@Nullable String csv, @NonNull LocalDate date) {
        return removeDateFromCsv(csv, date, ZoneId.systemDefault());
    }

    @VisibleForTesting
    @NonNull
    static String removeDateFromCsv(@Nullable String csv, @NonNull LocalDate date, @NonNull ZoneId zoneId) {
        Set<LocalDate> dates = parseDateSet(csv, zoneId);
        dates.remove(date);
        return formatDateSet(dates);
    }

    @NonNull
    public static String mergeDateCsvUnion(@Nullable String csvA, @Nullable String csvB) {
        return mergeDateCsvUnion(csvA, csvB, ZoneId.systemDefault());
    }

    @VisibleForTesting
    @NonNull
    static String mergeDateCsvUnion(
            @Nullable String csvA,
            @Nullable String csvB,
            @NonNull ZoneId zoneId
    ) {
        Set<LocalDate> merged = parseDateSet(csvA, zoneId);
        merged.addAll(parseDateSet(csvB, zoneId));
        return formatDateSet(merged);
    }

    @NonNull
    public static String normalizeDateCsv(@Nullable String csv) {
        return normalizeDateCsv(csv, ZoneId.systemDefault());
    }

    @VisibleForTesting
    @NonNull
    static String normalizeDateCsv(@Nullable String csv, @NonNull ZoneId zoneId) {
        return formatDateSet(parseDateSet(csv, zoneId));
    }

    @NonNull
    public static Set<LocalDate> parseDateSet(@Nullable String csv) {
        return parseDateSet(csv, ZoneId.systemDefault());
    }

    @VisibleForTesting
    @NonNull
    static Set<LocalDate> parseDateSet(@Nullable String csv, @NonNull ZoneId zoneId) {
        Set<LocalDate> set = new TreeSet<>();
        if (csv != null && !csv.isEmpty()) {
            for (String part : csv.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    LocalDate parsed = parseDateToken(trimmed, zoneId);
                    if (parsed != null) {
                        set.add(parsed);
                    }
                }
            }
        }
        return set;
    }

    @Nullable
    private static LocalDate parseDateToken(@NonNull String trimmed, @NonNull ZoneId zoneId) {
        try {
            if (trimmed.length() == 10 && trimmed.charAt(4) == '-' && trimmed.charAt(7) == '-') {
                return LocalDate.parse(trimmed);
            }
            long legacyMillis = Long.parseLong(trimmed);
            return Instant.ofEpochMilli(legacyMillis).atZone(zoneId).toLocalDate();
        } catch (NumberFormatException e) {
            try {
                return LocalDate.parse(trimmed);
            } catch (DateTimeParseException ignored) {
                return null;
            }
        } catch (DateTimeException ignored) {
            return null;
        }
    }

    @NonNull
    private static String formatDateSet(@NonNull Set<LocalDate> dates) {
        if (dates.isEmpty()) {
            return "";
        }
        StringJoiner joiner = new StringJoiner(",");
        for (LocalDate date : dates) {
            joiner.add(date.toString());
        }
        return joiner.toString();
    }

    @NonNull
    public static LocalDate toLocalDate(long millis) {
        return toLocalDate(millis, ZoneId.systemDefault());
    }

    @NonNull
    public static LocalDate toLocalDate(long millis, @NonNull ZoneId zoneId) {
        return Instant.ofEpochMilli(millis).atZone(zoneId).toLocalDate();
    }

    public static long getStartOfDayMillis(@NonNull LocalDate date) {
        return getStartOfDayMillis(date, ZoneId.systemDefault());
    }

    public static long getStartOfDayMillis(@NonNull LocalDate date, @NonNull ZoneId zoneId) {
        return date.atStartOfDay(zoneId).toInstant().toEpochMilli();
    }

    public static long getEndOfDayMillis(@NonNull LocalDate date) {
        return getEndOfDayMillis(date, ZoneId.systemDefault());
    }

    public static long getEndOfDayMillis(@NonNull LocalDate date, @NonNull ZoneId zoneId) {
        return date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L;
    }

    private static long occurrenceMillis(
            @NonNull LocalDate date,
            @NonNull LocalTime time,
            @NonNull ZoneId zoneId
    ) {
        return ZonedDateTime.of(date, time, zoneId).toInstant().toEpochMilli();
    }

    @NonNull
    private static Set<DayOfWeek> parseSelectedDaysOfWeek(
            @Nullable String recurrenceDays,
            @NonNull DayOfWeek defaultDay
    ) {
        if (recurrenceDays == null || recurrenceDays.trim().isEmpty()) {
            return EnumSet.of(defaultDay);
        }
        Set<DayOfWeek> result = EnumSet.noneOf(DayOfWeek.class);
        for (String token : recurrenceDays.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                int dayCode = Integer.parseInt(trimmed);
                DayOfWeek dow = dayCodeToDayOfWeek(dayCode);
                if (dow != null) {
                    result.add(dow);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return result;
    }

    @Nullable
    private static DayOfWeek dayCodeToDayOfWeek(int dayCode) {
        return switch (dayCode) {
            case DAY_MONDAY -> DayOfWeek.MONDAY;
            case DAY_TUESDAY -> DayOfWeek.TUESDAY;
            case DAY_WEDNESDAY -> DayOfWeek.WEDNESDAY;
            case DAY_THURSDAY -> DayOfWeek.THURSDAY;
            case DAY_FRIDAY -> DayOfWeek.FRIDAY;
            case DAY_SATURDAY -> DayOfWeek.SATURDAY;
            case DAY_SUNDAY -> DayOfWeek.SUNDAY;
            default -> null;
        };
    }
}
