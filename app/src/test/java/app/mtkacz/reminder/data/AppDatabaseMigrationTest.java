package app.mtkacz.reminder.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteTransactionListener;
import android.os.CancellationSignal;
import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteQuery;
import androidx.sqlite.db.SupportSQLiteStatement;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AppDatabaseMigrationTest {

    @Test
    public void migration7To8_executesRequiredAlterAndBackfillSqlInOrder() {
        RecordingSupportSQLiteDatabase db = new RecordingSupportSQLiteDatabase();

        AppDatabase.MIGRATION_7_8.migrate(db);

        assertEquals(7, AppDatabase.MIGRATION_7_8.startVersion);
        assertEquals(8, AppDatabase.MIGRATION_7_8.endVersion);
        assertEquals(5, db.executedSql.size());
        assertEquals("ALTER TABLE tasks ADD COLUMN syncUuid TEXT", db.executedSql.get(0));
        assertEquals("ALTER TABLE tasks ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0", db.executedSql.get(1));
        assertEquals("ALTER TABLE tasks ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0", db.executedSql.get(2));
        assertEquals("ALTER TABLE tasks ADD COLUMN isDirty INTEGER NOT NULL DEFAULT 1", db.executedSql.get(3));

        String updateSql = db.executedSql.get(4);
        assertTrue(updateSql.startsWith("UPDATE tasks SET syncUuid = lower(hex(randomblob(4))"));
        assertTrue(updateSql.contains("updatedAt = CAST(strftime('%s','now') AS INTEGER) * 1000"));
        assertTrue(updateSql.endsWith("WHERE syncUuid IS NULL OR syncUuid = ''"));
    }

    @Test
    public void migration8To9_createsSyncUuidIndex() {
        RecordingSupportSQLiteDatabase db = new RecordingSupportSQLiteDatabase();

        AppDatabase.MIGRATION_8_9.migrate(db);

        assertEquals(8, AppDatabase.MIGRATION_8_9.startVersion);
        assertEquals(9, AppDatabase.MIGRATION_8_9.endVersion);
        assertEquals(1, db.executedSql.size());
        assertEquals("CREATE INDEX IF NOT EXISTS index_tasks_syncUuid ON tasks(syncUuid)", db.executedSql.get(0));
    }

    private static class RecordingSupportSQLiteDatabase implements SupportSQLiteDatabase {
        final List<String> executedSql = new ArrayList<>();

        @Override
        public void execSQL(@NonNull String sql) throws SQLException {
            executedSql.add(sql);
        }

        @Override
        public void execSQL(@NonNull String sql, @NonNull Object[] bindArgs) throws SQLException {
            executedSql.add(sql);
        }

        @NonNull
        @Override
        public SupportSQLiteStatement compileStatement(@NonNull String sql) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void beginTransaction() {
        }

        @Override
        public void beginTransactionNonExclusive() {
        }

        @Override
        public void beginTransactionWithListener(@NonNull SQLiteTransactionListener transactionListener) {
        }

        @Override
        public void beginTransactionWithListenerNonExclusive(@NonNull SQLiteTransactionListener transactionListener) {
        }

        @Override
        public void endTransaction() {
        }

        @Override
        public void setTransactionSuccessful() {
        }

        @Override
        public boolean inTransaction() {
            return false;
        }

        @Override
        public boolean isDbLockedByCurrentThread() {
            return false;
        }

        @Override
        public boolean yieldIfContendedSafely() {
            return false;
        }

        @Override
        public boolean yieldIfContendedSafely(long sleepAfterYieldDelayMillis) {
            return false;
        }

        @Override
        public int getVersion() {
            return 7;
        }

        @Override
        public void setVersion(int version) {
        }

        @Override
        public long getMaximumSize() {
            return 0;
        }

        @Override
        public long setMaximumSize(long numBytes) {
            return 0;
        }

        @Override
        public long getPageSize() {
            return 0;
        }

        @Override
        public void setPageSize(long numBytes) {
        }

        @NonNull
        @Override
        public Cursor query(@NonNull String query) {
            throw new UnsupportedOperationException();
        }

        @NonNull
        @Override
        public Cursor query(@NonNull String query, @NonNull Object[] bindArgs) {
            throw new UnsupportedOperationException();
        }

        @NonNull
        @Override
        public Cursor query(@NonNull SupportSQLiteQuery query) {
            throw new UnsupportedOperationException();
        }

        @NonNull
        @Override
        public Cursor query(@NonNull SupportSQLiteQuery query, @Nullable CancellationSignal cancellationSignal) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long insert(@NonNull String table, int conflictAlgorithm, @NonNull ContentValues values) throws SQLException {
            return 0;
        }

        @Override
        public int delete(@NonNull String table, @Nullable String whereClause, @Nullable Object[] whereArgs) {
            return 0;
        }

        @Override
        public int update(@NonNull String table, int conflictAlgorithm, @NonNull ContentValues values, @Nullable String whereClause, @Nullable Object[] whereArgs) {
            return 0;
        }

        @Override
        public boolean isReadOnly() {
            return false;
        }

        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public boolean needUpgrade(int newVersion) {
            return true;
        }

        @Nullable
        @Override
        public String getPath() {
            return null;
        }

        @Override
        public void setLocale(@NonNull Locale locale) {
        }

        @Override
        public void setMaxSqlCacheSize(int cacheSize) {
        }

        @Override
        public void setForeignKeyConstraintsEnabled(boolean enable) {
        }

        @Override
        public boolean enableWriteAheadLogging() {
            return false;
        }

        @Override
        public void disableWriteAheadLogging() {
        }

        @Override
        public boolean isWriteAheadLoggingEnabled() {
            return false;
        }

        @Nullable
        @Override
        public List<Pair<String, String>> getAttachedDbs() {
            return null;
        }

        @Override
        public boolean isDatabaseIntegrityOk() {
            return true;
        }

        @Override
        public void close() throws IOException {
        }
    }
}
