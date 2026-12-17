package app.mtkacz.reminder.sync;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.util.List;

import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Repository encapsulating remote Google Drive sync-file preview and cleanup operations,
 * including transparent OAuth token refresh on HTTP 401 responses.
 */
public class CloudDataRepository {

    public record CloudPreviewResult(
            @NonNull String fileName,
            @NonNull String fileId,
            @NonNull String headRevisionId,
            @NonNull String modifiedTime,
            int activeCount,
            int deletedCount,
            @NonNull String prettyJson
    ) {
    }

    @FunctionalInterface
    private interface TokenOperation<T> {
        T run(@NonNull String token) throws IOException, AuthRequiredException;
    }

    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

    private final PreferencesManager prefs;
    private final SyncEngine.TokenProvider tokenProvider;
    private final DriveSyncClient driveClient;

    public CloudDataRepository(@NonNull Context context) {
        final Context appContext = context.getApplicationContext();
        this.prefs = new PreferencesManager(appContext);
        final GoogleAuthManager authManager = new GoogleAuthManager(appContext);
        this.tokenProvider = new SyncEngine.TokenProvider() {
            @Override
            public String getAccessToken() throws AuthRequiredException {
                return authManager.getAccessTokenBlocking();
            }

            @Override
            public void clearAccessToken(String token) {
                authManager.clearAccessTokenBlocking(token);
            }
        };
        this.driveClient = new DriveSyncClient();
    }

    @VisibleForTesting
    public CloudDataRepository(
            @NonNull PreferencesManager prefs,
            @NonNull SyncEngine.TokenProvider tokenProvider,
            @NonNull DriveSyncClient driveClient
    ) {
        this.prefs = prefs;
        this.tokenProvider = tokenProvider;
        this.driveClient = driveClient;
    }

    /**
     * Downloads and summarizes the remote Google Drive sync file, or returns {@code null}
     * if no sync file exists in {@code appDataFolder}.
     */
    @Nullable
    public CloudPreviewResult fetchCloudPreviewSync() throws IOException, AuthRequiredException {
        DriveSyncClient.RemoteFileResult remote = executeWithTokenRefresh(this::downloadRemoteFileWithToken);
        if (remote == null) {
            return null;
        }

        int activeCount = 0;
        int deletedCount = 0;
        if (remote.payload() != null && remote.payload().tasks != null) {
            for (SyncTaskDto dto : remote.payload().tasks) {
                if (dto != null) {
                    if (dto.isDeleted) {
                        deletedCount++;
                    } else {
                        activeCount++;
                    }
                }
            }
        }

        String prettyJson = PRETTY_GSON.toJson(remote.payload());
        GoogleDriveApi.DriveFileMetadata metadata = remote.metadata();
        String fileId = metadata != null && metadata.id != null ? metadata.id : "-";
        String revId = metadata != null && metadata.headRevisionId != null ? metadata.headRevisionId : "-";
        String modifiedTime = metadata != null && metadata.modifiedTime != null ? metadata.modifiedTime : "-";

        return new CloudPreviewResult(
                DriveSyncClient.SYNC_FILE_NAME,
                fileId,
                revId,
                modifiedTime,
                activeCount,
                deletedCount,
                prettyJson
        );
    }

    /**
     * Deletes all remote sync files from Google Drive {@code appDataFolder} and resets
     * local sync metadata in {@link PreferencesManager}.
     */
    public void deleteAllCloudDataSync() throws IOException, AuthRequiredException {
        executeWithTokenRefresh(token -> {
            deleteAllRemoteSyncFilesWithToken(token);
            return null;
        });
        prefs.setDriveFileId(null);
        prefs.setLastSyncedHeadRevisionId(null);
        prefs.setLastSyncTime(0L);
        prefs.setLastSyncError(null);
    }

    private <T> T executeWithTokenRefresh(@NonNull TokenOperation<T> operation)
            throws IOException, AuthRequiredException {
        String token = tokenProvider.getAccessToken();
        try {
            return operation.run(token);
        } catch (AuthRequiredException e) {
            if (e.getHttpCode() == 401) {
                tokenProvider.clearAccessToken(token);
                String refreshedToken = tokenProvider.getAccessToken();
                return operation.run(refreshedToken);
            }
            throw e;
        }
    }

    @Nullable
    private DriveSyncClient.RemoteFileResult downloadRemoteFileWithToken(@NonNull String token)
            throws IOException, AuthRequiredException {
        String cachedFileId = prefs.getDriveFileId();
        if (cachedFileId != null && !cachedFileId.isEmpty()) {
            DriveSyncClient.RemoteFileResult result = driveClient.downloadSyncFile(token, cachedFileId);
            if (result != null) {
                return result;
            }
        }
        GoogleDriveApi.DriveFileMetadata found = driveClient.findSyncFile(token);
        if (found == null || found.id == null) {
            return null;
        }
        prefs.setDriveFileId(found.id);
        return driveClient.downloadSyncFile(token, found.id);
    }

    private void deleteAllRemoteSyncFilesWithToken(@NonNull String token)
            throws IOException, AuthRequiredException {
        List<GoogleDriveApi.DriveFileMetadata> files = driveClient.findAllSyncFiles(token);
        String cachedFileId = prefs.getDriveFileId();
        boolean deletedCached = false;
        if (files != null) {
            for (GoogleDriveApi.DriveFileMetadata file : files) {
                if (file != null && file.id != null && !file.id.isEmpty()) {
                    driveClient.deleteSyncFile(token, file.id);
                    if (file.id.equals(cachedFileId)) {
                        deletedCached = true;
                    }
                }
            }
        }
        if (cachedFileId != null && !cachedFileId.isEmpty() && !deletedCached) {
            driveClient.deleteSyncFile(token, cachedFileId);
        }
    }
}
