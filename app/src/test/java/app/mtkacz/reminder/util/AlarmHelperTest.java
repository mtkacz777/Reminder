package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import android.content.SharedPreferences;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.stream.Stream;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;

class AlarmHelperTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

    private static ZonedDateTime occurrenceZdt() {
        return ZonedDateTime.of(2026, 5, 20, 15, 0, 0, 0, ZoneId.systemDefault());
    }

    static Stream<Arguments> calculateReminderTimeCases() {
        ZonedDateTime occZdt = occurrenceZdt();
        long occ = occZdt.toInstant().toEpochMilli();
        return Stream.of(
                Arguments.of("null reminderType -> -1", null, 0, null, occ, -1L),
                Arguments.of("NONE -> -1", TaskConstants.REMINDER_NONE, 0, null, occ, -1L),
                Arguments.of("AT_TIME (main alarm only, no early alarm) -> -1", TaskConstants.REMINDER_AT_TIME, 0, null, occ, -1L),
                Arguments.of("UNKNOWN type -> -1", "UNSUPPORTED_MODE", 0, null, occ, -1L),
                Arguments.of("5M_BEFORE", TaskConstants.REMINDER_5M_BEFORE, 0, null, occ,
                        occZdt.minusMinutes(5).toInstant().toEpochMilli()),
                Arguments.of("10M_BEFORE", TaskConstants.REMINDER_10M_BEFORE, 0, null, occ,
                        occZdt.minusMinutes(10).toInstant().toEpochMilli()),
                Arguments.of("15M_BEFORE", TaskConstants.REMINDER_15M_BEFORE, 0, null, occ,
                        occZdt.minusMinutes(15).toInstant().toEpochMilli()),
                Arguments.of("30M_BEFORE", TaskConstants.REMINDER_30M_BEFORE, 0, null, occ,
                        occZdt.minusMinutes(30).toInstant().toEpochMilli()),
                Arguments.of("1H_BEFORE", TaskConstants.REMINDER_1H_BEFORE, 0, null, occ,
                        occZdt.minusHours(1).toInstant().toEpochMilli()),
                Arguments.of("DAY_BEFORE", TaskConstants.REMINDER_DAY_BEFORE, 0, null, occ,
                        occZdt.minusDays(1).toInstant().toEpochMilli()),
                Arguments.of("WEEK_BEFORE", TaskConstants.REMINDER_WEEK_BEFORE, 0, null, occ,
                        occZdt.minusWeeks(1).toInstant().toEpochMilli()),
                Arguments.of("CUSTOM 0 MINUTES -> -1 (prevents duplicate alarm)", TaskConstants.REMINDER_CUSTOM, 0, TaskConstants.UNIT_MINUTES, occ, -1L),
                Arguments.of("CUSTOM -5 HOURS -> -1 (guards negative interval)", TaskConstants.REMINDER_CUSTOM, -5, TaskConstants.UNIT_HOURS, occ, -1L),
                Arguments.of("CUSTOM 45 MINUTES", TaskConstants.REMINDER_CUSTOM, 45, TaskConstants.UNIT_MINUTES, occ,
                        occZdt.minusMinutes(45).toInstant().toEpochMilli()),
                Arguments.of("CUSTOM 2 HOURS", TaskConstants.REMINDER_CUSTOM, 2, TaskConstants.UNIT_HOURS, occ,
                        occZdt.minusHours(2).toInstant().toEpochMilli()),
                Arguments.of("CUSTOM 3 DAYS", TaskConstants.REMINDER_CUSTOM, 3, TaskConstants.UNIT_DAYS, occ,
                        occZdt.minusDays(3).toInstant().toEpochMilli()),
                Arguments.of("CUSTOM 2 WEEKS", TaskConstants.REMINDER_CUSTOM, 2, TaskConstants.UNIT_WEEKS, occ,
                        occZdt.minusWeeks(2).toInstant().toEpochMilli()),
                Arguments.of("CUSTOM null unit defaults to DAYS", TaskConstants.REMINDER_CUSTOM, 1, null, occ,
                        occZdt.minusDays(1).toInstant().toEpochMilli())
        );
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("calculateReminderTimeCases")
    void calculateReminderTimeForOccurrence_matchesExpected(
            String scenario,
            String reminderType,
            int reminderInterval,
            String reminderUnit,
            long occurrenceTime,
            long expectedReminderTime
    ) {
        Task task = new Task("Meeting", "", occurrenceTime, TaskConstants.RECURRENCE_NONE, 1);
        task.setReminderType(reminderType);
        task.setReminderInterval(reminderInterval);
        task.setReminderUnit(reminderUnit);

        assertEquals(
                expectedReminderTime,
                AlarmHelper.calculateReminderTimeForOccurrence(task, occurrenceTime),
                scenario
        );
    }

    @ParameterizedTest(name = "taskId={0}")
    @ValueSource(ints = {1, 42, 999, 50_000, 999_999})
    void notificationIds_arePairwiseDistinct(int taskId) {
        int mainId = AlarmHelper.getMainNotificationId(taskId);
        int earlyId = AlarmHelper.getEarlyNotificationId(taskId);

        assertAll(
                () -> assertEquals(taskId, mainId),
                () -> assertEquals(taskId + AlarmHelper.EARLY_ALARM_OFFSET, earlyId),
                () -> assertNotEquals(mainId, earlyId),
                () -> assertNotEquals(AlarmHelper.SUMMARY_NOTIFICATION_ID, mainId),
                () -> assertNotEquals(AlarmHelper.SUMMARY_NOTIFICATION_ID, earlyId)
        );
    }

    @Test
    void calculateReminderTime_nullTaskReturnsMinusOne() {
        assertEquals(-1L, AlarmHelper.calculateReminderTimeForOccurrence(null, occurrenceZdt().toInstant().toEpochMilli()));
    }

    @Test
    void deliveryTracking_normalizesToMinuteAndIgnoresInvalidInputs() {
        SharedPreferences prefs = new InMemorySharedPreferences();

        ZonedDateTime deliveredAt = ZonedDateTime.of(2026, 5, 20, 14, 30, 12, 345_000_000, ZoneId.systemDefault());
        ZonedDateTime sameMinuteDifferentSecond = deliveredAt.withSecond(58).withNano(999_000_000);
        ZonedDateTime nextMinute = deliveredAt.plusMinutes(1);

        AlarmHelper.markNotificationDelivered(prefs, 7, deliveredAt.toInstant().toEpochMilli());
        assertTrue(AlarmHelper.wasNotificationDelivered(prefs, 7, sameMinuteDifferentSecond.toInstant().toEpochMilli()));
        assertFalse(AlarmHelper.wasNotificationDelivered(prefs, 7, nextMinute.toInstant().toEpochMilli()));
        assertFalse(AlarmHelper.wasNotificationDelivered(prefs, 8, deliveredAt.toInstant().toEpochMilli()));

        // Invalid IDs and timestamps must be rejected
        long validMs = deliveredAt.toInstant().toEpochMilli();
        AlarmHelper.markNotificationDelivered(prefs, 0, validMs);
        AlarmHelper.markNotificationDelivered(prefs, -1, validMs);
        AlarmHelper.markNotificationDelivered(prefs, 9, 0L);
        assertFalse(AlarmHelper.wasNotificationDelivered(prefs, 0, validMs));
        assertFalse(AlarmHelper.wasNotificationDelivered(prefs, -1, validMs));
        assertFalse(AlarmHelper.wasNotificationDelivered(prefs, 9, 0L));
    }

    @Nested
    class DstAndTimezoneTests {

        static Stream<Arguments> dstReminderCases() {
            ZonedDateTime springOccurrence = ZonedDateTime.of(2026, 3, 29, 9, 0, 0, 0, WARSAW);
            ZonedDateTime autumnOccurrence = ZonedDateTime.of(2026, 10, 25, 9, 0, 0, 0, WARSAW);
            ZonedDateTime springHourOccurrence = ZonedDateTime.of(2026, 3, 29, 3, 15, 0, 0, WARSAW);

            return Stream.of(
                    Arguments.of(
                            "DAY_BEFORE across spring DST preserves 09:00 wall-clock on March 28 (23h earlier)",
                            TaskConstants.REMINDER_DAY_BEFORE, 0, null,
                            springOccurrence.toInstant().toEpochMilli(),
                            ZonedDateTime.of(2026, 3, 28, 9, 0, 0, 0, WARSAW).toInstant().toEpochMilli()
                    ),
                    Arguments.of(
                            "WEEK_BEFORE across autumn DST preserves 09:00 wall-clock 7 days earlier",
                            TaskConstants.REMINDER_WEEK_BEFORE, 0, null,
                            autumnOccurrence.toInstant().toEpochMilli(),
                            ZonedDateTime.of(2026, 10, 18, 9, 0, 0, 0, WARSAW).toInstant().toEpochMilli()
                    ),
                    Arguments.of(
                            "1H_BEFORE across spring gap subtracts 60 physical minutes (03:15+02 -> 01:15+01)",
                            TaskConstants.REMINDER_1H_BEFORE, 0, null,
                            springHourOccurrence.toInstant().toEpochMilli(),
                            ZonedDateTime.of(2026, 3, 29, 1, 15, 0, 0, WARSAW).toInstant().toEpochMilli()
                    ),
                    Arguments.of(
                            "CUSTOM 30 MINUTES during autumn overlap subtracts exact duration",
                            TaskConstants.REMINDER_CUSTOM, 30, TaskConstants.UNIT_MINUTES,
                            ZonedDateTime.of(2026, 10, 25, 2, 15, 0, 0, WARSAW).withLaterOffsetAtOverlap()
                                    .toInstant().toEpochMilli(),
                            ZonedDateTime.of(2026, 10, 25, 2, 45, 0, 0, WARSAW)
                                    .toInstant().toEpochMilli()
                    )
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("dstReminderCases")
        void calculateReminderTimeAcrossDstTransitions_matchesExpectedInstant(
                String scenario,
                String reminderType,
                int interval,
                String unit,
                long occurrenceTime,
                long expectedReminderTime
        ) {
            Task task = new Task("Meeting", "", occurrenceTime, TaskConstants.RECURRENCE_DAILY, 1);
            task.setReminderType(reminderType);
            task.setReminderInterval(interval);
            task.setReminderUnit(unit);

            assertEquals(
                    expectedReminderTime,
                    AlarmHelper.calculateReminderTimeForOccurrence(task, occurrenceTime, WARSAW),
                    scenario
            );
        }

        @Test
        void normalizeToMinute_preservesDstOverlapInstantWithoutOffsetLoss() {
            ZonedDateTime earlierOffset = ZonedDateTime.of(2026, 10, 25, 2, 30, 45, 500_000_000, WARSAW)
                    .withEarlierOffsetAtOverlap();
            ZonedDateTime laterOffset = earlierOffset.withLaterOffsetAtOverlap();

            long normalizedEarlier = AlarmHelper.normalizeToMinute(earlierOffset.toInstant().toEpochMilli());
            long normalizedLater = AlarmHelper.normalizeToMinute(laterOffset.toInstant().toEpochMilli());

            assertAll(
                    () -> assertNotEquals(normalizedEarlier, normalizedLater),
                    () -> assertEquals(3_600_000L, normalizedLater - normalizedEarlier)
            );
        }
    }

    @Nested
    class StartupRescheduleTests {

        @ParameterizedTest(name = "lastVer={0}, lastTime={1}, now={2}, curVer={3} -> {4}")
        @CsvSource({
                "-1, 0, 1000000000, 10, true",           // never run before
                "9, 999900000, 1000000000, 10, true",    // app upgraded (even within 24h)
                "10, 0, 1000000000, 10, true",           // missing timestamp
                "10, 1000000000, 999999000, 10, true",   // clock moved backward
                "10, 1000000000, 1003600000, 10, false", // 1h elapsed -> skip
                "10, 1000000000, 1086399999, 10, false", // 23h 59m 59.999s elapsed -> skip
                "10, 1000000000, 1086400000, 10, true",  // exact 24h elapsed -> run
                "10, 1000000000, 1200000000, 10, true"   // >24h elapsed -> run
        })
        void shouldRunStartupReschedule_enforces24hCooldownAndVersionCheck(
                int lastVersion,
                long lastTime,
                long nowMillis,
                int currentVersion,
                boolean expectedRun
        ) {
            SharedPreferences prefs = new InMemorySharedPreferences();
            if (lastVersion != -1 || lastTime != 0L) {
                AlarmHelper.markStartupRescheduleCompleted(prefs, lastTime, lastVersion);
            }

            assertEquals(
                    expectedRun,
                    AlarmHelper.shouldRunStartupReschedule(prefs, nowMillis, currentVersion)
            );
        }
    }

    @Nested
    class ExactAlarmPermissionTests {

        @ParameterizedTest(name = "canScheduleExactAlarms={0} -> mode={1}")
        @CsvSource({
                "true, EXACT",
                "false, INEXACT_FALLBACK"
        })
        void resolveSchedulingMode_selectsExactOrInexactFallback(
                boolean canScheduleExactAlarms,
                AlarmHelper.AlarmSchedulingMode expectedMode
        ) {
            assertEquals(expectedMode, AlarmHelper.resolveSchedulingMode(canScheduleExactAlarms));
        }

        @ParameterizedTest(name = "wasGranted={0}, isNowGranted={1} -> shouldReschedule={2}")
        @CsvSource({
                "false, true, true",
                "false, false, false",
                "true, true, false",
                "true, false, false"
        })
        void shouldRescheduleAfterExactAlarmPermissionChange_triggersOnlyOnFalseToTrueTransition(
                boolean wasGranted,
                boolean isNowGranted,
                boolean expectedReschedule
        ) {
            assertEquals(
                    expectedReschedule,
                    AlarmHelper.shouldRescheduleAfterExactAlarmPermissionChange(wasGranted, isNowGranted)
            );
        }

        @ParameterizedTest(name = "reminderType={0}, canScheduleExact={1} -> shouldPrompt={2}")
        @CsvSource(nullValues = "NULL", value = {
                "NULL, false, false",
                "NULL, true, false",
                "NONE, false, false",
                "NONE, true, false",
                "AT_TIME, false, true",
                "AT_TIME, true, false",
                "5M_BEFORE, false, true",
                "5M_BEFORE, true, false",
                "10M_BEFORE, false, true",
                "15M_BEFORE, false, true",
                "30M_BEFORE, false, true",
                "1H_BEFORE, false, true",
                "DAY_BEFORE, false, true",
                "WEEK_BEFORE, false, true",
                "CUSTOM, false, true",
                "CUSTOM, true, false"
        })
        void shouldPromptForExactAlarmPermission_promptsOnlyForReminderWhenPermissionMissing(
                String reminderType,
                boolean canScheduleExactAlarms,
                boolean expectedPrompt
        ) {
            assertEquals(
                    expectedPrompt,
                    AlarmHelper.shouldPromptForExactAlarmPermission(reminderType, canScheduleExactAlarms)
            );
        }

        @Test
        void exactAlarmPromptFlag_isConsumedOnce() {
            AlarmHelper.consumeExactAlarmPromptNeeded();
            assertFalse(AlarmHelper.consumeExactAlarmPromptNeeded());

            AlarmHelper.markExactAlarmPromptNeeded();
            assertAll(
                    () -> assertTrue(AlarmHelper.consumeExactAlarmPromptNeeded()),
                    () -> assertFalse(AlarmHelper.consumeExactAlarmPromptNeeded())
            );
        }

        @ParameterizedTest(name = "onboardingSeen={0}, startupPromptSeen={1}, exactGranted={2} -> show={3}")
        @CsvSource({
                "true, false, false, true",
                "false, false, false, false",
                "true, true, false, false",
                "true, false, true, false",
                "false, true, false, false",
                "false, false, true, false",
                "true, true, true, false",
                "false, true, true, false"
        })
        void shouldShowStartupExactAlarmPrompt_requiresCompletedOnboardingUnseenPromptAndMissingPermission(
                boolean hasSeenSyncOnboarding,
                boolean hasSeenStartupPrompt,
                boolean canScheduleExactAlarms,
                boolean expectedShow
        ) {
            assertEquals(
                    expectedShow,
                    AlarmHelper.shouldShowStartupExactAlarmPrompt(
                            hasSeenSyncOnboarding,
                            hasSeenStartupPrompt,
                            canScheduleExactAlarms
                    )
            );
        }

        @ParameterizedTest(name = "reminder={0}, promptSeen={1}, exactGranted={2} -> show={3}")
        @CsvSource(nullValues = "NULL", value = {
                "NULL, false, false, false",
                "NONE, false, false, false",
                "AT_TIME, false, false, true",
                "5M_BEFORE, false, false, true",
                "DAY_BEFORE, false, false, true",
                "CUSTOM, false, false, true",
                "AT_TIME, true, false, false",
                "CUSTOM, true, false, false",
                "AT_TIME, false, true, false",
                "CUSTOM, false, true, false",
                "AT_TIME, true, true, false"
        })
        void shouldShowFirstAlertExactAlarmPrompt_triggersOnceOnFirstReminderWhenPermissionMissing(
                String reminderType,
                boolean hasSeenFirstAlertPrompt,
                boolean canScheduleExactAlarms,
                boolean expectedShow
        ) {
            assertEquals(
                    expectedShow,
                    AlarmHelper.shouldShowFirstAlertExactAlarmPrompt(
                            reminderType,
                            hasSeenFirstAlertPrompt,
                            canScheduleExactAlarms
                    )
            );
        }
    }
}
