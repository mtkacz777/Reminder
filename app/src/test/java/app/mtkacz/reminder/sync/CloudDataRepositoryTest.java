package app.mtkacz.reminder.sync;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.mtkacz.reminder.sync.CloudDataRepository.CloudPreviewResult;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.util.PreferencesManager;

class CloudDataRepositoryTest {

    private PreferencesManager prefs;
    private StubTokenProvider tokenProvider;
    private StubDriveSyncClient driveClient;
    private CloudDataRepository repository;

    @BeforeEach
    void setUp() {
        prefs = new PreferencesManager(new InMemorySharedPreferences());
        tokenProvider = new StubTokenProvider();
        driveClient = new StubDriveSyncClient();
        repository = new CloudDataRepository(prefs, tokenProvider, driveClient);
    }

    @Nested
    class FetchCloudPreviewTests {

        @Test
        void returnsNullWhenNoRemoteFileExists() throws Exception {
            assertNull(repository.fetchCloudPreviewSync());
            assertEquals(1, driveClient.findSyncFileCalls);
        }

        @Test
        void usesCachedFileIdDirectlyWhenAvailable() throws Exception {
            prefs.setDriveFileId("cached-id");
            DriveSyncPayload payload = new DriveSyncPayload(1700000000000L, List.of(
                    taskDto("a", false),
                    taskDto("b", true),
                    taskDto("c", false)
            ));
            driveClient.addRemoteFile("cached-id", "rev-9", "2026-01-01T10:00:00Z", payload);

            CloudPreviewResult result = repository.fetchCloudPreviewSync();

            assertNotNull(result);
            assertAll(
                    () -> assertEquals(0, driveClient.findSyncFileCalls),
                    () -> assertEquals(DriveSyncClient.SYNC_FILE_NAME, result.fileName()),
                    () -> assertEquals("cached-id", result.fileId()),
                    () -> assertEquals("rev-9", result.headRevisionId()),
                    () -> assertEquals("2026-01-01T10:00:00Z", result.modifiedTime()),
                    () -> assertEquals(2, result.activeCount()),
                    () -> assertEquals(1, result.deletedCount()),
                    () -> assertTrue(result.prettyJson().contains("\"syncUuid\": \"a\""))
            );
        }

        @Test
        void fallsBackToFindSyncFileAndUpdatesCachedIdWhenCacheMisses() throws Exception {
            prefs.setDriveFileId("stale-id");
            DriveSyncPayload payload = new DriveSyncPayload(1700000000000L, List.of(taskDto("u1", false)));
            driveClient.addRemoteFile("fresh-id", null, null, payload);

            CloudPreviewResult result = repository.fetchCloudPreviewSync();

            assertNotNull(result);
            assertAll(
                    () -> assertEquals(1, driveClient.findSyncFileCalls),
                    () -> assertEquals("fresh-id", prefs.getDriveFileId()),
                    () -> assertEquals("fresh-id", result.fileId()),
                    () -> assertEquals("-", result.headRevisionId()),
                    () -> assertEquals("-", result.modifiedTime()),
                    () -> assertEquals(1, result.activeCount()),
                    () -> assertEquals(0, result.deletedCount())
            );
        }

        @Test
        void refreshesTokenOnceOnHttp401AuthRequired() throws Exception {
            tokenProvider.tokensToReturn.add("expired-token");
            tokenProvider.tokensToReturn.add("fresh-token");
            driveClient.rejectTokens.add("expired-token");
            driveClient.rejectHttpCode = 401;
            driveClient.addRemoteFile("file-1", "rev-1", "2026-01-02T00:00:00Z", new DriveSyncPayload());

            CloudPreviewResult result = repository.fetchCloudPreviewSync();

            assertNotNull(result);
            assertAll(
                    () -> assertEquals(List.of("expired-token"), tokenProvider.clearedTokens),
                    () -> assertEquals(2, tokenProvider.getCalls),
                    () -> assertEquals("file-1", result.fileId())
            );
        }

        @ParameterizedTest
        @CsvSource({"403", "400"})
        void rethrowsNon401AuthRequiredWithoutClearingToken(int httpCode) {
            tokenProvider.tokensToReturn.add("bad-token");
            driveClient.rejectTokens.add("bad-token");
            driveClient.rejectHttpCode = httpCode;

            AuthRequiredException ex = assertThrows(
                    AuthRequiredException.class,
                    () -> repository.fetchCloudPreviewSync()
            );

            assertAll(
                    () -> assertEquals(httpCode, ex.getHttpCode()),
                    () -> assertTrue(tokenProvider.clearedTokens.isEmpty()),
                    () -> assertEquals(1, tokenProvider.getCalls)
            );
        }
    }

    @Nested
    class DeleteAllCloudDataTests {

        @Test
        void deletesRemoteAndCachedFilesAndResetsLocalSyncMetadata() throws Exception {
            prefs.setDriveFileId("cached-extra");
            prefs.setLastSyncedHeadRevisionId("rev-5");
            prefs.setLastSyncTime(123456L);
            prefs.setLastSyncError("Old error");
            driveClient.addRemoteFile("remote-1", "r1", "t1", new DriveSyncPayload());
            driveClient.addRemoteFile("remote-2", "r2", "t2", new DriveSyncPayload());

            repository.deleteAllCloudDataSync();

            assertAll(
                    () -> assertEquals(List.of("remote-1", "remote-2", "cached-extra"), driveClient.deletedFileIds),
                    () -> assertNull(prefs.getDriveFileId()),
                    () -> assertNull(prefs.getLastSyncedHeadRevisionId()),
                    () -> assertEquals(0L, prefs.getLastSyncTime()),
                    () -> assertNull(prefs.getLastSyncError())
            );
        }

