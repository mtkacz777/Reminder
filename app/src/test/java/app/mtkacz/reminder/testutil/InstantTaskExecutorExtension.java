package app.mtkacz.reminder.testutil;

import android.annotation.SuppressLint;

import androidx.annotation.NonNull;
import androidx.arch.core.executor.ArchTaskExecutor;
import androidx.arch.core.executor.TaskExecutor;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * JUnit 6 extension that routes {@link androidx.lifecycle.LiveData} background/main-thread
 * operations synchronously on the calling thread during JVM unit tests.
 */
public final class InstantTaskExecutorExtension implements BeforeEachCallback, AfterEachCallback {

    @Override
    @SuppressLint("RestrictedApi")
    public void beforeEach(@NonNull ExtensionContext context) {
        ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor() {
            @Override
            public void executeOnDiskIO(@NonNull Runnable runnable) {
                runnable.run();
            }

            @Override
            public void postToMainThread(@NonNull Runnable runnable) {
                runnable.run();
            }

            @Override
            public boolean isMainThread() {
                return true;
            }
        });
    }

    @Override
    @SuppressLint("RestrictedApi")
    public void afterEach(@NonNull ExtensionContext context) {
        ArchTaskExecutor.getInstance().setDelegate(null);
    }
}
