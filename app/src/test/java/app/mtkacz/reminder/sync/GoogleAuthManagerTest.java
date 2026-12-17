package app.mtkacz.reminder.sync;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.GetCredentialInterruptedException;
import androidx.credentials.exceptions.NoCredentialException;

import java.util.List;

import app.mtkacz.reminder.sync.GoogleAuthManager.CredentialErrorAction;
import app.mtkacz.reminder.sync.GoogleAuthManager.CredentialErrorDecision;
import app.mtkacz.reminder.sync.GoogleAuthManager.TokenValidationOutcome;
import app.mtkacz.reminder.testutil.InMemoryTestFakes.InMemorySharedPreferences;
import app.mtkacz.reminder.util.PreferencesManager;

class GoogleAuthManagerTest {

    @Nested
    class ScopeAndTokenOutcomeValidationTests {

        static final List<Arguments> scopeCases = List.of(
                Arguments.of(null, false),
                Arguments.of(List.of(), false),
                Arguments.of(List.of("email", "profile"), false),
                Arguments.of(List.of("https://www.googleapis.com/auth/drive.file"), false),
                Arguments.of(List.of(GoogleAuthManager.DRIVE_APPDATA_SCOPE), true),
                Arguments.of(List.of("email", GoogleAuthManager.DRIVE_APPDATA_SCOPE, "profile"), true)
        );

        @ParameterizedTest
        @FieldSource("scopeCases")
        void hasDriveAppDataScope_requiresExactAppDataScope(
                List<String> grantedScopes,
                boolean expectedValid
        ) {
            assertEquals(expectedValid, GoogleAuthManager.hasDriveAppDataScope(grantedScopes));
        }

        static final List<Arguments> validationCases = List.of(
                Arguments.of(false, false, "tok", List.of(GoogleAuthManager.DRIVE_APPDATA_SCOPE),
                        TokenValidationOutcome.EMPTY_RESULT),
                Arguments.of(true, true, "tok", List.of(GoogleAuthManager.DRIVE_APPDATA_SCOPE),
                        TokenValidationOutcome.RESOLUTION_REQUIRED),
                Arguments.of(true, true, null, List.of(),
                        TokenValidationOutcome.RESOLUTION_REQUIRED),
                Arguments.of(true, false, null, List.of(GoogleAuthManager.DRIVE_APPDATA_SCOPE),
                        TokenValidationOutcome.MISSING_ACCESS_TOKEN),
                Arguments.of(true, false, "", List.of(GoogleAuthManager.DRIVE_APPDATA_SCOPE),
                        TokenValidationOutcome.MISSING_ACCESS_TOKEN),
                Arguments.of(true, false, "tok", List.of("email"),
                        TokenValidationOutcome.MISSING_DRIVE_SCOPE),
                Arguments.of(true, false, "tok", null,
                        TokenValidationOutcome.MISSING_DRIVE_SCOPE),
                Arguments.of(true, false, "valid-token", List.of("openid", GoogleAuthManager.DRIVE_APPDATA_SCOPE),
                        TokenValidationOutcome.VALID)
        );

        @ParameterizedTest
        @FieldSource("validationCases")
        void validateBackgroundTokenResult_evaluatesPrecedenceCorrectly(
                boolean hasResult,
                boolean hasResolution,
                String accessToken,
                List<String> grantedScopes,
                TokenValidationOutcome expectedOutcome
        ) {
            assertEquals(
                    expectedOutcome,
                    GoogleAuthManager.validateBackgroundTokenResult(
                            hasResult, hasResolution, accessToken, grantedScopes)
            );
        }
    }