        @Test
        void doesNotDeleteCachedIdTwiceWhenAlreadyReturnedInRemoteList() throws Exception {
            prefs.setDriveFileId("remote-1");
            driveClient.addRemoteFile("remote-1", "r1", "t1", new DriveSyncPayload());

            repository.deleteAllCloudDataSync();

            assertEquals(List.of("remote-1"), driveClient.deletedFileIds);
        }

        @Test
        void refreshesTokenOnceOnHttp401DuringDelete() throws Exception {
            tokenProvider.tokensToReturn.add("expired-token");
            tokenProvider.tokensToReturn.add("fresh-token");
            driveClient.rejectTokens.add("expired-token");
            driveClient.rejectHttpCode = 401;
            driveClient.addRemoteFile("remote-1", "r1", "t1", new DriveSyncPayload());

            repository.deleteAllCloudDataSync();

            assertAll(
                    () -> assertEquals(List.of("expired-token"), tokenProvider.clearedTokens),
                    () -> assertEquals(List.of("remote-1"), driveClient.deletedFileIds)
            );
        }

        @Test
        void preservesMetadataWhenDeleteFails() {
            prefs.setDriveFileId("file-1");
            prefs.setLastSyncedHeadRevisionId("rev-1");
            prefs.setLastSyncTime(999L);
            prefs.setLastSyncError("Prev");
            driveClient.ioFailureOnDelete = true;
            driveClient.addRemoteFile("file-1", "rev-1", "t1", new DriveSyncPayload());

            assertThrows(IOException.class, () -> repository.deleteAllCloudDataSync());

            assertAll(
                    () -> assertEquals("file-1", prefs.getDriveFileId()),
                    () -> assertEquals("rev-1", prefs.getLastSyncedHeadRevisionId()),
                    () -> assertEquals(999L, prefs.getLastSyncTime()),
                    () -> assertEquals("Prev", prefs.getLastSyncError())
            );
        }
    }

    private static SyncTaskDto taskDto(String uuid, boolean deleted) {
        SyncTaskDto dto = new SyncTaskDto();
        dto.syncUuid = uuid;
        dto.isDeleted = deleted;
        return dto;
    }

    private static final class StubTokenProvider implements SyncEngine.TokenProvider {
        final List<String> tokensToReturn = new ArrayList<>();
        final List<String> clearedTokens = new ArrayList<>();
        int getCalls = 0;

        @Override
        public String getAccessToken() {
            getCalls++;
            if (!tokensToReturn.isEmpty()) {
                return tokensToReturn.remove(0);
            }
            return "default-token";
        }

        @Override
        public void clearAccessToken(String token) {
            clearedTokens.add(token);
        }
    }

    private static final class StubDriveSyncClient extends DriveSyncClient {
        final List<GoogleDriveApi.DriveFileMetadata> orderedFiles = new ArrayList<>();
        final Map<String, DriveSyncPayload> payloadsById = new HashMap<>();
        final List<String> deletedFileIds = new ArrayList<>();
        final List<String> rejectTokens = new ArrayList<>();
        int rejectHttpCode = 401;
        int findSyncFileCalls = 0;
        boolean ioFailureOnDelete = false;

        StubDriveSyncClient() {
            super(null, new Gson());
        }

        void addRemoteFile(String id, String revId, String modifiedTime, DriveSyncPayload payload) {
            GoogleDriveApi.DriveFileMetadata meta = new GoogleDriveApi.DriveFileMetadata();
            meta.id = id;
            meta.headRevisionId = revId;
            meta.modifiedTime = modifiedTime;
            orderedFiles.add(meta);
            payloadsById.put(id, payload);
        }

        private void verifyToken(String token) throws AuthRequiredException {
            if (rejectTokens.contains(token)) {
                throw new AuthRequiredException(rejectHttpCode, "Rejected token");
            }
        }

        @Override
        public List<GoogleDriveApi.DriveFileMetadata> findAllSyncFiles(String accessToken)
                throws AuthRequiredException {
            verifyToken(accessToken);
            return new ArrayList<>(orderedFiles);
        }

        @Override
        public GoogleDriveApi.DriveFileMetadata findSyncFile(String accessToken)
                throws AuthRequiredException {
            findSyncFileCalls++;
            verifyToken(accessToken);
            return orderedFiles.isEmpty() ? null : orderedFiles.get(0);
        }

        @Override
        public RemoteFileResult downloadSyncFile(String accessToken, String fileId)
                throws AuthRequiredException {
            verifyToken(accessToken);
            for (GoogleDriveApi.DriveFileMetadata meta : orderedFiles) {
                if (meta.id.equals(fileId)) {
                    return new RemoteFileResult(meta, payloadsById.get(fileId));
                }
            }
            return null;
        }

        @Override
        public void deleteSyncFile(String accessToken, String fileId)
                throws IOException, AuthRequiredException {
            verifyToken(accessToken);
            if (ioFailureOnDelete) {
                throw new IOException("Delete failed");
            }
            deletedFileIds.add(fileId);
        }
    }
}
