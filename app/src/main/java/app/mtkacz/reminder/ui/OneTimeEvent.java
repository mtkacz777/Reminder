package app.mtkacz.reminder.ui;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Wrapper for data exposed via {@link androidx.lifecycle.LiveData} that represents
 * a single-use UI event (such as navigation, snackbars, or validation errors).
 *
 * @param <T> payload type of the event
 */
public final class OneTimeEvent<T> {

    private final T content;
    private boolean handled = false;

    public OneTimeEvent(@NonNull T content) {
        this.content = content;
    }

    /**
     * Returns the event content if it has not been consumed yet, or {@code null} on subsequent calls.
     */
    @Nullable
    public synchronized T getContentIfNotHandled() {
        if (handled) {
            return null;
        }
        handled = true;
        return content;
    }

    /**
     * Returns the event content regardless of whether it was already handled.
     */
    @NonNull
    public T peekContent() {
        return content;
    }
}
