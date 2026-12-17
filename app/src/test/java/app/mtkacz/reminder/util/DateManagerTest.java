package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.stream.Stream;

class DateManagerTest {

    @AfterEach
    void resetDateManager() {
        DateManager.getInstance().setSelectedDate(LocalDate.now());
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, 1_700_000_000_000L, 1_765_432_100_000L})
    void setSelectedDateMillis_roundTripsStartOfDayInSystemZone(long targetMillis) {
        DateManager manager = DateManager.getInstance();
        manager.setSelectedDateMillis(targetMillis);

        LocalDate expectedDate = RecurrenceUtils.toLocalDate(targetMillis);
        long expectedStartMillis = RecurrenceUtils.getStartOfDayMillis(expectedDate);

        assertAll(
                () -> assertEquals(expectedDate, manager.getSelectedDate()),
                () -> assertEquals(expectedStartMillis, manager.getSelectedDateMillis())
        );
    }

    static Stream<Arguments> timezoneRoundTripCases() {
        return Stream.of(
                Arguments.of("UTC", LocalDate.of(2026, 5, 10), 14, 30),
                Arguments.of("Europe/Warsaw", LocalDate.of(2026, 3, 29), 23, 55), // spring DST day
                Arguments.of("Europe/Warsaw", LocalDate.of(2026, 10, 25), 2, 30), // autumn DST day
                Arguments.of("America/New_York", LocalDate.of(2026, 11, 1), 18, 0),
                Arguments.of("Asia/Tokyo", LocalDate.of(2026, 1, 1), 0, 15)
        );
    }

    @ParameterizedTest(name = "{index}: {0} on {1} at {2}:{3}")
    @MethodSource("timezoneRoundTripCases")
    void setAndGetSelectedDateMillis_resolvesStartOfDayAcrossTimezones(
            String zoneIdStr,
            LocalDate expectedDate,
            int hour,
            int minute
    ) {
        ZoneId zoneId = ZoneId.of(zoneIdStr);
        long timestamp = ZonedDateTime.of(
                expectedDate.getYear(), expectedDate.getMonthValue(), expectedDate.getDayOfMonth(),
                hour, minute, 0, 0, zoneId
        ).toInstant().toEpochMilli();

        DateManager manager = DateManager.getInstance();
        manager.setSelectedDateMillis(timestamp, zoneId);

        assertAll(
                () -> assertEquals(expectedDate, manager.getSelectedDate()),
                () -> assertEquals(expectedDate.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                        manager.getSelectedDateMillis(zoneId))
        );
    }

    @Test
    void setSelectedDate_updatesSelectedLocalDateDirectly() {
        LocalDate target = LocalDate.of(2027, 8, 19);
        DateManager manager = DateManager.getInstance();
        manager.setSelectedDate(target);

        assertEquals(target, manager.getSelectedDate());
    }
}
