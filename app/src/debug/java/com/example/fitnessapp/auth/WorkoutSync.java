package com.example.fitnessapp.auth;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.lifecycle.MutableLiveData;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutConflict;
import com.example.fitnessapp.storage.WorkoutExchange;
import com.example.fitnessapp.storage.WorkoutProfiles;
import com.example.fitnessapp.ui.WorkoutQuery;

import net.openid.appauth.AuthorizationException;
import net.openid.appauth.TokenResponse;

import org.json.JSONException;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class WorkoutSync extends Worker {
    private static final String NOW = "workouts-now";
    private static final String PERIODIC = "workouts-periodic";
    private static final Constraints ONLINE = new Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED).build();
    static final MutableLiveData<String> blocked = new MutableLiveData<>();
    static final MutableLiveData<WorkoutConflict> conflict = new MutableLiveData<>();

    public WorkoutSync(@NonNull Context app, @NonNull WorkerParameters parameters) {
        super(app, parameters);
    }

    public static void schedule(Context context) {
        if (WorkoutDbHelper.DATABASE_NAME.equals(WorkoutProfiles.current(context))) return;
        WorkManager manager = WorkManager.getInstance(context);
        manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(WorkoutSync.class, 15, TimeUnit.MINUTES)
                        .setInitialDelay(15, TimeUnit.MINUTES).setConstraints(ONLINE).build());
        manager.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE,
                new OneTimeWorkRequest.Builder(WorkoutSync.class)
                        .setInitialDelay(2, TimeUnit.SECONDS).setConstraints(ONLINE).build());
    }

    static void cancel(Context context) {
        WorkManager manager = WorkManager.getInstance(context);
        manager.cancelUniqueWork(NOW);
        manager.cancelUniqueWork(PERIODIC);
        blocked.postValue(null);
        conflict.postValue(null);
    }

    @NonNull @Override public Result doWork() {
        synchronized (WorkoutSync.class) {
            Context app = getApplicationContext();
            String profile = WorkoutProfiles.current(app);
            if (isStopped() || WorkoutDbHelper.DATABASE_NAME.equals(profile)) return Result.success();
            KeycloakClient client = new KeycloakClient(app);
            try {
                TokenResponse token = TokenExchange.request(client, new SessionStore(app), null);
                if (token == null || isStopped()) return Result.success();
                UUID id = client.verifyAccount(token.accessToken);
                if (id == null) return Result.retry();
                if (!profile.equals(WorkoutProfiles.databaseFor(id))) return Result.failure();
                WorkoutExchange exchange = new WorkoutExchange(app, id, new WorkoutApi(token.accessToken), this::isStopped);
                try {
                    boolean success = exchange.run();
                    if (isStopped() || !profile.equals(WorkoutProfiles.current(app))) return Result.success();
                    conflict.postValue(exchange.conflict);
                    blocked.postValue(success ? null : profile);
                } finally {
                    if (exchange.changed) WorkoutQuery.downloaded.postValue(profile);
                }
                return Result.success();
            } catch (AuthorizationException e) {
                if (!"invalid_grant".equals(e.error)) return Result.retry();
                blocked.postValue(profile);
                return Result.failure();
            } catch (GeneralSecurityException e) {
                blocked.postValue(profile);
                return Result.failure();
            } catch (IOException | InterruptedException | JSONException e) {
                return Result.retry();
            } finally {
                client.service.dispose();
            }
        }
    }
}
