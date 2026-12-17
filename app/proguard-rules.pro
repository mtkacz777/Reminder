# Add project specific ProGuard / R8 rules here.
# Default rules in proguard-android-optimize.txt and library consumer rules
# (Room 2.8.5, WorkManager 2.12.0, Retrofit 3.0.0, Gson 2.15.0, Material, AAPT2
# for manifest components and custom Views referenced in XML) handle standard library
# and component preservation automatically without broad package-wide keep rules.

# Preserve source file & line numbers for crash stack trace deobfuscation via mapping.txt
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------
# Google Drive Sync (Gson DTOs + Retrofit GoogleDriveApi)
# ---------------------------------------------------------------------------
# Preserve generic signatures (e.g. List<SyncTaskDto>, Call<DriveSyncPayload>)
# and runtime annotations (@SerializedName, Retrofit HTTP annotations) in R8 full mode.
-keepattributes Signature,RuntimeVisibleAnnotations,AnnotationDefault

# Keep Gson DTO classes, constructors, and fields used in Drive JSON sync
-keep class app.mtkacz.reminder.sync.DriveSyncPayload {
    <init>(...);
    <fields>;
}
-keep class app.mtkacz.reminder.sync.SyncTaskDto {
    <init>(...);
    <fields>;
}
-keep class app.mtkacz.reminder.sync.GoogleDriveApi$DriveFileListResponse {
    <init>(...);
    <fields>;
}
-keep class app.mtkacz.reminder.sync.GoogleDriveApi$DriveFileMetadata {
    <init>(...);
    <fields>;
}

# Keep Retrofit service interface and its annotated methods for dynamic proxy
-keep interface app.mtkacz.reminder.sync.GoogleDriveApi {
    <methods>;
}
