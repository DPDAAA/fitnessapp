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

import com.example.fitnessapp.storage.WorkoutRepository;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/** One scope per screen. All screens share the queue so navigation cannot overtake a save. */
@MainThread
public final class WorkoutQuery {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final Context app;
    private WorkoutRepository repository; // Accessed only by WORKER.
    private volatile int version;
    private volatile boolean closed;

    public WorkoutQuery(Context context, LifecycleOwner owner) {
        app = context.getApplicationContext();
        owner.getLifecycle().addObserver((LifecycleEventObserver) (source, event) -> {
            if (event == Lifecycle.Event.ON_DESTROY) {
                closed = true;
                WORKER.execute(() -> {
                    if (repository != null) repository.close();
                });
            }
        });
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
        return request != 0 && (closed || version != request);
    }

    private <T> void submit(Function<WorkoutRepository, T> task, Consumer<T> result, Runnable error, int request) {
        if (closed) return;
        WORKER.execute(() -> {
            if (obsolete(request)) return;
            try {
                if (repository == null) repository = new WorkoutRepository(app);
                T value = task.apply(repository);
                MAIN.post(() -> {
                    if (!closed && !obsolete(request)) result.accept(value);
                });
            } catch (RuntimeException e) {
                Log.e("WorkoutQuery", "Database operation failed", e);
                MAIN.post(() -> {
                    if (!closed && !obsolete(request)) error.run();
                });
            }
        });
    }

    public void showError() {
        Toast.makeText(app, "Datenbankfehler. Bitte erneut versuchen.", Toast.LENGTH_SHORT).show();
    }
}
