package app.mtkacz.reminder.util;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Holds the currently selected calendar date shared across MainActivity views.
 */
public final class DateManager {
    private static DateManager instance;
    private LocalDate selectedDate = LocalDate.now();

    private DateManager() {
    }

    @NonNull
    public static synchronized DateManager getInstance() {
        if (instance == null) {
            instance = new DateManager();
        }
        return instance;
    }

    @NonNull
    public synchronized LocalDate getSelectedDate() {
        return selectedDate;
    }

    public synchronized void setSelectedDate(@NonNull LocalDate date) {
        this.selectedDate = date;
    }

    public synchronized long getSelectedDateMillis() {
        return getSelectedDateMillis(ZoneId.systemDefault());
    }

    @VisibleForTesting
    public synchronized long getSelectedDateMillis(@NonNull ZoneId zoneId) {
        return RecurrenceUtils.getStartOfDayMillis(selectedDate, zoneId);
    }

    public synchronized void setSelectedDateMillis(long millis) {
        setSelectedDateMillis(millis, ZoneId.systemDefault());
    }

    @VisibleForTesting
    public synchronized void setSelectedDateMillis(long millis, @NonNull ZoneId zoneId) {
        this.selectedDate = Instant.ofEpochMilli(millis).atZone(zoneId).toLocalDate();
    }
}
