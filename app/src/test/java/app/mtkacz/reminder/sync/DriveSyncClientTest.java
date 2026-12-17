package app.mtkacz.reminder.sync;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.Timeout;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

class DriveSyncClientTest {

    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=UTF-8");

    @Nested
    class ConstructorAndClientSharingTests {

        @Test
        void defaultConstructor_reusesSingletonHttpClientApiAndGsonAcrossInstances() {
            DriveSyncClient first = new DriveSyncClient();
            DriveSyncClient second = new DriveSyncClient();

            assertAll(
                    () -> assertNotNull(DriveSyncClient.getSharedOkHttpClient()),
                    () -> assertSame(first.getApi(), second.getApi()),
                    () -> assertSame(first.getGson(), second.getGson())
            );
        }

        @Test
        void explicitConstructor_usesProvidedApiAndGsonWithoutOverwritingWithSingleton() {
            GoogleDriveApi fakeApi = new FakeGoogleDriveApi();
            Gson customGson = new Gson();

            DriveSyncClient client = new DriveSyncClient(fakeApi, customGson);

            assertAll(
                    () -> assertSame(fakeApi, client.getApi()),
                    () -> assertSame(customGson, client.getGson())
            );
        }

        @Test
        void explicitConstructor_withNullGsonFallsBackToSharedGson() {
            FakeGoogleDriveApi fakeApi = new FakeGoogleDriveApi();
            DriveSyncClient client = new DriveSyncClient(fakeApi, null);

            assertAll(
                    () -> assertSame(fakeApi, client.getApi()),
                    () -> assertNotNull(client.getGson())
            );
        }
    }

    @Nested
    class FileDiscoveryAndDeletionTests {

        private FakeGoogleDriveApi api;
        private DriveSyncClient client;

        @BeforeEach
        void setUp() {
            api = new FakeGoogleDriveApi();
            client = new DriveSyncClient(api, new Gson());
        }

        @Test
        void findAllSyncFiles_sendsExpectedQueryAndReturnsFilesInOrder() throws Exception {
            GoogleDriveApi.DriveFileListResponse listResponse = new GoogleDriveApi.DriveFileListResponse();
            listResponse.files = List.of(
                    metadata("file-newest", "rev-2"),
                    metadata("file-older", "rev-1")
            );
            api.listResponse = Response.success(listResponse);

            List<GoogleDriveApi.DriveFileMetadata> files = client.findAllSyncFiles("tok-123");
            GoogleDriveApi.DriveFileMetadata primary = client.findSyncFile("tok-123");

            assertAll(
                    () -> assertEquals("Bearer tok-123", api.lastAuthHeader),
                    () -> assertEquals(DriveSyncClient.APP_DATA_SPACE, api.lastSpaces),
                    () -> assertEquals("name='reminder_tasks_v1.json' and trashed=false", api.lastQuery),
                    () -> assertEquals("modifiedTime desc", api.lastOrderBy),
                    () -> assertEquals("files(" + GoogleDriveApi.FILE_FIELDS + ")", api.lastFields),
                    () -> assertEquals(2, files.size()),
                    () -> assertNotNull(primary),
                    () -> assertEquals("file-newest", primary.id)
            );
        }

        @Test
        void findSyncFile_returnsEmptyAndNullWhenResponseBodyOrFilesListIsMissing() {
            api.listResponse = Response.success(null);
            assertAll(
                    () -> assertTrue(client.findAllSyncFiles("tok").isEmpty()),
                    () -> assertNull(client.findSyncFile("tok"))
            );

            GoogleDriveApi.DriveFileListResponse emptyWrapper = new GoogleDriveApi.DriveFileListResponse();
            emptyWrapper.files = null;
            api.listResponse = Response.success(emptyWrapper);
            assertAll(
                    () -> assertTrue(client.findAllSyncFiles("tok").isEmpty()),
                    () -> assertNull(client.findSyncFile("tok"))
            );
        }

        @ParameterizedTest
        @NullAndEmptySource
        void deleteSyncFile_skipsNetworkCallWhenFileIdIsNullOrEmpty(String blankFileId) throws Exception {
            client.deleteSyncFile("tok", blankFileId);
            assertEquals(0, api.deleteCalls);
        }

        @Test
        void deleteSyncFile_treats404AsIdempotentSuccess() throws Exception {
            api.deleteResponse = errorResponse(404, "{\"error\":{\"message\":\"File not found\"}}");

            client.deleteSyncFile("tok-del", "missing-id");

            assertAll(
                    () -> assertEquals(1, api.deleteCalls),
                    () -> assertEquals("Bearer tok-del", api.lastAuthHeader),
                    () -> assertEquals("missing-id", api.lastFileId)
            );
        }
    }

