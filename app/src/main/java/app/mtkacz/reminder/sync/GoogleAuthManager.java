package app.mtkacz.reminder.sync;

import android.accounts.Account;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.CancellationSignal;
import android.util.Log;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;

import com.google.android.gms.auth.api.identity.AuthorizationClient;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.ClearTokenRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import app.mtkacz.reminder.R;
import app.mtkacz.reminder.util.PreferencesManager;

/**
 * Manages Google account authentication and OAuth2 authorization for the Google Drive
 * {@code appDataFolder} scope ({@link #DRIVE_APPDATA_SCOPE}).
 *
 * <p>Combines AndroidX {@link CredentialManager} for modern account selection with Google Play
 * Services {@link AuthorizationClient} for interactive scope consent, silent background token
 * retrieval ({@link #getAccessTokenBlocking()}), cached token invalidation, and sign-out cleanup.
 */
public class GoogleAuthManager {

    private static final String TAG = "GoogleAuthManager";
    public static final String DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata";
    private static final String GOOGLE_ACCOUNT_TYPE = "com.google";

    private static volatile String lastKnownAccessToken;

    /**
     * Callback receiving the outcome of an interactive Google sign-in and Drive authorization flow.
     */
    public interface AuthCallback {
        void onAuthSuccess(String email);
        void onAuthCancelled();
        void onAuthError(String message);
    }

    @VisibleForTesting
    enum CredentialErrorAction {
        CANCELLED,
        FALLBACK_TO_SIGN_IN_BUTTON,
        FALLBACK_TO_AUTHORIZATION_CLIENT
    }

    @VisibleForTesting
    record CredentialErrorDecision(
            @NonNull CredentialErrorAction action,
            boolean noCredentialFound
    ) {
    }

    @VisibleForTesting
    @NonNull
    static CredentialErrorDecision classifyCredentialError(
            @NonNull GetCredentialException e,
            boolean useSignInWithGoogleFallback
    ) {
        if (e instanceof GetCredentialCancellationException) {
            return new CredentialErrorDecision(CredentialErrorAction.CANCELLED, false);
        }
        boolean noCredential = e instanceof NoCredentialException;
        CredentialErrorAction fallbackAction = useSignInWithGoogleFallback
                ? CredentialErrorAction.FALLBACK_TO_AUTHORIZATION_CLIENT
                : CredentialErrorAction.FALLBACK_TO_SIGN_IN_BUTTON;
        return new CredentialErrorDecision(fallbackAction, noCredential);
    }

    private final Context appContext;
    private final PreferencesManager prefs;

