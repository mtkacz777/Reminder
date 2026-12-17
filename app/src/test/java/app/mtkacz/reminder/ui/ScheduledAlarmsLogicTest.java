package app.mtkacz.reminder.ui;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskConstants;
import app.mtkacz.reminder.ui.ScheduledAlarmsViewModel.AlarmInfo;

class ScheduledAlarmsLogicTest {

    private static final String MAIN = "MAIN";
    private static final String EARLY = "EARLY";

    private static long localMillis(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
    }

    @Test
    void buildScheduledAlarms_filtersCompletedPastAndNoReminderTasks() {
        long now = localMillis(2026, 6, 10, 12, 0);

        Task completed = new Task("Completed", "", localMillis(2026, 6, 12, 9, 0), TaskConstants.RECURRENCE_NONE, 1);
        completed.setCompleted(true);
        completed.setReminderType(TaskConstants.REMINDER_AT_TIME);

        Task noReminder = new Task("No reminder", "", localMillis(2026, 6, 12, 10, 0), TaskConstants.RECURRENCE_NONE, 1);
        noReminder.setReminderType(TaskConstants.REMINDER_NONE);

        Task pastOneTime = new Task("Past", "", localMillis(2026, 6, 9, 10, 0), TaskConstants.RECURRENCE_NONE, 1);
        pastOneTime.setReminderType(TaskConstants.REMINDER_AT_TIME);

        List<AlarmInfo> alarms = ScheduledAlarmsViewModel.buildScheduledAlarms(
                List.of(completed, noReminder, pastOneTime),
                now,
                MAIN,
                EARLY
        );

        assertTrue(alarms.isEmpty());
    }

    @Test
    void buildScheduledAlarms_includesEarlyReminderOnlyWhenInFutureAndSortsAscending() {
        long now = localMillis(2026, 6, 10, 12, 0);

        // Task A: 2026-06-15 09:00 with DAY_BEFORE -> early at 2026-06-14 09:00 (future -> included)
        Task taskA = new Task("Trip", "", localMillis(2026, 6, 15, 9, 0), TaskConstants.RECURRENCE_NONE, 1);
        taskA.setReminderType(TaskConstants.REMINDER_DAY_BEFORE);

        // Task B: 2026-06-11 08:00 with DAY_BEFORE -> early at 2026-06-10 08:00 (past -> skipped)
        Task taskB = new Task("Dentist", "", localMillis(2026, 6, 11, 8, 0), TaskConstants.RECURRENCE_NONE, 1);
        taskB.setReminderType(TaskConstants.REMINDER_DAY_BEFORE);

        // Task C: null title -> normalized to ""
        Task taskC = new Task(null, "", localMillis(2026, 6, 13, 10, 0), TaskConstants.RECURRENCE_NONE, 1);
        taskC.setReminderType(TaskConstants.REMINDER_AT_TIME);

        List<AlarmInfo> alarms = ScheduledAlarmsViewModel.buildScheduledAlarms(
                List.of(taskA, taskB, taskC),
                now,
                MAIN,
                EARLY
        );

        assertAll(
                () -> assertEquals(4, alarms.size()),
                // 1. Dentist main (June 11 08:00)
                () -> assertEquals(new AlarmInfo("Dentist", localMillis(2026, 6, 11, 8, 0), MAIN), alarms.get(0)),
                // 2. Untitled main (June 13 10:00)
                () -> assertEquals(new AlarmInfo("", localMillis(2026, 6, 13, 10, 0), MAIN), alarms.get(1)),
                // 3. Trip early (June 14 09:00)
                () -> assertEquals(new AlarmInfo("Trip", localMillis(2026, 6, 14, 9, 0), EARLY), alarms.get(2)),
                // 4. Trip main (June 15 09:00)
                () -> assertEquals(new AlarmInfo("Trip", localMillis(2026, 6, 15, 9, 0), MAIN), alarms.get(3))
        );
    }
}
