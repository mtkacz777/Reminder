package app.mtkacz.reminder.sync;

import com.google.gson.annotations.SerializedName;

import java.util.List;

import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;

/**
 * Retrofit REST interface for Google Drive API v3 endpoints scoped to {@code appDataFolder}
 * synchronization files.
 */
public interface GoogleDriveApi {

    String BASE_URL = "https://www.googleapis.com/";
    String FILE_FIELDS = "id,modifiedTime,headRevisionId";

    class DriveFileListResponse {
        @SerializedName("files")
        public List<DriveFileMetadata> files;
    }

    class DriveFileMetadata {
        @SerializedName("id")
        public String id;

        @SerializedName("modifiedTime")
        public String modifiedTime;

        @SerializedName("headRevisionId")
        public String headRevisionId;
    }

    @GET("drive/v3/files")
    Call<DriveFileListResponse> listAppDataFiles(
            @Header("Authorization") String authHeader,
            @Query("spaces") String spaces,
            @Query("q") String query,
            @Query("orderBy") String orderBy,
            @Query("fields") String fields
    );

    @GET("drive/v3/files/{fileId}")
    Call<DriveFileMetadata> getFileMetadata(
            @Header("Authorization") String authHeader,
            @Path("fileId") String fileId,
            @Query("fields") String fields
    );

    @GET("drive/v3/files/{fileId}?alt=media")
    Call<DriveSyncPayload> downloadFileContent(
            @Header("Authorization") String authHeader,
            @Path("fileId") String fileId
    );

    @POST("upload/drive/v3/files?uploadType=multipart")
    Call<DriveFileMetadata> createAppDataFile(
            @Header("Authorization") String authHeader,
            @Query("fields") String fields,
            @Body RequestBody multipartRelatedBody
    );

    @PATCH("upload/drive/v3/files/{fileId}?uploadType=media")
    Call<DriveFileMetadata> updateAppDataFileContent(
            @Header("Authorization") String authHeader,
            @Path("fileId") String fileId,
            @Query("fields") String fields,
            @Body RequestBody mediaBody
    );

    @DELETE("drive/v3/files/{fileId}")
    Call<Void> deleteFile(
            @Header("Authorization") String authHeader,
            @Path("fileId") String fileId
    );
}
