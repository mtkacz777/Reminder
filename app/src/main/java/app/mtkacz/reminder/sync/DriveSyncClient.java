package app.mtkacz.reminder.sync;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Synchronous HTTP client wrapping {@link GoogleDriveApi} for reading, creating, updating, and
 * deleting {@link #SYNC_FILE_NAME} inside the hidden Google Drive {@code appDataFolder} space.
 *
 * <p>Translates HTTP 401/403 responses into {@link AuthRequiredException}, HTTP 429/5xx responses
 * into {@link TransientDriveException}, and detects concurrent remote edits via
 * {@code headRevisionId} checks ({@link RevisionConflictException}).
 */
public class DriveSyncClient {

    private static final String TAG = "DriveSyncClient";
    public static final String SYNC_FILE_NAME = "reminder_tasks_v1.json";
    public static final String APP_DATA_SPACE = "appDataFolder";

    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=UTF-8");
    private static final MediaType MULTIPART_RELATED = MediaType.get("multipart/related");

    /**
     * Bundles remote Drive file metadata ({@code id}, {@code modifiedTime}, {@code headRevisionId})
     * together with its deserialized {@link DriveSyncPayload}.
     */
    public record RemoteFileResult(
            GoogleDriveApi.DriveFileMetadata metadata,
            DriveSyncPayload payload
    ) {
    }

    /**
     * Thrown when the remote file's {@code headRevisionId} changed between download and upload,
     * signaling {@link SyncEngine} to re-download and re-merge before writing.
     */
    public static class RevisionConflictException extends IOException {
        public RevisionConflictException(String message) {
            super(message);
        }
    }

    /**
     * Thrown on rate-limit (HTTP 429) or server-side (HTTP 5xx) Google Drive errors eligible for retry.
     */
    public static class TransientDriveException extends IOException {
        public final int httpCode;

        public TransientDriveException(int httpCode, String message) {
            super(message);
            this.httpCode = httpCode;
        }
    }

    private static final class SharedClientHolder {
        private static final Gson GSON = new GsonBuilder().create();
        private static final OkHttpClient OK_HTTP_CLIENT = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        private static final Retrofit RETROFIT = new Retrofit.Builder()
                .baseUrl(GoogleDriveApi.BASE_URL)
                .client(OK_HTTP_CLIENT)
                .addConverterFactory(GsonConverterFactory.create(GSON))
                .build();
        private static final GoogleDriveApi API = RETROFIT.create(GoogleDriveApi.class);
    }

    private final GoogleDriveApi api;
    private final Gson gson;

    public DriveSyncClient() {
        this.api = SharedClientHolder.API;
        this.gson = SharedClientHolder.GSON;
    }

    public DriveSyncClient(GoogleDriveApi api, Gson gson) {
        this.api = api;
        this.gson = gson != null ? gson : SharedClientHolder.GSON;
    }

    @VisibleForTesting
    @NonNull
    static OkHttpClient getSharedOkHttpClient() {
        return SharedClientHolder.OK_HTTP_CLIENT;
    }

    @VisibleForTesting
    GoogleDriveApi getApi() {
        return api;
    }

    @VisibleForTesting
    @NonNull
    Gson getGson() {
        return gson;
    }

    /**
     * Lists all non-trashed instances of {@link #SYNC_FILE_NAME} in {@code appDataFolder},
     * ordered by {@code modifiedTime} descending.
     */
    public java.util.List<GoogleDriveApi.DriveFileMetadata> findAllSyncFiles(String accessToken)
            throws IOException, AuthRequiredException {
        String authHeader = bearerHeader(accessToken);
        String query = "name='" + SYNC_FILE_NAME + "' and trashed=false";
        Response<GoogleDriveApi.DriveFileListResponse> response = api.listAppDataFiles(
                authHeader,
                APP_DATA_SPACE,
                query,
                "modifiedTime desc",
                "files(" + GoogleDriveApi.FILE_FIELDS + ")"
        ).execute();

        validateResponse(response, "listAppDataFiles");
        GoogleDriveApi.DriveFileListResponse body = response.body();
        if (body == null || body.files == null) {
            return java.util.Collections.emptyList();
        }
        return body.files;
    }

    public GoogleDriveApi.DriveFileMetadata findSyncFile(String accessToken)
            throws IOException, AuthRequiredException {
        java.util.List<GoogleDriveApi.DriveFileMetadata> files = findAllSyncFiles(accessToken);
        if (files == null || files.isEmpty()) {
            return null;
        }
        return files.get(0);
    }

    public void deleteSyncFile(String accessToken, String fileId)
            throws IOException, AuthRequiredException {
        if (fileId == null || fileId.isEmpty()) {
            return;
        }
        String authHeader = bearerHeader(accessToken);
        Response<Void> response = api.deleteFile(authHeader, fileId).execute();
        if (response.code() == 404) {
            return;
        }
        validateResponse(response, "deleteFile");
    }

    public GoogleDriveApi.DriveFileMetadata getFileMetadata(String accessToken, String fileId)
            throws IOException, AuthRequiredException {
        String authHeader = bearerHeader(accessToken);
        Response<GoogleDriveApi.DriveFileMetadata> response = api.getFileMetadata(
                authHeader,
                fileId,
                GoogleDriveApi.FILE_FIELDS
        ).execute();

        if (response.code() == 404) {
            return null;
        }
        validateResponse(response, "getFileMetadata");
        return response.body();
    }

    /**
     * Downloads both file metadata and JSON payload for {@code fileId}, returning {@code null}
     * if the remote file no longer exists (HTTP 404).
     */
    public RemoteFileResult downloadSyncFile(String accessToken, String fileId)
            throws IOException, AuthRequiredException {
        GoogleDriveApi.DriveFileMetadata metadata = getFileMetadata(accessToken, fileId);
        if (metadata == null) {
            return null;
        }

        String authHeader = bearerHeader(accessToken);
        Response<DriveSyncPayload> response = api.downloadFileContent(authHeader, fileId).execute();
        if (response.code() == 404) {
            return null;
        }
        validateResponse(response, "downloadFileContent");
        DriveSyncPayload payload = response.body();
        if (payload == null) {
            payload = new DriveSyncPayload();
        }
        return new RemoteFileResult(metadata, payload);
    }

    /**
     * Creates a new {@link #SYNC_FILE_NAME} file inside {@code appDataFolder} using a
     * {@code multipart/related} upload combining Drive metadata and JSON content.
     */
    public GoogleDriveApi.DriveFileMetadata createSyncFile(String accessToken, DriveSyncPayload payload)
            throws IOException, AuthRequiredException {
        String authHeader = bearerHeader(accessToken);

        JsonObject metadataJson = new JsonObject();
        metadataJson.addProperty("name", SYNC_FILE_NAME);
        metadataJson.addProperty("mimeType", "application/json");
        JsonArray parents = new JsonArray();
        parents.add(APP_DATA_SPACE);
        metadataJson.add("parents", parents);

        RequestBody metadataPart = RequestBody.create(gson.toJson(metadataJson), JSON_MEDIA_TYPE);
        RequestBody mediaPart = RequestBody.create(gson.toJson(payload), JSON_MEDIA_TYPE);

        MultipartBody multipartRelated = new MultipartBody.Builder()
                .setType(MULTIPART_RELATED)
                .addPart(metadataPart)
                .addPart(mediaPart)
                .build();

        Response<GoogleDriveApi.DriveFileMetadata> response = api.createAppDataFile(
                authHeader,
                GoogleDriveApi.FILE_FIELDS,
                multipartRelated
        ).execute();

        validateResponse(response, "createAppDataFile");
        return response.body();
    }

    /**
     * Updates the remote sync file after checking that {@code expectedHeadRevisionId} matches the current
     * server revision to avoid silently overwriting concurrent updates from another device.
     */
    public GoogleDriveApi.DriveFileMetadata updateSyncFile(
            String accessToken,
            String fileId,
            DriveSyncPayload payload,
            String expectedHeadRevisionId) throws IOException, AuthRequiredException {
        if (expectedHeadRevisionId != null && !expectedHeadRevisionId.isEmpty()) {
            GoogleDriveApi.DriveFileMetadata currentMeta = getFileMetadata(accessToken, fileId);
            if (currentMeta == null) {
                return createSyncFile(accessToken, payload);
            }
            if (currentMeta.headRevisionId != null
                    && !currentMeta.headRevisionId.isEmpty()
                    && !expectedHeadRevisionId.equals(currentMeta.headRevisionId)) {
                throw new RevisionConflictException(
                        "Remote headRevisionId changed from " + expectedHeadRevisionId
                                + " to " + currentMeta.headRevisionId);
            }
        }

        String authHeader = bearerHeader(accessToken);
        RequestBody mediaBody = RequestBody.create(gson.toJson(payload), JSON_MEDIA_TYPE);
        Response<GoogleDriveApi.DriveFileMetadata> response = api.updateAppDataFileContent(
                authHeader,
                fileId,
                GoogleDriveApi.FILE_FIELDS,
                mediaBody
        ).execute();

        if (response.code() == 404) {
            return createSyncFile(accessToken, payload);
        }
        validateResponse(response, "updateAppDataFileContent");
        return response.body();
    }

    private static String bearerHeader(String accessToken) {
        return "Bearer " + accessToken;
    }

    private static void validateResponse(Response<?> response, String operation)
            throws IOException, AuthRequiredException {
        if (response.isSuccessful()) {
            return;
        }
        int code = response.code();
        String rawError = readErrorBody(response);
        String detail = extractGoogleErrorDetail(rawError);
        Log.e(TAG, "Google Drive API " + operation + " failed with HTTP " + code
                + (rawError != null ? ": " + rawError : ""));

        String suffix = (detail != null && !detail.isEmpty()) ? " - " + detail : "";
        if (code == 401 || code == 403) {
            throw new AuthRequiredException(
                    code,
                    "Google Drive authorization failed (" + code + ") during " + operation + suffix);
        }
        if (code == 429 || code >= 500) {
            throw new TransientDriveException(
                    code,
                    "Transient Google Drive error (" + code + ") during " + operation + suffix);
        }
        throw new IOException("Google Drive API error (" + code + ") during " + operation + suffix);
    }

    private static String readErrorBody(Response<?> response) {
        try (ResponseBody errorBody = response.errorBody()) {
            return errorBody != null ? errorBody.string() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractGoogleErrorDetail(String rawError) {
        if (rawError == null || rawError.trim().isEmpty()) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(rawError);
            if (!parsed.isJsonObject()) {
                return null;
            }
            JsonObject root = parsed.getAsJsonObject();
            if (!root.has("error") || !root.get("error").isJsonObject()) {
                return null;
            }
            JsonObject err = root.getAsJsonObject("error");
            String message = err.has("message") ? err.get("message").getAsString() : null;
            String reason = null;
            if (err.has("errors") && err.get("errors").isJsonArray()) {
                JsonArray errors = err.getAsJsonArray("errors");
                if (!errors.isEmpty() && errors.get(0).isJsonObject()) {
                    JsonObject first = errors.get(0).getAsJsonObject();
                    if (first.has("reason")) {
                        reason = first.get("reason").getAsString();
                    }
                }
            }
            if (reason != null && message != null) {
                return "[" + reason + "] " + message;
            }
            return message != null ? message : reason;
        } catch (Exception e) {
            return null;
        }
    }
}
