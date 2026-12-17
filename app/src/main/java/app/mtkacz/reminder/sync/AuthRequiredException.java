package app.mtkacz.reminder.sync;

/**
 * Checked exception indicating that silent background OAuth authorization failed (e.g., missing
 * token, HTTP 401/403 from Google Drive, or revoked consent) and interactive user sign-in is required.
 */
public class AuthRequiredException extends Exception {
    private final int httpCode;

    public AuthRequiredException(String message) {
        this(0, message, null);
    }

    public AuthRequiredException(int httpCode, String message) {
        this(httpCode, message, null);
    }

    public AuthRequiredException(String message, Throwable cause) {
        this(0, message, cause);
    }

    public AuthRequiredException(int httpCode, String message, Throwable cause) {
        super(message, cause);
        this.httpCode = httpCode;
    }

    public int getHttpCode() {
        return httpCode;
    }
}