    @Nested
    class DownloadCreateAndOptimisticUpdateTests {

        private FakeGoogleDriveApi api;
        private DriveSyncClient client;

        @BeforeEach
        void setUp() {
            api = new FakeGoogleDriveApi();
            client = new DriveSyncClient(api, new Gson());
        }

        @Test
        void downloadSyncFile_returnsNullWhenMetadataOrContentReturns404() throws Exception {
            api.metadataResponse = errorResponse(404, "");
            assertNull(client.downloadSyncFile("tok", "f-1"));

            api.metadataResponse = Response.success(metadata("f-1", "rev-1"));
            api.downloadResponse = errorResponse(404, "");
            assertNull(client.downloadSyncFile("tok", "f-1"));
        }

        @Test
        void downloadSyncFile_SubstitutesDefaultPayloadWhenContentBodyIsNull() throws Exception {
            api.metadataResponse = Response.success(metadata("f-1", "rev-7"));
            api.downloadResponse = Response.success(null);

            DriveSyncClient.RemoteFileResult result = client.downloadSyncFile("tok", "f-1");

            assertAll(
                    () -> assertNotNull(result),
                    () -> assertEquals("f-1", result.metadata().id),
                    () -> assertEquals("rev-7", result.metadata().headRevisionId),
                    () -> assertNotNull(result.payload()),
                    () -> assertNotNull(result.payload().tasks),
                    () -> assertTrue(result.payload().tasks.isEmpty())
            );
        }

        @Test
        void createSyncFile_buildsMultipartRelatedRequestWithAppDataMetadataAndJsonPayload() throws Exception {
            SyncTaskDto dto = new SyncTaskDto();
            dto.syncUuid = "uuid-1";
            dto.title = "Buy milk";
            DriveSyncPayload payload = new DriveSyncPayload(1_760_000_000_000L, List.of(dto));
            api.createResponse = Response.success(metadata("created-id", "rev-new"));

            GoogleDriveApi.DriveFileMetadata created = client.createSyncFile("tok-create", payload);

            assertNotNull(api.lastRequestBody);
            MultipartBody multipart = assertInstanceOf(MultipartBody.class, api.lastRequestBody);
            String metadataPartJson = readBodyUtf8(multipart.part(0).body());
            String mediaPartJson = readBodyUtf8(multipart.part(1).body());

            assertAll(
                    () -> assertEquals("created-id", created.id),
                    () -> assertEquals("multipart/related", multipart.type().toString()),
                    () -> assertEquals(2, multipart.size()),
                    () -> assertTrue(metadataPartJson.contains("\"name\":\"reminder_tasks_v1.json\"")),
                    () -> assertTrue(metadataPartJson.contains("\"appDataFolder\"")),
                    () -> assertTrue(mediaPartJson.contains("\"uuid-1\"")),
                    () -> assertTrue(mediaPartJson.contains("\"Buy milk\""))
            );
        }

        @Test
        void updateSyncFile_throwsRevisionConflictWhenServerHeadRevisionDiffers() {
            api.metadataResponse = Response.success(metadata("f-1", "rev-remote-2"));
            DriveSyncPayload payload = new DriveSyncPayload(100L, List.of());

            DriveSyncClient.RevisionConflictException ex = assertThrows(
                    DriveSyncClient.RevisionConflictException.class,
                    () -> client.updateSyncFile("tok", "f-1", payload, "rev-local-1")
            );

            String msg = Objects.requireNonNull(ex.getMessage());
            assertAll(
                    () -> assertTrue(msg.contains("rev-local-1")),
                    () -> assertTrue(msg.contains("rev-remote-2")),
                    () -> assertEquals(0, api.updateCalls)
            );
        }

        @Test
        void updateSyncFile_fallsBackToCreateWhenMetadataCheckReturns404() throws Exception {
            api.metadataResponse = errorResponse(404, "");
            api.createResponse = Response.success(metadata("recreated-1", "rev-fresh"));

            GoogleDriveApi.DriveFileMetadata meta = client.updateSyncFile(
                    "tok", "deleted-file", new DriveSyncPayload(200L, List.of()), "rev-old"
            );

            assertAll(
                    () -> assertEquals("recreated-1", meta.id),
                    () -> assertEquals(1, api.createCalls),
                    () -> assertEquals(0, api.updateCalls)
            );
        }

        @Test
        void updateSyncFile_fallsBackToCreateWhenPatchReturns404() throws Exception {
            api.metadataResponse = Response.success(metadata("f-1", "rev-1"));
            api.updateResponse = errorResponse(404, "");
            api.createResponse = Response.success(metadata("recreated-2", "rev-10"));

            GoogleDriveApi.DriveFileMetadata meta = client.updateSyncFile(
                    "tok", "f-1", new DriveSyncPayload(300L, List.of()), "rev-1"
            );

            assertAll(
                    () -> assertEquals("recreated-2", meta.id),
                    () -> assertEquals(1, api.updateCalls),
                    () -> assertEquals(1, api.createCalls)
            );
        }