    @Nested
    class AccountEmailAndStatePersistenceTests {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "Google Account", "no-at-symbol"})
        void normalizeAccountEmail_rejectsNullBlankOrFallbackLabelsWithoutAtSign(String rawEmail) {
            assertNull(GoogleAuthManager.normalizeAccountEmail(rawEmail));
        }

        @ParameterizedTest
        @CsvSource({
                "user@example.com, user@example.com",
                "'  work.user@domain.pl  ', work.user@domain.pl"
        })
        void normalizeAccountEmail_trimsAndReturnsValidAccountEmails(String rawEmail, String expected) {
            assertEquals(expected, GoogleAuthManager.normalizeAccountEmail(rawEmail));
        }

        @ParameterizedTest(name = "known={0}, stored={1} -> {2}")
        @CsvSource(nullValues = "NULL", value = {
                "fresh@example.com, old@example.com, fresh@example.com",
                "fresh@example.com, NULL, fresh@example.com",
                "NULL, saved@example.com, saved@example.com",
                "'', saved@example.com, saved@example.com",
                "NULL, NULL, Google Account",
                "'', '', Google Account"
        })
        void resolveAuthenticatedEmail_prefersKnownThenStoredThenFallback(
                String knownEmail,
                String storedEmail,
                String expectedEmail
        ) {
            assertEquals(
                    expectedEmail,
                    GoogleAuthManager.resolveAuthenticatedEmail(knownEmail, storedEmail, "Google Account")
            );
        }

        @Test
        void persistAuthenticatedState_enablesDriveSyncMarksOnboardingSeenAndClearsPreviousErrors() {
            PreferencesManager prefs = new PreferencesManager(
                    new InMemorySharedPreferences(),
                    new InMemorySharedPreferences()
            );
            prefs.setLastSyncError("401 auth required");
            prefs.setLastSyncAuthRequired(true);

            GoogleAuthManager.persistAuthenticatedState(prefs, "synced@example.com");

            assertAll(
                    () -> assertEquals("synced@example.com", prefs.getGoogleAccountEmail()),
                    () -> assertEquals(PreferencesManager.SYNC_MODE_GOOGLE_DRIVE, prefs.getSyncMode()),
                    () -> assertTrue(prefs.isGoogleDriveMode()),
                    () -> assertTrue(prefs.hasSeenSyncOnboarding()),
                    () -> assertNull(prefs.getLastSyncError()),
                    () -> assertFalse(prefs.isLastSyncAuthRequired())
            );
        }
    }

    @Nested
    class CredentialErrorClassificationTests {

        static final List<Arguments> credentialErrorCases = List.of(
                Arguments.of(
                        new GetCredentialCancellationException("user cancelled"),
                        false,
                        CredentialErrorAction.CANCELLED,
                        false
                ),
                Arguments.of(
                        new GetCredentialCancellationException("user cancelled"),
                        true,
                        CredentialErrorAction.CANCELLED,
                        false
                ),
                Arguments.of(
                        new NoCredentialException("no accounts"),
                        false,
                        CredentialErrorAction.FALLBACK_TO_SIGN_IN_BUTTON,
                        true
                ),
                Arguments.of(
                        new NoCredentialException("no accounts"),
                        true,
                        CredentialErrorAction.FALLBACK_TO_AUTHORIZATION_CLIENT,
                        true
                ),
                Arguments.of(
                        new GetCredentialInterruptedException("interrupted"),
                        false,
                        CredentialErrorAction.FALLBACK_TO_SIGN_IN_BUTTON,
                        false
                ),
                Arguments.of(
                        new GetCredentialInterruptedException("interrupted"),
                        true,
                        CredentialErrorAction.FALLBACK_TO_AUTHORIZATION_CLIENT,
                        false
                )
        );

        @ParameterizedTest
        @FieldSource("credentialErrorCases")
        void classifyCredentialError_handlesCancellationNoCredentialAndGenericErrors(
                GetCredentialException exception,
                boolean useSignInWithGoogleFallback,
                CredentialErrorAction expectedAction,
                boolean expectedNoCredentialFound
        ) {
            CredentialErrorDecision decision = GoogleAuthManager.classifyCredentialError(
                    exception, useSignInWithGoogleFallback);

            assertAll(
                    () -> assertEquals(expectedAction, decision.action()),
                    () -> assertEquals(expectedNoCredentialFound, decision.noCredentialFound())
            );
        }
    }
}
