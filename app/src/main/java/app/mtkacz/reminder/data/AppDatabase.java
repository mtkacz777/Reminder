package app.mtkacz.reminder.data;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Primary Room database ({@code reminder_database}, schema version 9) storing {@link Task} entities.
 *
 * <p>Provides a shared single-threaded {@link #databaseExecutor} for off-main-thread database and I/O
 * operations, along with non-destructive schema migrations preserving user tasks and Google Drive
 * synchronization metadata.
 */
@Database(entities = {Task.class}, version = 9)
public abstract class AppDatabase extends RoomDatabase {
    private static AppDatabase instance;

    /**
     * Single-threaded executor used by repositories and ViewModels for serialized Room and local I/O tasks.
     */
    public static final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();

    /**
     * Non-destructive migration from version 7 to 8 adding Google Drive synchronization columns
     * ({@code syncUuid}, {@code updatedAt}, {@code isDeleted}, {@code isDirty}) and populating UUIDv4
     * identifiers for existing tasks.
     */
    public static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE tasks ADD COLUMN syncUuid TEXT");
            database.execSQL("ALTER TABLE tasks ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE tasks ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE tasks ADD COLUMN isDirty INTEGER NOT NULL DEFAULT 1");

            database.execSQL("UPDATE tasks SET "
                    + "syncUuid = lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)),2) || '-' || substr('89ab', 1 + (abs(random()) % 4), 1) || substr(hex(randomblob(2)),2) || '-' || hex(randomblob(6))), "
                    + "updatedAt = CAST(strftime('%s','now') AS INTEGER) * 1000 "
                    + "WHERE syncUuid IS NULL OR syncUuid = ''");
        }
    };

    /**
     * Non-destructive migration from version 8 to 9 creating an index on {@code tasks(syncUuid)}
     * for fast UUID lookups during cloud synchronization.
     */
    public static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("CREATE INDEX IF NOT EXISTS index_tasks_syncUuid ON tasks(syncUuid)");
        }
    };

    /**
     * Returns the {@link TaskDao} for querying and mutating the {@code tasks} table.
     *
     * <p>Note: Application code should mutate tasks via {@link TaskRepository} rather than calling
     * {@link TaskDao} directly so sync flags, alarm schedules, and auto-sync triggers stay consistent.
     *
     * @return the DAO instance managed by Room
     */
    public abstract TaskDao taskDao();

    /**
     * Returns the process-wide singleton {@link AppDatabase} instance configured with explicit migrations.
     *
     * @param context any Android {@link Context}; its application context is retained
     * @return the singleton {@link AppDatabase} instance
     */
    public static synchronized AppDatabase getInstance(Context context) {
        if (instance == null) {
            instance = Room.databaseBuilder(context.getApplicationContext(),
                    AppDatabase.class, "reminder_database")
                    .addMigrations(MIGRATION_7_8, MIGRATION_8_9)
                    .build();
        }
        return instance;
    }
}