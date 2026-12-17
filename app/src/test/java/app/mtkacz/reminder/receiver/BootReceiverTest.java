package app.mtkacz.reminder.receiver;

import static org.junit.jupiter.api.Assertions.assertEquals;

import android.app.AlarmManager;
import android.content.Intent;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import app.mtkacz.reminder.data.Task;

class BootReceiverTest {

    private static final long NOW = 1_750_000_000_000L;
    private static final long ONE_HOUR = 60 * 60 * 1000L;

    private static Task buildTask(
            long dateTime,
            String recurrenceType,
            String reminderType,
            boolean completed,
            boolean deleted
    ) {
        Task task = new Task("Boot test", "", dateTime, recurrenceType, 1);
        task.setReminderType(reminderType);
        task.setCompleted(completed);
        task.setDeleted(deleted);
        return task;
    }

    static Stream<Arguments> missedGracePeriodCases() {
        return Stream.of(
                Arguments.of("One-time active reminder missed 2h ago (undelivered)", buildTask(NOW - 2 * ONE_HOUR, "NONE", "AT_TIME", false, false), false, true),
                Arguments.of("One-time active reminder missed 23h59m ago (inside 24h grace)", buildTask(NOW - BootReceiver.MISSED_GRACE_PERIOD_MS + 60_000L, "NONE", "5M_BEFORE", false, false), false, true),
                Arguments.of("One-time missed exactly 24h ago (boundary excluded)", buildTask(NOW - BootReceiver.MISSED_GRACE_PERIOD_MS, "NONE", "AT_TIME", false, false), false, false),
                Arguments.of("One-time missed 25h ago (outside grace period)", buildTask(NOW - 25 * ONE_HOUR, "NONE", "AT_TIME", false, false), false, false),
                Arguments.of("One-time at exact currentTime (not yet strictly in past)", buildTask(NOW, "NONE", "AT_TIME", false, false), false, false),
                Arguments.of("One-time in the future", buildTask(NOW + ONE_HOUR, "NONE", "AT_TIME", false, false), false, false),
                Arguments.of("One-time already delivered before reboot", buildTask(NOW - ONE_HOUR, "NONE", "AT_TIME", false, false), true, false),
                Arguments.of("One-time already completed", buildTask(NOW - ONE_HOUR, "NONE", "AT_TIME", true, false), false, false),
                Arguments.of("One-time soft-deleted", buildTask(NOW - ONE_HOUR, "NONE", "AT_TIME", false, true), false, false),
                Arguments.of("One-time without reminder (NONE)", buildTask(NOW - ONE_HOUR, "NONE", "NONE", false, false), false, false),
                Arguments.of("Recurring task in past is rescheduled normally, not counted as missed one-time", buildTask(NOW - ONE_HOUR, "DAILY", "AT_TIME", false, false), false, false)
        );
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("missedGracePeriodCases")
    void isMissedOneTimeWithinGracePeriod_matchesExpected(
            String scenario,
            Task task,
            boolean alreadyDelivered,
            boolean expectedMissed
    ) {
        assertEquals(
                expectedMissed,
                BootReceiver.isMissedOneTimeWithinGracePeriod(task, NOW, alreadyDelivered),
                scenario
        );
    }

    @ParameterizedTest(name = "missedCount={0} -> summary={1}")
    @CsvSource({
            "0, false",
            "1, false",
            "5, false",
            "6, true",
            "20, true"
    })
    void shouldShowMissedSummary_respectsThreshold(int missedCount, boolean expectedSummary) {
        assertEquals(expectedSummary, BootReceiver.shouldShowMissedSummary(missedCount));
    }

    static Stream<Arguments> bootScheduleDecisionCases() {
        return Stream.of(
                Arguments.of("No summary: past one-time task scheduled (for grace check)", buildTask(NOW - ONE_HOUR, "NONE", "AT_TIME", false, false), false, true),
                Arguments.of("No summary: future one-time task scheduled", buildTask(NOW + ONE_HOUR, "NONE", "AT_TIME", false, false), false, true),
                Arguments.of("No summary: completed task skipped", buildTask(NOW + ONE_HOUR, "NONE", "AT_TIME", true, false), false, false),
                Arguments.of("Summary shown: past one-time task skipped (covered by summary)", buildTask(NOW - ONE_HOUR, "NONE", "AT_TIME", false, false), true, false),
                Arguments.of("Summary shown: future one-time task still scheduled", buildTask(NOW + ONE_HOUR, "NONE", "AT_TIME", false, false), true, true),
                Arguments.of("Summary shown: recurring task started in past still scheduled for future occurrences", buildTask(NOW - 48 * ONE_HOUR, "DAILY", "AT_TIME", false, false), true, true),
                Arguments.of("Summary shown: deleted recurring task skipped", buildTask(NOW - ONE_HOUR, "DAILY", "AT_TIME", false, true), true, false)
        );
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("bootScheduleDecisionCases")
    void shouldScheduleTaskAfterBoot_matchesExpected(
            String scenario,
            Task task,
            boolean summaryShown,
            boolean expectedShouldSchedule
    ) {
        assertEquals(
                expectedShouldSchedule,
                BootReceiver.shouldScheduleTaskAfterBoot(task, NOW, summaryShown),
                scenario
        );
    }

    static Stream<Arguments> broadcastActionCases() {
        return Stream.of(
                Arguments.of("BOOT_COMPLETED when exact alarms granted",
                        Intent.ACTION_BOOT_COMPLETED, true, BootReceiver.BroadcastAction.BOOT_COMPLETED),
                Arguments.of("BOOT_COMPLETED when exact alarms denied",
                        Intent.ACTION_BOOT_COMPLETED, false, BootReceiver.BroadcastAction.BOOT_COMPLETED),
                Arguments.of("EXACT_ALARM_PERMISSION_STATE_CHANGED when granted -> reschedule",
                        AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
                        true,
                        BootReceiver.BroadcastAction.EXACT_ALARM_PERMISSION_GRANTED),
                Arguments.of("EXACT_ALARM_PERMISSION_STATE_CHANGED when denied -> ignore",
                        AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
                        false,
                        BootReceiver.BroadcastAction.IGNORE),
                Arguments.of("Null action ignored",
                        null, true, BootReceiver.BroadcastAction.IGNORE),
                Arguments.of("Empty action ignored",
                        "", true, BootReceiver.BroadcastAction.IGNORE),
                Arguments.of("Unrelated action ignored",
                        Intent.ACTION_MY_PACKAGE_REPLACED, true, BootReceiver.BroadcastAction.IGNORE)
        );
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("broadcastActionCases")
    void resolveBroadcastAction_matchesExpected(
            String scenario,
            String action,
            boolean canScheduleExactAlarms,
            BootReceiver.BroadcastAction expected
    ) {
        assertEquals(expected, BootReceiver.resolveBroadcastAction(action, canScheduleExactAlarms), scenario);
    }
}
