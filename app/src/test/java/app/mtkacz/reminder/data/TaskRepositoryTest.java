package app.mtkacz.reminder.data;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import androidx.annotation.NonNull;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import app.mtkacz.reminder.testutil.InMemoryTestFakes.FakeAppDatabase;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemoryTaskDao;
import app.mtkacz.reminder.util.PreferencesManager;
import app.mtkacz.reminder.util.RecurrenceUtils;

class TaskRepositoryTest {

    private static long dayMillis(int month1Based, int day, int hour) {
        return ZonedDateTime.of(2026, month1Based, day, hour, 0, 0, 0, ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
    }

    private static class RecordingAlarmScheduler implements TaskRepository.AlarmScheduler {
        final List<Integer> scheduledTaskIds = new ArrayList<>();
        final List<Integer> cancelledTaskIds = new ArrayList<>();
        Task lastScheduledTask;

        @Override
        public void schedule(@NonNull Task task) {
            scheduledTaskIds.add(task.getId());
            lastScheduledTask = task;
        }

        @Override
        public void cancel(@NonNull Task task) {
            cancelledTaskIds.add(task.getId());
        }
    }

    static Stream<Arguments> toggleTaskCompletionCases() {
        return Stream.of(
                Arguments.of("One-time task marked completed -> cancels alarm", "NONE", false, true, 0, 1),
                Arguments.of("One-time task unchecked -> reschedules alarm", "NONE", true, false, 1, 0),
                Arguments.of("Daily recurring occurrence marked completed -> updates completedDates & reschedules alarm", "DAILY", false, true, 1, 0),
                Arguments.of("Weekly recurring occurrence unchecked -> updates completedDates & reschedules alarm", "WEEKLY", true, false, 1, 0)
        );
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("toggleTaskCompletionCases")
    void toggleTaskCompletionSync_updatesPersistenceAndReschedulesAlarms(
            String scenario,
            String recurrenceType,
            boolean initialCompletedState,
            boolean newCompletedState,
            int expectedScheduleCalls,
            int expectedCancelCalls
    ) {
        InMemoryTaskDao dao = new InMemoryTaskDao();
        FakeAppDatabase db = new FakeAppDatabase(dao);
        PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
        prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
        prefs.setGoogleAccountEmail("user@example.com");
        prefs.setAutoSyncEnabled(true);

        RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
        AtomicInteger autoSyncCount = new AtomicInteger(0);
        TaskRepository repository = new TaskRepository(db, prefs, alarms, autoSyncCount::incrementAndGet);

        long startMillis = dayMillis(5, 10, 14);
        long occurrenceMillis = dayMillis(5, 17, 14);

        Task stored = new Task("Task", "", startMillis, recurrenceType, 1);
        stored.setId(42);
        stored.setDirty(false);
        if ("NONE".equals(recurrenceType)) {
            stored.setCompleted(initialCompletedState);
        } else if (initialCompletedState) {
            stored.setCompletedDates(RecurrenceUtils.addDateToCsv("", occurrenceMillis));
        }
        dao.insertWithExplicitId(stored);

        Task targetToToggle = "NONE".equals(recurrenceType)
                ? stored
                : stored.createOccurrence(occurrenceMillis);

        repository.toggleTaskCompletionSync(targetToToggle, newCompletedState);

        Task updated = dao.getTaskById(42);
        assertNotNull(updated, scenario);
        assertTrue(updated.isDirty(), scenario);
        assertEquals(expectedScheduleCalls, alarms.scheduledTaskIds.size(), scenario);
        assertEquals(expectedCancelCalls, alarms.cancelledTaskIds.size(), scenario);
        assertEquals(1, autoSyncCount.get(), scenario);

        if ("NONE".equals(recurrenceType)) {
            assertEquals(newCompletedState, updated.isCompleted(), scenario);
        } else {
            assertFalse(updated.isCompleted(), scenario);
            assertEquals(newCompletedState, RecurrenceUtils.isOccurrenceCompleted(updated, occurrenceMillis), scenario);
            assertNotNull(alarms.lastScheduledTask, scenario);
            assertEquals(
                    newCompletedState,
                    RecurrenceUtils.isOccurrenceCompleted(alarms.lastScheduledTask, occurrenceMillis),
                    scenario
            );
        }
    }

    static Stream<Arguments> deleteTaskSyncModeCases() {
        return Stream.of(
                Arguments.of("Local-only mode -> hard deletes row without auto-sync", false, true, false, 0),
                Arguments.of("Google Drive mode with auto-sync -> soft-deletes tombstone & triggers sync", true, true, true, 1),
                Arguments.of("Google Drive mode without auto-sync -> soft-deletes tombstone without sync", true, false, true, 0)
        );
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("deleteTaskSyncModeCases")
    void deleteTaskSync_respectsSyncModeAndCancelsAlarms(
            String scenario,
            boolean googleDriveMode,
            boolean autoSyncEnabled,
            boolean expectSoftDeleteTombstone,
            int expectedAutoSyncTriggers
    ) {
        InMemoryTaskDao dao = new InMemoryTaskDao();
        FakeAppDatabase db = new FakeAppDatabase(dao);
        PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
        if (googleDriveMode) {
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            prefs.setGoogleAccountEmail("user@example.com");
        } else {
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_LOCAL_ONLY);
        }
        prefs.setAutoSyncEnabled(autoSyncEnabled);

        RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
        AtomicInteger autoSyncCount = new AtomicInteger(0);
        TaskRepository repository = new TaskRepository(db, prefs, alarms, autoSyncCount::incrementAndGet);

        Task existing = new Task("Delete me", "", dayMillis(5, 10, 10), "NONE", 1);
        existing.setId(15);
        existing.setDirty(false);
        dao.insertWithExplicitId(existing);

        repository.deleteTaskSync(existing);

        assertEquals(List.of(15), alarms.cancelledTaskIds, scenario);
        assertNull(dao.getTaskById(15), scenario);
        assertEquals(expectedAutoSyncTriggers, autoSyncCount.get(), scenario);

        List<Task> rawRows = dao.getAllTasksIncludingDeleted();
        if (expectSoftDeleteTombstone) {
            assertEquals(1, rawRows.size(), scenario);
            assertTrue(rawRows.get(0).isDeleted(), scenario);
            assertTrue(rawRows.get(0).isDirty(), scenario);
        } else {
            assertTrue(rawRows.isEmpty(), scenario);
        }
    }

    @Nested
    class CrudExcludeAndImportTests {

        private InMemoryTaskDao dao;
        private RecordingAlarmScheduler alarms;
        private AtomicInteger autoSyncCount;
        private TaskRepository repository;

        @BeforeEach
        void setUp() {
            dao = new InMemoryTaskDao();
            FakeAppDatabase db = new FakeAppDatabase(dao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            prefs.setGoogleAccountEmail("user@example.com");
            prefs.setAutoSyncEnabled(true);
            alarms = new RecordingAlarmScheduler();
            autoSyncCount = new AtomicInteger(0);
            repository = new TaskRepository(db, prefs, alarms, autoSyncCount::incrementAndGet);
        }

        @Test
        void insertUpdateAndExcludeOccurrence_maintainSyncMetadataAndAlarms() {
            Task task = new Task("Daily habit", "Desc", dayMillis(5, 1, 9), "DAILY", 1);
            task.setSyncUuid("");
            repository.insertTaskSync(task);

            assertTrue(task.getId() > 0);
            assertNotNull(task.getSyncUuid());
            assertFalse(task.getSyncUuid().isEmpty());
            assertTrue(task.isDirty());
            assertEquals(1, alarms.scheduledTaskIds.size());
            assertEquals(1, autoSyncCount.get());

            task.setDirty(false);
            task.setTitle("Updated title");
            repository.updateTaskSync(task);
            Task updated = dao.getTaskById(task.getId());
            assertNotNull(updated);
            assertTrue(updated.isDirty());
            assertEquals(2, alarms.scheduledTaskIds.size());
            assertEquals(2, autoSyncCount.get());

            long excludedDay = dayMillis(5, 3, 9);
            repository.excludeOccurrenceSync(task.getId(), excludedDay);
            assertFalse(RecurrenceUtils.isTaskOccurringOn(
                    dao.getTaskById(task.getId()),
                    RecurrenceUtils.toLocalDate(excludedDay)
            ));
            assertEquals(3, alarms.scheduledTaskIds.size());
            assertEquals(3, autoSyncCount.get());
        }

        @Test
        void importTasksSync_deduplicatesAndHandlesReplaceExistingInGoogleDriveMode() {
            long t1Time = dayMillis(6, 1, 10);
            long t2Time = dayMillis(6, 2, 11);

            Task existing = new Task("Existing", "Note", t1Time, "NONE", 1);
            repository.insertTaskSync(existing);
            alarms.scheduledTaskIds.clear();
            alarms.cancelledTaskIds.clear();
            autoSyncCount.set(0);

            Task duplicate = new Task("Existing", "Note", t1Time, "NONE", 1);
            Task brandNew = new Task("New", "", t2Time, "DAILY", 1);
            int[] mergeCounts = repository.importTasksSync(Arrays.asList(duplicate, brandNew), false);

            assertArrayEquals(new int[]{1, 1}, mergeCounts);
            assertEquals(2, dao.getAllTasks().size());
            assertEquals(1, alarms.scheduledTaskIds.size());
            assertEquals(1, autoSyncCount.get());

            alarms.scheduledTaskIds.clear();
            alarms.cancelledTaskIds.clear();
            Task replacement = new Task("Replacement", "", dayMillis(6, 5, 12), "NONE", 1);
            int[] replaceCounts = repository.importTasksSync(List.of(replacement), true);

            assertArrayEquals(new int[]{1, 0}, replaceCounts);
            assertEquals(2, alarms.cancelledTaskIds.size());
            assertEquals(1, alarms.scheduledTaskIds.size());
            assertEquals(1, dao.getAllTasks().size());
            assertEquals("Replacement", dao.getAllTasks().get(0).getTitle());
            assertEquals(3, dao.getAllTasksIncludingDeleted().size());
        }
    }

    @Nested
    class OverdueAndPastCompletionTests {

        static Stream<Arguments> overdueCases() {
            long today = dayMillis(6, 10, 14);
            long yesterday = dayMillis(6, 9, 14);
            long twoDaysAgo = dayMillis(6, 8, 14);
            long tomorrow = dayMillis(6, 11, 14);

            Task pastUncompleted = new Task("Past active", "", yesterday, TaskConstants.RECURRENCE_NONE, 1);

            Task pastCompleted = new Task("Past done", "", yesterday, TaskConstants.RECURRENCE_NONE, 1);
            pastCompleted.setCompleted(true);

            Task todayUncompleted = new Task("Today active", "", today, TaskConstants.RECURRENCE_NONE, 1);
            Task futureUncompleted = new Task("Future active", "", tomorrow, TaskConstants.RECURRENCE_NONE, 1);

            Task recurringAllDone = new Task("Recurring done", "", twoDaysAgo, TaskConstants.RECURRENCE_DAILY, 1);
            recurringAllDone.setCompletedDates(
                    RecurrenceUtils.addDateToCsv(
                            RecurrenceUtils.addDateToCsv("", twoDaysAgo),
                            yesterday
                    )
            );

            Task recurringMissingYesterday = new Task("Recurring gap", "", twoDaysAgo, TaskConstants.RECURRENCE_DAILY, 1);
            recurringMissingYesterday.setCompletedDates(RecurrenceUtils.addDateToCsv("", twoDaysAgo));

            Task recurringExcludedYesterday = new Task("Recurring excluded", "", twoDaysAgo, TaskConstants.RECURRENCE_DAILY, 1);
            recurringExcludedYesterday.setCompletedDates(RecurrenceUtils.addDateToCsv("", twoDaysAgo));
            recurringExcludedYesterday.setExcludedDates(RecurrenceUtils.addDateToCsv("", yesterday));

            return Stream.of(
                    Arguments.of("Empty list", List.of(), today, false),
                    Arguments.of("Today task only", List.of(todayUncompleted), today, false),
                    Arguments.of("Future task only", List.of(futureUncompleted), today, false),
                    Arguments.of("Past one-time already completed", List.of(pastCompleted), today, false),
                    Arguments.of("Past one-time active", List.of(pastUncompleted), today, true),
                    Arguments.of("Recurring with all past days completed", List.of(recurringAllDone), today, false),
                    Arguments.of("Recurring missing yesterday", List.of(recurringMissingYesterday), today, true),
                    Arguments.of("Recurring with excluded yesterday and done day before",
                            List.of(recurringExcludedYesterday), today, false)
            );
        }

        @ParameterizedTest(name = "{index}: {0}")
        @MethodSource("overdueCases")
        void hasOverdueUncompletedTasksDetectsPastGaps(
                String scenario,
                List<Task> tasks,
                long referenceDayMillis,
                boolean expectedOverdue
        ) {
            assertEquals(expectedOverdue, TaskRepository.hasOverdueUncompletedTasks(tasks, referenceDayMillis), scenario);
        }

        @Test
        void markPastTasksAsCompletedSyncCompletesPastOneTimeAndRecurringOccurrences() {
            InMemoryTaskDao dao = new InMemoryTaskDao();
            FakeAppDatabase db = new FakeAppDatabase(dao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
            prefs.setGoogleAccountEmail("user@example.com");
            prefs.setAutoSyncEnabled(true);
            RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
            AtomicInteger autoSyncCount = new AtomicInteger(0);
            TaskRepository repository = new TaskRepository(db, prefs, alarms, autoSyncCount::incrementAndGet);

            long threeDaysAgo = dayMillis(6, 7, 9);
            long twoDaysAgo = dayMillis(6, 8, 9);
            long yesterday = dayMillis(6, 9, 9);
            long today = dayMillis(6, 10, 9);
            long tomorrow = dayMillis(6, 11, 9);

            Task pastOneTime = new Task("Past bill", "", yesterday, TaskConstants.RECURRENCE_NONE, 1);
            pastOneTime.setId(1);
            pastOneTime.setDirty(false);
            dao.insertWithExplicitId(pastOneTime);

            Task tomorrowOneTime = new Task("Tomorrow call", "", tomorrow, TaskConstants.RECURRENCE_NONE, 1);
            tomorrowOneTime.setId(2);
            tomorrowOneTime.setDirty(false);
            dao.insertWithExplicitId(tomorrowOneTime);

            Task dailyHabit = new Task("Habit", "", threeDaysAgo, TaskConstants.RECURRENCE_DAILY, 1);
            dailyHabit.setId(3);
            dailyHabit.setDirty(false);
            dailyHabit.setExcludedDates(RecurrenceUtils.addDateToCsv("", twoDaysAgo));
            dao.insertWithExplicitId(dailyHabit);

            int updated = repository.markPastTasksAsCompletedSync(today);

            Task reloadedPast = dao.getTaskById(1);
            Task reloadedTomorrow = dao.getTaskById(2);
            Task reloadedHabit = dao.getTaskById(3);

            assertAll(
                    () -> assertEquals(2, updated),
                    () -> assertNotNull(reloadedPast),
                    () -> assertTrue(reloadedPast.isCompleted()),
                    () -> assertTrue(reloadedPast.isDirty()),
                    () -> assertNotNull(reloadedTomorrow),
                    () -> assertFalse(reloadedTomorrow.isCompleted()),
                    () -> assertNotNull(reloadedHabit),
                    () -> assertTrue(RecurrenceUtils.isOccurrenceCompleted(reloadedHabit, threeDaysAgo)),
                    () -> assertFalse(RecurrenceUtils.isOccurrenceCompleted(reloadedHabit, twoDaysAgo)),
                    () -> assertTrue(RecurrenceUtils.isOccurrenceCompleted(reloadedHabit, yesterday)),
                    () -> assertFalse(RecurrenceUtils.isOccurrenceCompleted(reloadedHabit, today)),
                    () -> assertTrue(reloadedHabit.isDirty()),
                    () -> assertEquals(List.of(1), alarms.cancelledTaskIds),
                    () -> assertEquals(List.of(3), alarms.scheduledTaskIds),
                    () -> assertEquals(1, autoSyncCount.get())
            );

            int secondRunUpdated = repository.markPastTasksAsCompletedSync(today);
            assertAll(
                    () -> assertEquals(0, secondRunUpdated),
                    () -> assertEquals(1, autoSyncCount.get())
            );
        }
    }

    @Nested
    class AccountDisconnectCleanupTests {

        @ParameterizedTest
        @CsvSource({
                "true, 0, 0, 1",
                "false, 1, 1, 0"
        })
        void cleanupAfterAccountDisconnectSyncHandlesDeleteAndKeepModes(
                boolean deleteLocalTasks,
                int expectedActiveCount,
                int expectedRawCount,
                int expectedCancelCalls
        ) {
            InMemoryTaskDao dao = new InMemoryTaskDao();
            FakeAppDatabase db = new FakeAppDatabase(dao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
            TaskRepository repository = new TaskRepository(db, prefs, alarms, () -> {});

            Task active = new Task("Active", "", dayMillis(6, 5, 10), TaskConstants.RECURRENCE_NONE, 1);
            active.setId(11);
            dao.insertWithExplicitId(active);

            Task tombstone = new Task("Deleted tombstone", "", dayMillis(6, 6, 10), TaskConstants.RECURRENCE_NONE, 1);
            tombstone.setId(12);
            tombstone.setDeleted(true);
            dao.insertWithExplicitId(tombstone);

            repository.cleanupAfterAccountDisconnectSync(deleteLocalTasks);

            assertAll(
                    () -> assertEquals(expectedActiveCount, dao.getAllTasks().size()),
                    () -> assertEquals(expectedRawCount, dao.getAllTasksIncludingDeleted().size()),
                    () -> assertEquals(expectedCancelCalls, alarms.cancelledTaskIds.size())
            );
        }
    }

    @Nested
    class RangeReadAndCsvRepositoryTests {

        @Test
        void getTasksForRangeSyncAndCsvExportImportWorkEndToEnd() throws IOException {
            InMemoryTaskDao sourceDao = new InMemoryTaskDao();
            FakeAppDatabase sourceDb = new FakeAppDatabase(sourceDao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
            TaskRepository sourceRepo = new TaskRepository(sourceDb, prefs, alarms, () -> {});

            long start = dayMillis(7, 1, 0);
            long inside = dayMillis(7, 2, 12);
            long end = dayMillis(7, 5, 23);
            long outside = dayMillis(7, 8, 12);

            sourceRepo.insertTaskSync(new Task("Inside;Task", "Line1\nLine2", inside, TaskConstants.RECURRENCE_NONE, 1));
            sourceRepo.insertTaskSync(new Task("Outside", "", outside, TaskConstants.RECURRENCE_NONE, 1));
            sourceRepo.insertTaskSync(new Task("Daily", "", start, TaskConstants.RECURRENCE_DAILY, 1));

            TaskRepository.RangeTasksSnapshot range = sourceRepo.getTasksForRangeSync(start, end);
            assertAll(
                    () -> assertEquals(1, range.oneTimeTasks().size()),
                    () -> assertEquals("Inside;Task", range.oneTimeTasks().get(0).getTitle()),
                    () -> assertEquals(1, range.recurringTasks().size())
            );

            String csv = sourceRepo.exportTasksToCsvSync();

            InMemoryTaskDao targetDao = new InMemoryTaskDao();
            FakeAppDatabase targetDb = new FakeAppDatabase(targetDao);
            RecordingAlarmScheduler targetAlarms = new RecordingAlarmScheduler();
            TaskRepository targetRepo = new TaskRepository(targetDb, prefs, targetAlarms, () -> {});

            int[] firstImport = targetRepo.importTasksFromCsvSync(new BufferedReader(new StringReader(csv)), false);
            int[] duplicateImport = targetRepo.importTasksFromCsvSync(new BufferedReader(new StringReader(csv)), false);

            assertAll(
                    () -> assertArrayEquals(new int[]{3, 0}, firstImport),
                    () -> assertArrayEquals(new int[]{0, 3}, duplicateImport),
                    () -> assertEquals(3, targetRepo.getAllTasksSync().size()),
                    () -> assertEquals(3, targetAlarms.scheduledTaskIds.size())
            );
        }
    }

    @Nested
    class UpdatedAtMonotonicityTests {

        @ParameterizedTest(name = "previousUpdatedAtOffsetMs={0}")
        @CsvSource({"-60000", "0", "60000", "3600000"})
        void nextUpdatedAt_alwaysExceedsPreviousAndIsAtLeastNow(long offsetFromNowMs) {
            long beforeCall = System.currentTimeMillis();
            long previous = beforeCall + offsetFromNowMs;

            long next = TaskRepository.nextUpdatedAt(previous);

            assertAll(
                    () -> assertTrue(next > previous),
                    () -> assertTrue(next >= beforeCall)
            );
        }

        @ParameterizedTest(name = "recurrenceType={0}")
        @CsvSource({TaskConstants.RECURRENCE_NONE, TaskConstants.RECURRENCE_DAILY})
        void uncheckingTaskWithFutureSkewedUpdatedAt_advancesTimestampAndClearsCompletion(
                String recurrenceType
        ) {
            InMemoryTaskDao dao = new InMemoryTaskDao();
            FakeAppDatabase db = new FakeAppDatabase(dao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
            TaskRepository repository = new TaskRepository(db, prefs, alarms, () -> {});

            long occurrenceMillis = dayMillis(6, 15, 10);
            long skewedFutureTimestamp = System.currentTimeMillis() + 60_000L;

            Task stored = new Task("Skewed task", "", occurrenceMillis, recurrenceType, 1);
            stored.setId(91);
            stored.setUpdatedAt(skewedFutureTimestamp);
            stored.setDirty(false);
            if (TaskConstants.RECURRENCE_NONE.equals(recurrenceType)) {
                stored.setCompleted(true);
            } else {
                stored.setCompletedDates(RecurrenceUtils.addDateToCsv("", occurrenceMillis));
            }
            dao.insertWithExplicitId(stored);

            Task uiCopy = TaskConstants.RECURRENCE_NONE.equals(recurrenceType)
                    ? stored
                    : stored.createOccurrence(occurrenceMillis);

            repository.toggleTaskCompletionSync(uiCopy, false);

            Task reloaded = dao.getTaskById(91);
            assertNotNull(reloaded);
            assertAll(
                    () -> assertTrue(reloaded.getUpdatedAt() > skewedFutureTimestamp),
                    () -> assertTrue(reloaded.isDirty()),
                    () -> assertFalse(RecurrenceUtils.isOccurrenceCompleted(reloaded, occurrenceMillis))
            );
        }
    }

    @Nested
    class DataVersionAndCsvDeduplicationTests {

        @ParameterizedTest(name = "{index}: {0}")
        @CsvSource(
                nullValues = "NULL",
                value = {
                        "Matching null vs empty descriptions produce equal keys, Title, 1700000000000, NULL, NONE, Title, 1700000000000, '', NONE, true",
                        "Matching non-empty descriptions produce equal keys, Title, 1700000000000, Notes, DAILY, Title, 1700000000000, Notes, DAILY, true",
                        "Different title produces distinct key, Title A, 1700000000000, '', NONE, Title B, 1700000000000, '', NONE, false",
                        "Different timestamp produces distinct key, Title, 1700000000000, '', NONE, Title, 1700000060000, '', NONE, false",
                        "Different description produces distinct key, Title, 1700000000000, Desc 1, NONE, Title, 1700000000000, Desc 2, NONE, false",
                        "Different recurrence produces distinct key, Title, 1700000000000, '', NONE, Title, 1700000000000, '', DAILY, false"
                }
        )
        void importDeduplicationKey_matchesNormalizedFields(
                String scenario,
                String titleA,
                long dtA,
                String descA,
                String recA,
                String titleB,
                long dtB,
                String descB,
                String recB,
                boolean expectedEqual
        ) {
            Task a = new Task(titleA, descA, dtA, recA, 1);
            Task b = new Task(titleB, descB, dtB, recB, 1);

            TaskRepository.ImportDeduplicationKey keyA = TaskRepository.ImportDeduplicationKey.of(a);
            TaskRepository.ImportDeduplicationKey keyB = TaskRepository.ImportDeduplicationKey.of(b);

            assertEquals(expectedEqual, keyA.equals(keyB), scenario);
            if (expectedEqual) {
                assertEquals(keyA.hashCode(), keyB.hashCode(), scenario);
            }
        }

        @Test
        void importTasksSync_deduplicatesWithinBatchAndAgainstExistingInLinearTime() {
            InMemoryTaskDao dao = new InMemoryTaskDao();
            FakeAppDatabase db = new FakeAppDatabase(dao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
            TaskRepository repository = new TaskRepository(db, prefs, alarms, () -> {});

            long t1 = dayMillis(7, 10, 9);
            long t2 = dayMillis(7, 11, 10);

            Task existing = new Task("Existing", null, t1, TaskConstants.RECURRENCE_NONE, 1);
            repository.insertTaskSync(existing);

            Task dupWithEmptyDesc = new Task("Existing", "", t1, TaskConstants.RECURRENCE_NONE, 1);
            Task newFirst = new Task("Imported", "Detail", t2, TaskConstants.RECURRENCE_DAILY, 1);
            Task dupWithinBatch = new Task("Imported", "Detail", t2, TaskConstants.RECURRENCE_DAILY, 1);

            long versionBefore = TaskRepository.getDataVersion();
            int[] counts = repository.importTasksSync(Arrays.asList(dupWithEmptyDesc, newFirst, dupWithinBatch), false);

            assertAll(
                    () -> assertArrayEquals(new int[]{1, 2}, counts),
                    () -> assertEquals(2, dao.getAllTasks().size()),
                    () -> assertTrue(TaskRepository.getDataVersion() > versionBefore)
            );
        }

        @Test
        void dataVersion_incrementsOnMutationsAndRemainsUnchangedWhenNothingChanges() {
            InMemoryTaskDao dao = new InMemoryTaskDao();
            FakeAppDatabase db = new FakeAppDatabase(dao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
            TaskRepository repository = new TaskRepository(db, prefs, alarms, () -> {});

            Task task = new Task("Task", "", dayMillis(7, 12, 10), TaskConstants.RECURRENCE_NONE, 1);
            long v0 = TaskRepository.getDataVersion();
            repository.insertTaskSync(task);
            long v1 = TaskRepository.getDataVersion();

            task.setTitle("Updated");
            repository.updateTaskSync(task);
            long v2 = TaskRepository.getDataVersion();

            repository.toggleTaskCompletionSync(task, true);
            long v3 = TaskRepository.getDataVersion();

            // Importing only duplicates must not bump data version
            int[] dupOnly = repository.importTasksSync(
                    List.of(new Task("Updated", "", task.getDateTime(), TaskConstants.RECURRENCE_NONE, 1)),
                    false
            );
            long vAfterNoOpImport = TaskRepository.getDataVersion();

            repository.deleteTaskSync(task);
            long v4 = TaskRepository.getDataVersion();

            assertAll(
                    () -> assertTrue(v1 > v0),
                    () -> assertTrue(v2 > v1),
                    () -> assertTrue(v3 > v2),
                    () -> assertArrayEquals(new int[]{0, 1}, dupOnly),
                    () -> assertEquals(v3, vAfterNoOpImport),
                    () -> assertTrue(v4 > v3)
            );
        }
    }

    @Nested
    class DeleteUndoRestoreTests {

        @ParameterizedTest(name = "googleDriveMode={0}")
        @ValueSource(booleans = {false, true})
        void deleteAndRestoreWholeTask_preservesFieldsScheduleAndIsIdempotent(boolean googleDriveMode) {
            InMemoryTaskDao dao = new InMemoryTaskDao();
            FakeAppDatabase db = new FakeAppDatabase(dao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            if (googleDriveMode) {
                prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
                prefs.setGoogleAccountEmail("user@example.com");
            }
            RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
            AtomicInteger syncTriggers = new AtomicInteger();
            TaskRepository repository = new TaskRepository(db, prefs, alarms, syncTriggers::incrementAndGet);

            long originalStart = dayMillis(7, 1, 9);
            Task task = new Task("Series", "Details", originalStart, TaskConstants.RECURRENCE_WEEKLY, 2);
            task.setRecurrenceDays(RecurrenceUtils.DAY_MONDAY + "," + RecurrenceUtils.DAY_WEDNESDAY);
            task.setCompletedDates("2026-07-01");
            task.setExcludedDates("2026-07-06");
            task.setEndType(TaskConstants.END_AFTER_OCCURRENCES);
            task.setEndOccurrences(5);
            task.setBackgroundColor(0xFF2196F3);
            task.setReminderType(TaskConstants.REMINDER_CUSTOM);
            task.setReminderInterval(2);
            task.setReminderUnit(TaskConstants.UNIT_HOURS);
            repository.insertTaskSync(task);

            String expectedUuid = task.getSyncUuid();
            int insertedId = task.getId();
            int expectedSyncCountAfterDelete = googleDriveMode ? 2 : 0;

            TaskRepository.DeleteUndoSnapshot snapshot = repository.deleteTaskByIdWithUndoSync(insertedId);
            assertNotNull(snapshot);

            assertAll(
                    () -> assertTrue(snapshot.deletedWholeTask()),
                    () -> assertEquals(0L, snapshot.excludedOccurrenceMillis()),
                    () -> assertEquals(originalStart, snapshot.taskSnapshot().getDateTime()),
                    () -> assertEquals(expectedUuid, snapshot.taskSnapshot().getSyncUuid()),
                    () -> assertEquals("2026-07-06", snapshot.taskSnapshot().getExcludedDates()),
                    () -> assertNull(dao.getTaskById(insertedId)),
                    () -> assertEquals(1, alarms.cancelledTaskIds.size()),
                    () -> assertEquals(expectedSyncCountAfterDelete, syncTriggers.get()),
                    () -> assertEquals(googleDriveMode ? 1 : 0, dao.getAllTasksIncludingDeleted().size()),
                    () -> assertNull(repository.deleteTaskByIdWithUndoSync(999))
            );

            long versionBeforeRestore = TaskRepository.getDataVersion();
            boolean firstRestore = repository.restoreDeletedTaskSync(snapshot);
            long versionAfterFirstRestore = TaskRepository.getDataVersion();
            boolean duplicateRestore = repository.restoreDeletedTaskSync(snapshot);
            long versionAfterDuplicateRestore = TaskRepository.getDataVersion();

            List<Task> activeTasks = dao.getAllTasks();
            assertEquals(1, activeTasks.size());
            Task restored = activeTasks.get(0);
            int expectedSyncCountAfterRestore = googleDriveMode ? 3 : 0;

            assertAll(
                    () -> assertTrue(firstRestore),
                    () -> assertFalse(duplicateRestore),
                    () -> assertTrue(versionAfterFirstRestore > versionBeforeRestore),
                    () -> assertEquals(versionAfterFirstRestore, versionAfterDuplicateRestore),
                    () -> assertEquals("Series", restored.getTitle()),
                    () -> assertEquals("Details", restored.getDescription()),
                    () -> assertEquals(originalStart, restored.getDateTime()),
                    () -> assertEquals(expectedUuid, restored.getSyncUuid()),
                    () -> assertEquals("2026-07-01", restored.getCompletedDates()),
                    () -> assertEquals("2026-07-06", restored.getExcludedDates()),
                    () -> assertEquals(TaskConstants.END_AFTER_OCCURRENCES, restored.getEndType()),
                    () -> assertEquals(5, restored.getEndOccurrences()),
                    () -> assertEquals(0xFF2196F3, restored.getBackgroundColor()),
                    () -> assertEquals(TaskConstants.REMINDER_CUSTOM, restored.getReminderType()),
                    () -> assertEquals(2, restored.getReminderInterval()),
                    () -> assertEquals(TaskConstants.UNIT_HOURS, restored.getReminderUnit()),
                    () -> assertFalse(restored.isDeleted()),
                    () -> assertTrue(restored.isDirty()),
                    () -> assertEquals(2, alarms.scheduledTaskIds.size()),
                    () -> assertEquals(expectedSyncCountAfterRestore, syncTriggers.get())
            );
        }

        @ParameterizedTest(name = "googleDriveMode={0}")
        @ValueSource(booleans = {false, true})
        void excludeAndRestoreSingleOccurrence_removesOnlyTargetDateAndIsIdempotent(boolean googleDriveMode) {
            InMemoryTaskDao dao = new InMemoryTaskDao();
            FakeAppDatabase db = new FakeAppDatabase(dao);
            PreferencesManager prefs = new PreferencesManager(new InMemorySharedPreferences());
            if (googleDriveMode) {
                prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
                prefs.setGoogleAccountEmail("user@example.com");
            }
            RecordingAlarmScheduler alarms = new RecordingAlarmScheduler();
            AtomicInteger syncTriggers = new AtomicInteger();
            TaskRepository repository = new TaskRepository(db, prefs, alarms, syncTriggers::incrementAndGet);

            Task task = new Task("Daily", "", dayMillis(7, 1, 9), TaskConstants.RECURRENCE_DAILY, 1);
            task.setExcludedDates("2026-07-02");
            repository.insertTaskSync(task);

            long excludedOcc = dayMillis(7, 10, 9);
            TaskRepository.DeleteUndoSnapshot snapshot =
                    repository.excludeOccurrenceWithUndoSync(task.getId(), excludedOcc);
            assertNotNull(snapshot);

            Task afterExclude = dao.getTaskById(task.getId());
            assertNotNull(afterExclude);
            assertAll(
                    () -> assertFalse(snapshot.deletedWholeTask()),
                    () -> assertEquals(excludedOcc, snapshot.excludedOccurrenceMillis()),
                    () -> assertEquals("2026-07-02", snapshot.taskSnapshot().getExcludedDates()),
                    () -> assertEquals("2026-07-02,2026-07-10", afterExclude.getExcludedDates())
            );

            long updatedAtAfterExclude = afterExclude.getUpdatedAt();
            long versionBeforeRestore = TaskRepository.getDataVersion();
            boolean restored = repository.restoreDeletedTaskSync(snapshot);
            boolean duplicateRestore = repository.restoreDeletedTaskSync(snapshot);
            Task afterRestore = dao.getTaskById(task.getId());
            assertNotNull(afterRestore);

            assertAll(
                    () -> assertTrue(restored),
                    () -> assertFalse(duplicateRestore),
                    () -> assertTrue(TaskRepository.getDataVersion() > versionBeforeRestore),
                    () -> assertEquals("2026-07-02", afterRestore.getExcludedDates()),
                    () -> assertTrue(afterRestore.getUpdatedAt() > updatedAtAfterExclude),
                    () -> assertEquals(3, alarms.scheduledTaskIds.size()),
                    () -> assertEquals(googleDriveMode ? 3 : 0, syncTriggers.get()),
                    () -> assertNull(repository.excludeOccurrenceWithUndoSync(999, excludedOcc))
            );

            // Undoing an excluded occurrence after the whole parent task was removed must cleanly return false
            repository.deleteTaskSync(afterRestore);
            assertFalse(repository.restoreDeletedTaskSync(snapshot));
        }

        @Test
        void taskCopyAndPendingUndoBuffer_isolateStateAndConsumeOnce() {
            Task original = new Task("Original", "Notes", dayMillis(8, 5, 14), TaskConstants.RECURRENCE_MONTHLY, 2);
            original.setId(42);
            original.setBackgroundColor(0xFF4CAF50);
            original.setCompletedDates("2026-08-05");
            original.setExcludedDates("2026-10-05");
            original.setEndType(TaskConstants.END_UNTIL_DATE);
            original.setEndDate(dayMillis(12, 31, 23));
            original.setReminderType(TaskConstants.REMINDER_15M_BEFORE);

            Task copied = original.copy();
            original.setTitle("Mutated");
            original.setExcludedDates("");

            assertAll(
                    () -> assertNotSame(original, copied),
                    () -> assertEquals(42, copied.getId()),
                    () -> assertEquals("Original", copied.getTitle()),
                    () -> assertEquals("Notes", copied.getDescription()),
                    () -> assertEquals("2026-08-05", copied.getCompletedDates()),
                    () -> assertEquals("2026-10-05", copied.getExcludedDates()),
                    () -> assertEquals(0xFF4CAF50, copied.getBackgroundColor()),
                    () -> assertEquals(TaskConstants.REMINDER_15M_BEFORE, copied.getReminderType())
            );

            TaskRepository.DeleteUndoSnapshot pending =
                    new TaskRepository.DeleteUndoSnapshot(copied, true, 0L);
            TaskRepository.setPendingDeleteUndo(pending);

            TaskRepository.DeleteUndoSnapshot firstRead = TaskRepository.consumePendingDeleteUndo();
            TaskRepository.DeleteUndoSnapshot secondRead = TaskRepository.consumePendingDeleteUndo();

            assertAll(
                    () -> assertSame(pending, firstRead),
                    () -> assertNull(secondRead)
            );
        }
    }
}
