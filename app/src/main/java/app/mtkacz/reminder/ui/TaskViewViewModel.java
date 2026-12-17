package app.mtkacz.reminder.ui;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.concurrent.Executor;

import app.mtkacz.reminder.data.AppDatabase;
import app.mtkacz.reminder.data.Task;
import app.mtkacz.reminder.data.TaskRepository;

/**
 * ViewModel for {@link TaskViewActivity} managing loading a task or recurring occurrence,
 * toggling completion state, and deleting tasks or single occurrences with undo support.
 */
public class TaskViewViewModel extends ViewModel {

    private final TaskRepository repository;
    private final Executor ioExecutor;

    private final MutableLiveData<Task> task = new MutableLiveData<>();
    private final MutableLiveData<OneTimeEvent<Boolean>> navigateBackEvent =
            new MutableLiveData<>();

    private int taskId = -1;
    private long occurrenceDate = 0L;

    @NonNull
    public static ViewModelProvider.Factory factory(@NonNull Context context) {
        final Context appContext = context.getApplicationContext();
        return new ViewModelProvider.Factory() {
            @NonNull
            @Override
            @SuppressWarnings("unchecked")
            public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
                if (modelClass.isAssignableFrom(TaskViewViewModel.class)) {
                    return (T) new TaskViewViewModel(
                            new TaskRepository(appContext),
                            AppDatabase.databaseExecutor
                    );
                }
                throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
            }
        };
    }

    @VisibleForTesting
    public TaskViewViewModel(@NonNull TaskRepository repository, @NonNull Executor ioExecutor) {
        this.repository = repository;
        this.ioExecutor = ioExecutor;
    }

    @NonNull
    public LiveData<Task> getTask() {
        return task;
    }

    @NonNull
    public LiveData<OneTimeEvent<Boolean>> getNavigateBackEvent() {
        return navigateBackEvent;
    }

    @Nullable
    public Task getCurrentTask() {
        return task.getValue();
    }

    public int getTaskId() {
        return taskId;
    }

    public long getOccurrenceDate() {
        return occurrenceDate;
    }

    public void setTarget(int taskId, long occurrenceDate) {
        this.taskId = taskId;
        this.occurrenceDate = occurrenceDate;
        if (taskId == -1) {
            navigateBackEvent.setValue(new OneTimeEvent<>(Boolean.TRUE));
        }
    }

    public void loadTask() {
        final int targetTaskId = taskId;
        final long targetOccurrenceDate = occurrenceDate;
        if (targetTaskId == -1) {
            navigateBackEvent.setValue(new OneTimeEvent<>(Boolean.TRUE));
            return;
        }
        ioExecutor.execute(() -> reloadAndPostTask(targetTaskId, targetOccurrenceDate));
    }

    public void toggleCompletion() {
        final Task current = task.getValue();
        if (current == null) {
            return;
        }
        final int targetTaskId = taskId;
        final long targetOccurrenceDate = occurrenceDate;
        final Task taskCopy = current.copy();
        final boolean newStatus = !taskCopy.isCompleted();
        ioExecutor.execute(() -> {
            repository.toggleTaskCompletionSync(taskCopy, newStatus);
            reloadAndPostTask(targetTaskId, targetOccurrenceDate);
        });
    }

    public void deleteTask(int targetTaskId, long targetOccurrenceDate, boolean deleteAll) {
        if (targetTaskId == -1) {
            return;
        }
        final Task currentSnapshot = task.getValue();
        if (deleteAll) {
            ioExecutor.execute(() -> {
                TaskRepository.DeleteUndoSnapshot snapshot =
                        repository.deleteTaskByIdWithUndoSync(targetTaskId);
                if (snapshot != null) {
                    TaskRepository.setPendingDeleteUndo(snapshot);
                }
                navigateBackEvent.postValue(new OneTimeEvent<>(Boolean.TRUE));
            });
            return;
        }

        final long effectiveOccurrenceDate = targetOccurrenceDate != 0L
                ? targetOccurrenceDate
                : (currentSnapshot != null ? currentSnapshot.getDateTime() : 0L);
        if (effectiveOccurrenceDate == 0L) {
            return;
        }
        ioExecutor.execute(() -> {
            TaskRepository.DeleteUndoSnapshot snapshot =
                    repository.excludeOccurrenceWithUndoSync(targetTaskId, effectiveOccurrenceDate);
            if (snapshot != null) {
                TaskRepository.setPendingDeleteUndo(snapshot);
            }
            navigateBackEvent.postValue(new OneTimeEvent<>(Boolean.TRUE));
        });
    }

    private void reloadAndPostTask(int targetTaskId, long targetOccurrenceDate) {
        Task originalTask = repository.getTaskByIdSync(targetTaskId);
        if (originalTask == null) {
            navigateBackEvent.postValue(new OneTimeEvent<>(Boolean.TRUE));
            return;
        }
        Task projected = (targetOccurrenceDate != 0L)
                ? originalTask.createOccurrence(targetOccurrenceDate)
                : originalTask;
        task.postValue(projected);
    }
}
