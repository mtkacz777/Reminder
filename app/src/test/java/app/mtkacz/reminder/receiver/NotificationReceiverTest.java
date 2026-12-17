package app.mtkacz.reminder.receiver;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Calendar;
import java.util.stream.Stream;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.util.AlarmHelper;
import app.mtkacz.reminder.util.RecurrenceUtils;

class NotificationReceiverTest {

    private static long mayDayAt14(int day) {
        Calendar cal = Calendar.getInstance();
        cal.set(2026, Calendar.MAY, day, 14, 0, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private static Task makeTask(
            int id,
            long dateTime,
            String recurrenceType,
            String reminderType,
            boolean globallyCompleted,
            boolean deleted,
            Long completedOccurrenceMillis
    ) {
        Task task = new Task("Test", "Desc", dateTime, recurrenceType, 1);
        task.setId(id);
        task.setReminderType(reminderType);
        task.setCompleted(globallyCompleted);
        task.setDeleted(deleted);
        if (completedOccurrenceMillis != null) {
            task.setCompletedDates(RecurrenceUtils.addDateToCsv("", completedOccurrenceMillis));
        }
        return task;
    }

    static Stream<Arguments> alarmActionCases() {
        long start = mayDayAt14(10);
        long occ = mayDayAt14(11);
        int id = 25;
        int mainNotifId = AlarmHelper.getMainNotificationId(id);
        int earlyNotifId = AlarmHelper.getEarlyNotificationId(id);

        return Stream.of(
                Arguments.of(
                        "Missing task (null) -> skips everything without crash",
                        null, id, occ, false,
                        false, false, false, false, occ, mainNotifId
                ),
                Arguments.of(
                        "Soft-deleted task -> cancels stale alarms and skips notification",
                        makeTask(id, start, "DAILY", "AT_TIME", false, true, null), id, occ, false,
                        true, false, false, false, occ, mainNotifId
                ),
                Arguments.of(
                        "Globally completed task -> cancels stale alarms and skips notification",
                        makeTask(id, start, "NONE", "AT_TIME", true, false, null), id, start, false,
                        true, false, false, false, start, mainNotifId
                ),
                Arguments.of(
                        "Reminder disabled (NONE) -> skips notification and next schedule",
                        makeTask(id, start, "DAILY", "NONE", false, false, null), id, occ, false,
                        false, false, false, false, occ, mainNotifId
                ),
                Arguments.of(
                        "Reminder null -> skips notification and next schedule",
                        makeTask(id, start, "DAILY", null, false, false, null), id, occ, false,
                        false, false, false, false, occ, mainNotifId
                ),
                Arguments.of(
                        "One-time early reminder -> shows early notification ID, does not mark main delivered",
                        makeTask(id, start, "NONE", "30M_BEFORE", false, false, null), id, start, true,
                        false, true, false, false, start, earlyNotifId
                ),
                Arguments.of(
                        "One-time main reminder -> shows main notification ID and marks delivered",
                        makeTask(id, start, "NONE", "30M_BEFORE", false, false, null), id, start, false,
                        false, true, true, false, start, mainNotifId
                ),
                Arguments.of(
                        "One-time main reminder with missing intent time (0) -> falls back to task.getDateTime()",
                        makeTask(id, start, "NONE", "AT_TIME", false, false, null), id, 0L, false,
                        false, true, true, false, start, mainNotifId
                ),
                Arguments.of(
                        "Recurring early reminder (not completed) -> shows early ID, keeps pending main alarm intact",
                        makeTask(id, start, "DAILY", "30M_BEFORE", false, false, null), id, occ, true,
                        false, true, false, false, occ, earlyNotifId
                ),
                Arguments.of(
                        "Recurring main reminder (not completed) -> shows main ID, marks delivered, schedules next occurrence",
                        makeTask(id, start, "DAILY", "30M_BEFORE", false, false, null), id, occ, false,
                        false, true, true, true, occ, mainNotifId
                ),
                Arguments.of(
                        "Recurring main reminder when occurrence already completed -> skips notify BUT schedules next occurrence",
                        makeTask(id, start, "DAILY", "AT_TIME", false, false, occ), id, occ, false,
                        false, false, false, true, occ, mainNotifId
                ),
                Arguments.of(
                        "Recurring early reminder when occurrence already completed -> skips notify AND advances chain to next occurrence",
                        makeTask(id, start, "WEEKLY", "1H_BEFORE", false, false, occ), id, occ, true,
                        false, false, false, true, occ, earlyNotifId
                )
        );
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("alarmActionCases")
    void evaluateAlarmAction_matchesExpectedDecision(
            String scenario,
            Task task,
            int intentTaskId,
            long intentTaskTime,
            boolean isEarly,
            boolean expectCancelStale,
            boolean expectShowNotification,
            boolean expectMarkDelivered,
            boolean expectScheduleNext,
            long expectedEffectiveTime,
            int expectedNotificationId
    ) {
        NotificationReceiver.AlarmAction action =
                NotificationReceiver.evaluateAlarmAction(task, intentTaskId, intentTaskTime, isEarly);

        assertAll(scenario,
                () -> assertEquals(expectCancelStale, action.cancelStaleAlarms(), "cancelStaleAlarms"),
                () -> assertEquals(expectShowNotification, action.showNotification(), "showNotification"),
                () -> assertEquals(expectMarkDelivered, action.markDelivered(), "markDelivered"),
                () -> assertEquals(expectScheduleNext, action.scheduleNextOccurrence(), "scheduleNextOccurrence"),
                () -> assertEquals(expectedEffectiveTime, action.effectiveTaskTime(), "effectiveTaskTime"),
                () -> assertEquals(expectedNotificationId, action.notificationId(), "notificationId")
        );
    }
}
