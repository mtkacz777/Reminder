package app.mtkacz.reminder.testutil;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.InvalidationTracker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskDao;

public final class InMemoryTestFakes {

    private InMemoryTestFakes() {
    }

    public static class FakeAppDatabase extends AppDatabase {
        private final TaskDao dao;

        public FakeAppDatabase(@NonNull TaskDao dao) {
            this.dao = dao;
        }

        @Override
        public TaskDao taskDao() {
            return dao;
        }

        @Override
        public void runInTransaction(@NonNull Runnable body) {
            body.run();
        }

        @NonNull
        @Override
        protected InvalidationTracker createInvalidationTracker() {
            return new InvalidationTracker(this, new HashMap<>(), new HashMap<>(), "tasks");
        }

        @Override
        public void clearAllTables() {
            dao.deleteAll();
        }
    }

    public static class InMemoryTaskDao implements TaskDao {
        private final List<Task> tasks = new ArrayList<>();
        private int nextId = 1;

        public void insertWithExplicitId(@NonNull Task task) {
            tasks.add(task);
            if (task.getId() >= nextId) {
                nextId = task.getId() + 1;
            }
        }

        @Override
        public long insert(Task task) {
            task.setId(nextId++);
            tasks.add(task);
            return task.getId();
        }

        @Override
        public void update(Task task) {
            for (int i = 0; i < tasks.size(); i++) {
                if (tasks.get(i).getId() == task.getId()) {
                    tasks.set(i, task);
                    return;
                }
            }
        }

        @Override
        public void delete(Task task) {
            tasks.removeIf(t -> t.getId() == task.getId());
        }

        @Override
        public void deleteAll() {
            tasks.clear();
        }

        @Override
        public List<Task> getAllTasks() {
            List<Task> result = new ArrayList<>();
            for (Task t : tasks) {
                if (!t.isDeleted()) {
                    result.add(t);
                }
            }
            result.sort(Comparator.comparingLong(Task::getDateTime));
            return result;
        }

        @Override
        public List<Task> getOneTimeTasksForDay(long startOfDay, long endOfDay) {
            List<Task> result = new ArrayList<>();
            for (Task t : tasks) {
                if (!t.isDeleted()
                        && t.getDateTime() >= startOfDay
                        && t.getDateTime() <= endOfDay
                        && "NONE".equals(t.getRecurrenceType())) {
                    result.add(t);
                }
            }
            result.sort(Comparator.comparingLong(Task::getDateTime));
            return result;
        }

        @Override
        public List<Task> getRecurringTasks() {
            List<Task> result = new ArrayList<>();
            for (Task t : tasks) {
                if (!t.isDeleted() && !"NONE".equals(t.getRecurrenceType())) {
                    result.add(t);
                }
            }
            return result;
        }

        @Override
        public Task getTaskById(int id) {
            for (Task t : tasks) {
                if (t.getId() == id && !t.isDeleted()) {
                    return t;
                }
            }
            return null;
        }

        @Override
        public List<Task> getAllTasksIncludingDeleted() {
            return new ArrayList<>(tasks);
        }

        @Override
        public Task getTaskBySyncUuid(String syncUuid) {
            for (Task t : tasks) {
                if (syncUuid != null && syncUuid.equals(t.getSyncUuid())) {
                    return t;
                }
            }
            return null;
        }

        @Override
        public int getDirtyTaskCount() {
            int count = 0;
            for (Task t : tasks) {
                if (t.isDirty()) {
                    count++;
                }
            }
            return count;
        }

        @Override
        public void clearDirtyFlagsUpTo(long snapshotMillis) {
            for (Task t : tasks) {
                if (t.isDirty() && t.getUpdatedAt() <= snapshotMillis) {
                    t.setDirty(false);
                }
            }
        }

        @Override
        public void purgeSyncedDeletedTasks(long olderThanMillis) {
            tasks.removeIf(t -> t.isDeleted() && !t.isDirty() && t.getUpdatedAt() < olderThanMillis);
        }

        @Override
        public void purgeAllDeletedTasks() {
            tasks.removeIf(Task::isDeleted);
        }
    }

    public static class InMemorySharedPreferences implements SharedPreferences {
        private final Map<String, Object> data = new HashMap<>();

        @Override
        public Map<String, ?> getAll() {
            return new HashMap<>(data);
        }

        @Nullable
        @Override
        public String getString(String key, @Nullable String defValue) {
            Object val = data.get(key);
            return val instanceof String ? (String) val : defValue;
        }

        @Nullable
        @Override
        @SuppressWarnings("unchecked")
        public Set<String> getStringSet(String key, @Nullable Set<String> defValues) {
            Object val = data.get(key);
            return val instanceof Set ? (Set<String>) val : defValues;
        }

        @Override
        public int getInt(String key, int defValue) {
            Object val = data.get(key);
            return val instanceof Integer ? (Integer) val : defValue;
        }

        @Override
        public long getLong(String key, long defValue) {
            Object val = data.get(key);
            return val instanceof Long ? (Long) val : defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            Object val = data.get(key);
            return val instanceof Float ? (Float) val : defValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            Object val = data.get(key);
            return val instanceof Boolean ? (Boolean) val : defValue;
        }

        @Override
        public boolean contains(String key) {
            return data.containsKey(key);
        }

        @Override
        public Editor edit() {
            return new Editor() {
                @Override
                public Editor putString(String key, @Nullable String value) {
                    if (value == null) data.remove(key);
                    else data.put(key, value);
                    return this;
                }

                @Override
                public Editor putStringSet(String key, @Nullable Set<String> values) {
                    if (values == null) data.remove(key);
                    else data.put(key, values);
                    return this;
                }

                @Override
                public Editor putInt(String key, int value) {
                    data.put(key, value);
                    return this;
                }

                @Override
                public Editor putLong(String key, long value) {
                    data.put(key, value);
                    return this;
                }

                @Override
                public Editor putFloat(String key, float value) {
                    data.put(key, value);
                    return this;
                }

                @Override
                public Editor putBoolean(String key, boolean value) {
                    data.put(key, value);
                    return this;
                }

                @Override
                public Editor remove(String key) {
                    data.remove(key);
                    return this;
                }

                @Override
                public Editor clear() {
                    data.clear();
                    return this;
                }

                @Override
                public boolean commit() {
                    return true;
                }

                @Override
                public void apply() {
                }
            };
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        }
    }
}
