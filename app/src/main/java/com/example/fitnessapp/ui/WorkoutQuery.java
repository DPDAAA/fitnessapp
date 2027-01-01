package com.example.fitnessapp.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.MainThread;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.storage.WorkoutProfiles;

import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/** One scope per screen. All screens share the queue so navigation cannot overtake a save. */
@MainThread
public final class WorkoutQuery {
    public static final androidx.lifecycle.MutableLiveData<String> downloaded = new androidx.lifecycle.MutableLiveData<>();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final Context app;
    private final String profile;
    private WorkoutRepository repository; // Accessed only by WORKER.
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
    private boolean resumed;
    private volatile int version;
    private volatile boolean closed;

    public WorkoutQuery(Context context, LifecycleOwner owner) {
        app = context.getApplicationContext();
        profile = WorkoutProfiles.current(app);
        owner.getLifecycle().addObserver((LifecycleEventObserver) (source, event) -> {
            if (event == Lifecycle.Event.ON_RESUME) {
                resumed = true;
                // Wait until FragmentManager has finished restoring its fragments.
                MAIN.post(this::deliverPending);
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                resumed = false;
            } else if (event == Lifecycle.Event.ON_DESTROY) {
                pending.clear();
                closed = true;
                WORKER.execute(() -> {
                    if (repository != null) repository.close();
                });
            }
        });
    }

    // Let accepted writes finish before ownership changes, then invalidate old screens.
    public static void changeProfile(Runnable change) {
        WORKER.execute(change);
    }

    // Queue UI work only. Navigating away must never cancel an accepted write.
    private void deliver(int request, Runnable callback) {
        MAIN.post(() -> {
            if (closed || obsolete(request)) return;
            pending.add(() -> {
                if (!obsolete(request)) callback.run();
            });
            deliverPending();
        });
    }

    private void deliverPending() {
        while (resumed && !closed && !pending.isEmpty()) pending.removeFirst().run();
    }

    /** Only the newest refresh of this screen may render. */
    public <T> void load(Function<WorkoutRepository, T> read, Consumer<T> render) {
        load(read, render, this::showError);
    }

    public <T> void load(Function<WorkoutRepository, T> read, Consumer<T> render, Runnable error) {
        int request = ++version;
        submit(read, render, error, request);
    }

    /** Independent operations, especially writes, must finish even after navigation. */
    public <T> void run(Function<WorkoutRepository, T> task, Consumer<T> result) {
        run(task, result, this::showError);
    }

    public <T> void run(Function<WorkoutRepository, T> task, Consumer<T> result, Runnable error) {
        submit(task, result, error, 0);
    }

    private boolean obsolete(int request) {
        return !profile.equals(WorkoutProfiles.current(app))
                || (request != 0 && (closed || version != request));
    }

    private <T> void submit(Function<WorkoutRepository, T> task, Consumer<T> result, Runnable error, int request) {
        if (closed) return;
        WORKER.execute(() -> {
            if (obsolete(request)) return;
            try {
                if (repository == null) repository = new WorkoutRepository(app);
                T value = task.apply(repository);
                deliver(request, () -> result.accept(value));
            } catch (RuntimeException e) {
                Log.e("WorkoutQuery", "Database operation failed", e);
                deliver(request, error);
                return;
            }
            // A scheduling failure must never turn a committed local save into a failed UI action.
            try {
                if (request == 0 && repository.sync.hasReadyChanges()) {
                    com.example.fitnessapp.auth.WorkoutSync.schedule(app);
                }
            } catch (RuntimeException e) {
                Log.w("WorkoutQuery", "Could not schedule workout sync", e);
            }
        });
    }

    public void showError() {
        Toast.makeText(app, R.string.database_error, Toast.LENGTH_SHORT).show();
    }
}
