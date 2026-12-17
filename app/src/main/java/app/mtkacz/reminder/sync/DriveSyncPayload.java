package app.mtkacz.reminder.sync;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

/**
 * Root JSON envelope stored in {@link DriveSyncClient#SYNC_FILE_NAME} inside Google Drive
 * {@code appDataFolder}, carrying a schema version, export timestamp, and serialized task list.
 */
public class DriveSyncPayload {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    @SerializedName("schemaVersion")
    public int schemaVersion = CURRENT_SCHEMA_VERSION;

    @SerializedName("exportedAt")
    public long exportedAt;

    @SerializedName("tasks")
    public List<SyncTaskDto> tasks = new ArrayList<>();

    public DriveSyncPayload() {
    }

    public DriveSyncPayload(long exportedAt, List<SyncTaskDto> tasks) {
        this.schemaVersion = CURRENT_SCHEMA_VERSION;
        this.exportedAt = exportedAt;
        this.tasks = tasks != null ? tasks : new ArrayList<>();
    }
}