        @ParameterizedTest
        @NullAndEmptySource
        void updateSyncFile_skipsMetadataPreflightWhenExpectedRevisionIsNullOrEmpty(String revision) throws Exception {
            api.updateResponse = Response.success(metadata("f-1", "rev-updated"));

            GoogleDriveApi.DriveFileMetadata meta = client.updateSyncFile(
                    "tok", "f-1", new DriveSyncPayload(400L, List.of()), revision
            );

            assertAll(
                    () -> assertEquals("rev-updated", meta.headRevisionId),
                    () -> assertEquals(0, api.metadataCalls),
                    () -> assertEquals(1, api.updateCalls)
            );
        }
    }

    @Nested
    class HttpErrorMappingAndDetailExtractionTests {

        private FakeGoogleDriveApi api;
        private DriveSyncClient client;

        @BeforeEach
        void setUp() {
            api = new FakeGoogleDriveApi();
            client = new DriveSyncClient(api, new Gson());
        }

        @ParameterizedTest
        @ValueSource(ints = {401, 403})
        void authErrors_throwAuthRequiredExceptionWithHttpCodeAndParsedDetail(int httpCode) {
            String errorJson = """
                    {
                      "error": {
                        "code": %d,
                        "message": "Invalid Credentials",
                        "errors": [{"reason": "authError"}]
                      }
                    }
                    """.formatted(httpCode);
            api.listResponse = errorResponse(httpCode, errorJson);

            AuthRequiredException ex = assertThrows(
                    AuthRequiredException.class,
                    () -> client.findAllSyncFiles("expired-token")
            );

            String msg = Objects.requireNonNull(ex.getMessage());
            assertAll(
                    () -> assertEquals(httpCode, ex.getHttpCode()),
                    () -> assertTrue(msg.contains("[authError] Invalid Credentials"))
            );
        }

        @ParameterizedTest
        @ValueSource(ints = {429, 500, 502, 503})
        void rateLimitAndServerErrors_throwTransientDriveExceptionWithHttpCode(int httpCode) {
            String errorJson = """
                    {
                      "error": {
                        "message": "Backend unavailable",
                        "errors": [{"reason": "backendError"}]
                      }
                    }
                    """;
            api.listResponse = errorResponse(httpCode, errorJson);

            DriveSyncClient.TransientDriveException ex = assertThrows(
                    DriveSyncClient.TransientDriveException.class,
                    () -> client.findAllSyncFiles("tok")
            );

            String msg = Objects.requireNonNull(ex.getMessage());
            assertAll(
                    () -> assertEquals(httpCode, ex.httpCode),
                    () -> assertTrue(msg.contains("[backendError] Backend unavailable"))
            );
        }

        @ParameterizedTest
        @CsvSource({
                "400, Bad Request",
                "409, Conflict",
                "422, Unprocessable"
        })
        void otherClientErrors_throwPlainIoException(int httpCode, String message) {
            String errorJson = "{\"error\":{\"message\":\"" + message + "\"}}";
            api.listResponse = errorResponse(httpCode, errorJson);

            IOException ex = assertThrows(
                    IOException.class,
                    () -> client.findAllSyncFiles("tok")
            );

            String msg = Objects.requireNonNull(ex.getMessage());
            assertAll(
                    () -> assertFalse(ex instanceof DriveSyncClient.TransientDriveException),
                    () -> assertTrue(msg.contains(String.valueOf(httpCode))),
                    () -> assertTrue(msg.contains(message))
            );
        }

        static final List<Arguments> errorPayloadDetailCases = List.of(
                Arguments.of("{\"error\":{\"errors\":[{\"reason\":\"rateLimitExceeded\"}]}}", " - rateLimitExceeded"),
                Arguments.of("{\"error\":{\"message\":\"Quota exceeded\"}}", " - Quota exceeded"),
                Arguments.of("not-a-json-body", ""),
                Arguments.of("[\"json-array\"]", ""),
                Arguments.of("{\"unexpected\":123}", ""),
                Arguments.of("   ", "")
        );

        @ParameterizedTest
        @FieldSource("errorPayloadDetailCases")
        void errorDetailExtraction_handlesPartialAndMalformedPayloadsGracefully(
                String rawErrorBody,
                String expectedSuffix
        ) {
            api.listResponse = errorResponse(400, rawErrorBody);

            IOException ex = assertThrows(IOException.class, () -> client.findAllSyncFiles("tok"));

            assertEquals(
                    "Google Drive API error (400) during listAppDataFiles" + expectedSuffix,
                    ex.getMessage()
            );
        }
    }

