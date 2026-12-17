package app.mtkacz.reminder.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;

import androidx.annotation.NonNull;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class Migration7To8InstrumentedTest {

    private static final String TEST_DB_NAME = "migration_7_to_8_test.db";
    private Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(TEST_DB_NAME);
    }

    @After
    public void tearDown() {
        context.deleteDatabase(TEST_DB_NAME);
    }

    @Test
    public void migrate7To8_assignsUniqueSyncUuidsAndDefaultSyncColumns() {
        SupportSQLiteOpenHelper.Configuration config = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(TEST_DB_NAME)
                .callback(new SupportSQLiteOpenHelper.Callback(7) {
                    @Override
                    public void onCreate(@NonNull SupportSQLiteDatabase db) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` ("
                                + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                                + "`title` TEXT, "
                                + "`description` TEXT, "
                                + "`dateTime` INTEGER NOT NULL, "
                                + "`isCompleted` INTEGER NOT NULL, "
                                + "`recurrenceType` TEXT, "
                                + "`recurrenceInterval` INTEGER NOT NULL, "
                                + "`recurrenceDays` TEXT, "
                                + "`excludedDates` TEXT, "
                                + "`completedDates` TEXT, "
                                + "`endType` TEXT, "
                                + "`endDate` INTEGER NOT NULL, "
                                + "`endOccurrences` INTEGER NOT NULL, "
                                + "`backgroundColor` INTEGER NOT NULL, "
                                + "`reminderType` TEXT, "
                                + "`reminderInterval` INTEGER NOT NULL, "
                                + "`reminderUnit` TEXT)");
                    }

                    @Override
                    public void onUpgrade(@NonNull SupportSQLiteDatabase db, int oldVersion, int newVersion) {
                    }
                })
                .build();

        SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(config);
        SupportSQLiteDatabase db = helper.getWritableDatabase();

        db.execSQL("INSERT INTO tasks (title, description, dateTime, isCompleted, recurrenceType, recurrenceInterval, recurrenceDays, excludedDates, completedDates, endType, endDate, endOccurrences, backgroundColor, reminderType, reminderInterval, reminderUnit) "
                + "VALUES ('Task One', 'Desc 1', 1700000000000, 0, 'NONE', 1, '', '', '', 'FOREVER', 0, 0, 0, 'NONE', 0, 'DAYS')");
        db.execSQL("INSERT INTO tasks (title, description, dateTime, isCompleted, recurrenceType, recurrenceInterval, recurrenceDays, excludedDates, completedDates, endType, endDate, endOccurrences, backgroundColor, reminderType, reminderInterval, reminderUnit) "
                + "VALUES ('Task Two', 'Desc 2', 1700003600000, 0, 'DAILY', 1, '', '', '', 'FOREVER', 0, 0, 0, 'DAY_BEFORE', 0, 'DAYS')");

        AppDatabase.MIGRATION_7_8.migrate(db);

        try (Cursor cursor = db.query("SELECT id, title, syncUuid, updatedAt, isDeleted, isDirty FROM tasks ORDER BY id ASC")) {
            assertEquals(2, cursor.getCount());

            assertTrue(cursor.moveToFirst());
            String uuid1 = cursor.getString(2);
            long updatedAt1 = cursor.getLong(3);
            int isDeleted1 = cursor.getInt(4);
            int isDirty1 = cursor.getInt(5);

            assertNotNull(uuid1);
            assertEquals(36, uuid1.length());
            assertTrue(updatedAt1 > 0);
            assertEquals(0, isDeleted1);
            assertEquals(1, isDirty1);

            assertTrue(cursor.moveToNext());
            String uuid2 = cursor.getString(2);
            long updatedAt2 = cursor.getLong(3);
            int isDeleted2 = cursor.getInt(4);
            int isDirty2 = cursor.getInt(5);

            assertNotNull(uuid2);
            assertEquals(36, uuid2.length());
            assertNotEquals(uuid1, uuid2);
            assertTrue(updatedAt2 > 0);
            assertEquals(0, isDeleted2);
            assertEquals(1, isDirty2);
        }

        // Also verify MIGRATION_8_9 creates the expected Room index on syncUuid
        AppDatabase.MIGRATION_8_9.migrate(db);

        boolean hasSyncUuidIndex = false;
        try (Cursor idxCursor = db.query("PRAGMA index_list('tasks')")) {
            while (idxCursor.moveToNext()) {
                if ("index_tasks_syncUuid".equals(idxCursor.getString(1))) {
                    hasSyncUuidIndex = true;
                    break;
                }
            }
        }
        assertTrue("Expected index_tasks_syncUuid to exist after MIGRATION_8_9", hasSyncUuidIndex);

        helper.close();
    }
}