    public GoogleAuthManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = new PreferencesManager(this.appContext);
    }

    /**
     * Interactive sign-in and Drive appDataFolder authorization flow.
     * Step 1: If a Web Client ID is configured in {@code R.string.google_web_client_id}, selects a Google account
     * via CredentialManager to obtain the account email; otherwise proceeds directly to AuthorizationClient
     * which prompts the user to pick an account and grant the {@code drive.appdata} scope.
     * Step 2: Requests authorization for {@code https://www.googleapis.com/auth/drive.appdata}.
     */
    public void startInteractiveSignIn(
            @NonNull Activity activity,
            @NonNull ActivityResultLauncher<IntentSenderRequest> resolutionLauncher,
            @NonNull AuthCallback callback) {
        String webClientId = activity.getString(R.string.google_web_client_id).trim();
        if (!webClientId.isEmpty()) {
            requestAccountWithCredentialManager(activity, webClientId, false, resolutionLauncher, callback);
        } else {
            authorizeDriveScopeInteractive(activity, prefs.getGoogleAccountEmail(), resolutionLauncher, callback);
        }
    }

    private void requestAccountWithCredentialManager(
            @NonNull Activity activity,
            @NonNull String webClientId,
            boolean useSignInWithGoogleFallback,
            @NonNull ActivityResultLauncher<IntentSenderRequest> resolutionLauncher,
            @NonNull AuthCallback callback) {
        CredentialManager credentialManager = CredentialManager.create(activity);
        GetCredentialRequest.Builder requestBuilder = new GetCredentialRequest.Builder();

        if (useSignInWithGoogleFallback) {
            GetSignInWithGoogleOption signInOption = new GetSignInWithGoogleOption.Builder(webClientId)
                    .build();
            requestBuilder.addCredentialOption(signInOption);
        } else {
            GetGoogleIdOption googleIdOption = new GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .setAutoSelectEnabled(false)
                    .build();
            requestBuilder.addCredentialOption(googleIdOption);
        }

        credentialManager.getCredentialAsync(
                activity,
                requestBuilder.build(),
                new CancellationSignal(),
                ContextCompat.getMainExecutor(activity),
                new CredentialManagerCallback<>() {
                    @Override
                    public void onResult(GetCredentialResponse result) {
                        String email = extractEmailFromCredential(result.getCredential());
                        authorizeDriveScopeInteractive(activity, email, resolutionLauncher, callback);
                    }

                    @Override
                    public void onError(@NonNull GetCredentialException e) {
                        if (e instanceof NoCredentialException) {
                            Log.w(TAG, "No eligible Google credentials found (fallback="
                                    + useSignInWithGoogleFallback + "): " + e.getMessage());
                        }
                        CredentialErrorDecision decision =
                                classifyCredentialError(e, useSignInWithGoogleFallback);
                        switch (decision.action()) {
                            case CANCELLED -> callback.onAuthCancelled();
                            case FALLBACK_TO_SIGN_IN_BUTTON -> {
                                if (!decision.noCredentialFound()) {
                                    Log.w(TAG, "GetGoogleIdOption failed, falling back to GetSignInWithGoogleOption: "
                                            + e.getMessage());
                                }
                                requestAccountWithCredentialManager(
                                        activity, webClientId, true, resolutionLauncher, callback);
                            }
                            case FALLBACK_TO_AUTHORIZATION_CLIENT -> {
                                if (!decision.noCredentialFound()) {
                                    Log.w(TAG, "CredentialManager failed, falling back to AuthorizationClient: "
                                            + e.getMessage());
                                }
                                authorizeDriveScopeInteractive(activity, null, resolutionLauncher, callback);
                            }
                        }
                    }
                }
        );
    }

    private String extractEmailFromCredential(Credential credential) {
        if (credential instanceof CustomCredential
                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
            try {
                GoogleIdTokenCredential googleIdTokenCredential =
                        GoogleIdTokenCredential.createFrom(credential.getData());
                return googleIdTokenCredential.getEmail();
            } catch (Exception e) {
                Log.w(TAG, "Failed to parse GoogleIdTokenCredential", e);
            }
        }
        return null;
    }

    public void authorizeDriveScopeInteractive(
            @NonNull Activity activity,
            String accountEmail,
            @NonNull ActivityResultLauncher<IntentSenderRequest> resolutionLauncher,
            @NonNull AuthCallback callback) {
        AuthorizationClient authClient = Identity.getAuthorizationClient(activity);
        String staleToken = lastKnownAccessToken;
        if (staleToken != null && !staleToken.isEmpty()) {
            lastKnownAccessToken = null;
            authClient.clearToken(ClearTokenRequest.builder().setToken(staleToken).build())
                    .addOnCompleteListener(activity, ignored ->
                            performInteractiveAuthorize(activity, authClient, accountEmail, resolutionLauncher, callback));
        } else {
            performInteractiveAuthorize(activity, authClient, accountEmail, resolutionLauncher, callback);
        }
    }

    private void performInteractiveAuthorize(
            @NonNull Activity activity,
            @NonNull AuthorizationClient authClient,
            String accountEmail,
            @NonNull ActivityResultLauncher<IntentSenderRequest> resolutionLauncher,
            @NonNull AuthCallback callback) {
        AuthorizationRequest request = buildAuthorizationRequest(accountEmail);

        authClient.authorize(request)
                .addOnSuccessListener(activity, authorizationResult -> {
                    if (authorizationResult.hasResolution()) {
                        PendingIntent pendingIntent = authorizationResult.getPendingIntent();
                        if (pendingIntent != null) {
                            try {
                                if (accountEmail != null && !accountEmail.isEmpty()) {
                                    prefs.setGoogleAccountEmail(accountEmail);
                                }
                                IntentSenderRequest senderRequest =
                                        new IntentSenderRequest.Builder(pendingIntent.getIntentSender()).build();
                                resolutionLauncher.launch(senderRequest);
                                return;
                            } catch (Exception e) {
                                Log.e(TAG, "Failed to launch authorization resolution", e);
                                callback.onAuthError(e.getMessage());
                                return;
                            }
                        }
                    }
                    completeInteractiveAuth(accountEmail, authorizationResult, callback);
                })
                .addOnFailureListener(activity, e -> {
                    Log.e(TAG, "Authorization failed", e);
                    callback.onAuthError(e.getMessage());
                });
    }

    public void handleAuthorizationResolutionResult(
            @NonNull Activity activity,
            int resultCode,
            Intent data,
            @NonNull AuthCallback callback) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            callback.onAuthCancelled();
            return;
        }
        try {
            AuthorizationResult result = Identity.getAuthorizationClient(activity)
                    .getAuthorizationResultFromIntent(data);
            completeInteractiveAuth(prefs.getGoogleAccountEmail(), result, callback);
        } catch (ApiException e) {
            Log.e(TAG, "Failed to parse authorization result from intent", e);
            callback.onAuthError(e.getMessage());
        }
    }

    @VisibleForTesting
    enum TokenValidationOutcome {
        VALID,
        EMPTY_RESULT,
        RESOLUTION_REQUIRED,
        MISSING_ACCESS_TOKEN,
        MISSING_DRIVE_SCOPE
    }

    @VisibleForTesting
    @NonNull
    static TokenValidationOutcome validateBackgroundTokenResult(
            boolean hasResult,
            boolean hasResolution,
            @Nullable String accessToken,
            @Nullable List<String> grantedScopes
    ) {
        if (!hasResult) {
            return TokenValidationOutcome.EMPTY_RESULT;
        }
        if (hasResolution) {
            return TokenValidationOutcome.RESOLUTION_REQUIRED;
        }
        if (accessToken == null || accessToken.isEmpty()) {
            return TokenValidationOutcome.MISSING_ACCESS_TOKEN;
        }
        if (!hasDriveAppDataScope(grantedScopes)) {
            return TokenValidationOutcome.MISSING_DRIVE_SCOPE;
        }
        return TokenValidationOutcome.VALID;
    }

    @VisibleForTesting
    static boolean hasDriveAppDataScope(@Nullable List<String> grantedScopes) {
        return grantedScopes != null && grantedScopes.contains(DRIVE_APPDATA_SCOPE);
    }

    @VisibleForTesting
    @Nullable
    static String normalizeAccountEmail(@Nullable String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        return trimmed.contains("@") ? trimmed : null;
    }

    @VisibleForTesting
    @NonNull
    static String resolveAuthenticatedEmail(
            @Nullable String knownEmail,
            @Nullable String storedEmail,
            @NonNull String fallbackName
    ) {
        if (knownEmail != null && !knownEmail.isEmpty()) {
            return knownEmail;
        }
        if (storedEmail != null && !storedEmail.isEmpty()) {
            return storedEmail;
        }
        return fallbackName;
    }

    @VisibleForTesting
    static void persistAuthenticatedState(
            @NonNull PreferencesManager prefs,
            @NonNull String resolvedEmail
    ) {
        prefs.setGoogleAccountEmail(resolvedEmail);
        prefs.setSyncMode(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE);
        prefs.setHasSeenSyncOnboarding(true);
        prefs.setLastSyncError(null);
    }

    private void completeInteractiveAuth(
            String knownEmail,
            AuthorizationResult result,
            @NonNull AuthCallback callback) {
        String accessToken = result != null ? result.getAccessToken() : null;
        if (accessToken == null || accessToken.isEmpty()) {
            callback.onAuthError(appContext.getString(R.string.auth_error_missing_access_token));
            return;
        }

        if (!hasDriveAppDataScope(result.getGrantedScopes())) {
            Log.w(TAG, "Granted scopes do not include drive.appdata: " + result.getGrantedScopes());
            clearAccessTokenAsync(accessToken);
            callback.onAuthError(appContext.getString(R.string.auth_error_missing_drive_scope));
            return;
        }

        lastKnownAccessToken = accessToken;

        String resolvedEmail = resolveAuthenticatedEmail(
                knownEmail,
                prefs.getGoogleAccountEmail(),
                appContext.getString(R.string.google_account_fallback_name)
        );

        persistAuthenticatedState(prefs, resolvedEmail);
        callback.onAuthSuccess(resolvedEmail);
    }

    /**
     * Obtains a valid OAuth2 access token synchronously from a background thread (e.g. {@code SyncWorker}).
     * Throws {@link AuthRequiredException} if the user is not signed in or interactive consent is needed.
     */
    @NonNull
    public String getAccessTokenBlocking() throws AuthRequiredException {
        if (!prefs.isGoogleDriveMode()) {
            throw new AuthRequiredException(appContext.getString(R.string.auth_error_sync_not_enabled));
        }

        String accountEmail = normalizeAccountEmail(prefs.getGoogleAccountEmail());
        AuthorizationRequest request = buildAuthorizationRequest(accountEmail);

        try {
            AuthorizationResult result = Tasks.await(
                    Identity.getAuthorizationClient(appContext).authorize(request),
                    25,
                    TimeUnit.SECONDS
            );
            String token = result != null ? result.getAccessToken() : null;
            List<String> grantedScopes = result != null ? result.getGrantedScopes() : null;
            TokenValidationOutcome outcome = validateBackgroundTokenResult(
                    result != null,
                    result != null && result.hasResolution(),
                    token,
                    grantedScopes
            );

            return switch (outcome) {
                case EMPTY_RESULT ->
                        throw new AuthRequiredException(appContext.getString(R.string.auth_error_empty_result));
                case RESOLUTION_REQUIRED ->
                        throw new AuthRequiredException(appContext.getString(R.string.auth_error_reconsent_required));
                case MISSING_ACCESS_TOKEN ->
                        throw new AuthRequiredException(appContext.getString(R.string.auth_error_missing_access_token));
                case MISSING_DRIVE_SCOPE -> {
                    Log.w(TAG, "Background token missing drive.appdata scope: " + grantedScopes);
                    clearAccessTokenBlocking(token);
                    throw new AuthRequiredException(
                            appContext.getString(R.string.auth_error_missing_drive_scope_reconsent));
                }
                case VALID -> {
                    lastKnownAccessToken = token;
                    yield java.util.Objects.requireNonNull(token);
                }
            };
        } catch (ExecutionException | InterruptedException | TimeoutException e) {
            throw new AuthRequiredException(
                    appContext.getString(R.string.auth_error_token_fetch_format, e.getMessage()), e);
        }
    }

    /**
     * Clears a cached OAuth2 access token from Google Play Services so subsequent authorization calls
     * fetch a fresh token or trigger the interactive consent flow if access was revoked.
     */
    public void clearAccessTokenBlocking(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        if (token.equals(lastKnownAccessToken)) {
            lastKnownAccessToken = null;
        }
        try {
            Tasks.await(
                    Identity.getAuthorizationClient(appContext)
                            .clearToken(ClearTokenRequest.builder().setToken(token).build()),
                    15,
                    TimeUnit.SECONDS
            );
            Log.d(TAG, "Cleared cached Google access token.");
        } catch (Exception e) {
            Log.w(TAG, "Failed to clear cached Google access token: " + e.getMessage());
        }
    }

    private void clearAccessTokenAsync(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        if (token.equals(lastKnownAccessToken)) {
            lastKnownAccessToken = null;
        }
        try {
            Identity.getAuthorizationClient(appContext)
                    .clearToken(ClearTokenRequest.builder().setToken(token).build());
        } catch (Exception e) {
            Log.w(TAG, "clearAccessTokenAsync failed: " + e.getMessage());
        }
    }

    /**
     * Signs out from Google Drive sync by invalidating the last known access token, clearing persisted
     * sync preferences in {@link PreferencesManager}, and clearing {@link CredentialManager} session state.
     *
     * @param onComplete callback invoked on the main executor once credential cleanup finishes
     */
    public void signOut(@NonNull Runnable onComplete) {
        String tokenToClear = lastKnownAccessToken;
        lastKnownAccessToken = null;
        clearAccessTokenAsync(tokenToClear);

        prefs.clearGoogleSyncState();
        try {
            CredentialManager credentialManager = CredentialManager.create(appContext);
            credentialManager.clearCredentialStateAsync(
                    new ClearCredentialStateRequest(),
                    new CancellationSignal(),
                    ContextCompat.getMainExecutor(appContext),
                    new CredentialManagerCallback<>() {
                        @Override
                        public void onResult(Void result) {
                            onComplete.run();
                        }

                        @Override
                        public void onError(@NonNull ClearCredentialException e) {
                            Log.w(TAG, "clearCredentialStateAsync error (ignored): " + e.getMessage());
                            onComplete.run();
                        }
                    }
            );
        } catch (Exception e) {
            Log.w(TAG, "signOut clearCredentialState failed (ignored)", e);
            onComplete.run();
        }
    }

    private AuthorizationRequest buildAuthorizationRequest(String accountEmail) {
        AuthorizationRequest.Builder builder = AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(DRIVE_APPDATA_SCOPE)));
        String normalizedEmail = normalizeAccountEmail(accountEmail);
        if (normalizedEmail != null) {
            builder.setAccount(new Account(normalizedEmail, GOOGLE_ACCOUNT_TYPE));
        }
        return builder.build();
    }
}