    private static GoogleDriveApi.DriveFileMetadata metadata(String id, String headRevisionId) {
        GoogleDriveApi.DriveFileMetadata meta = new GoogleDriveApi.DriveFileMetadata();
        meta.id = id;
        meta.headRevisionId = headRevisionId;
        meta.modifiedTime = "2026-12-15T20:00:00.000Z";
        return meta;
    }

    private static <T> Response<T> errorResponse(int code, String rawJson) {
        return Response.error(code, ResponseBody.create(rawJson, JSON_MEDIA_TYPE));
    }

    private static String readBodyUtf8(RequestBody body) throws IOException {
        Buffer buffer = new Buffer();
        body.writeTo(buffer);
        return buffer.readUtf8();
    }

    private static final class FakeGoogleDriveApi implements GoogleDriveApi {
        Response<DriveFileListResponse> listResponse = Response.success(new DriveFileListResponse());
        Response<DriveFileMetadata> metadataResponse = Response.success(metadata("default", "rev-1"));
        Response<DriveSyncPayload> downloadResponse = Response.success(new DriveSyncPayload());
        Response<DriveFileMetadata> createResponse = Response.success(metadata("created", "rev-1"));
        Response<DriveFileMetadata> updateResponse = Response.success(metadata("updated", "rev-2"));
        Response<Void> deleteResponse = Response.success(null);

        String lastAuthHeader;
        String lastSpaces;
        String lastQuery;
        String lastOrderBy;
        String lastFields;
        String lastFileId;
        RequestBody lastRequestBody;

        int metadataCalls;
        int createCalls;
        int updateCalls;
        int deleteCalls;

        @Override
        public Call<DriveFileListResponse> listAppDataFiles(
                String authHeader, String spaces, String query, String orderBy, String fields) {
            this.lastAuthHeader = authHeader;
            this.lastSpaces = spaces;
            this.lastQuery = query;
            this.lastOrderBy = orderBy;
            this.lastFields = fields;
            return new ImmediateCall<>(listResponse);
        }

        @Override
        public Call<DriveFileMetadata> getFileMetadata(String authHeader, String fileId, String fields) {
            this.metadataCalls++;
            this.lastAuthHeader = authHeader;
            this.lastFileId = fileId;
            this.lastFields = fields;
            return new ImmediateCall<>(metadataResponse);
        }

        @Override
        public Call<DriveSyncPayload> downloadFileContent(String authHeader, String fileId) {
            this.lastAuthHeader = authHeader;
            this.lastFileId = fileId;
            return new ImmediateCall<>(downloadResponse);
        }

        @Override
        public Call<DriveFileMetadata> createAppDataFile(
                String authHeader, String fields, RequestBody multipartRelatedBody) {
            this.createCalls++;
            this.lastAuthHeader = authHeader;
            this.lastFields = fields;
            this.lastRequestBody = multipartRelatedBody;
            return new ImmediateCall<>(createResponse);
        }

        @Override
        public Call<DriveFileMetadata> updateAppDataFileContent(
                String authHeader, String fileId, String fields, RequestBody mediaBody) {
            this.updateCalls++;
            this.lastAuthHeader = authHeader;
            this.lastFileId = fileId;
            this.lastFields = fields;
            this.lastRequestBody = mediaBody;
            return new ImmediateCall<>(updateResponse);
        }

        @Override
        public Call<Void> deleteFile(String authHeader, String fileId) {
            this.deleteCalls++;
            this.lastAuthHeader = authHeader;
            this.lastFileId = fileId;
            return new ImmediateCall<>(deleteResponse);
        }
    }

    private static final class ImmediateCall<T> implements Call<T> {
        private final Response<T> response;
        private boolean executed;
        private boolean canceled;

        ImmediateCall(Response<T> response) {
            this.response = response;
        }

        @NonNull
        @Override
        public Response<T> execute() {
            executed = true;
            return response;
        }

        @Override
        public void enqueue(@NonNull Callback<T> callback) {
            executed = true;
            callback.onResponse(this, response);
        }

        @Override
        public boolean isExecuted() {
            return executed;
        }

        @Override
        public void cancel() {
            canceled = true;
        }

        @Override
        public boolean isCanceled() {
            return canceled;
        }

        @NonNull
        @Override
        @SuppressWarnings("MethodDoesntCallSuperMethod")
        public Call<T> clone() {
            return new ImmediateCall<>(response);
        }

        @NonNull
        @Override
        public Request request() {
            return new Request.Builder().url(GoogleDriveApi.BASE_URL).build();
        }

        @NonNull
        @Override
        public Timeout timeout() {
            return Timeout.NONE;
        }
    }
}
