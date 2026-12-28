package com.example.fitnessapp.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.example.fitnessapp.storage.WorkoutRepository;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/** One instance per fragment view. Only the latest request may update that view. */
final class WorkoutQuery {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int version;

    <T> void load(Context context, Function<WorkoutRepository, T> query, Consumer<T> render, Runnable error) {
        Context app = context.getApplicationContext();
        int request = ++version;
        worker.execute(() -> {
            try (WorkoutRepository repo = new WorkoutRepository(app)) {
                T result = query.apply(repo);
                main.post(() -> {
                    if (request == version) render.accept(result);
                });
            } catch (RuntimeException e) {
                Log.e("WorkoutQuery", "Failed to load workout data", e);
                main.post(() -> {
                    if (request == version) error.run();
                });
            }
        });
    }

    void close() {
        version++;
        worker.shutdown();
    }
}
