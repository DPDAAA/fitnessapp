package com.example.fitnessapp.auth;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutProfiles;

/** Per-profile history. Transient running/queued states come from WorkManager. */
final class SyncStatus {
    enum Outcome { NONE, SUCCESS, PENDING, RETRY, BLOCKED, SIGN_IN }

    final String profile;
    final Outcome outcome;
    final long lastSuccess;
    final long pending;

    private SyncStatus(String profile, Outcome outcome, long lastSuccess, long pending) {
        this.profile = profile;
        this.outcome = outcome;
        this.lastSuccess = lastSuccess;
        this.pending = pending;
    }

    private static SharedPreferences history(Context app) {
        return app.getSharedPreferences("workout_sync_status", Context.MODE_PRIVATE);
    }

    static void record(Context app, String profile, Outcome result) {
        if (WorkoutDbHelper.DATABASE_NAME.equals(profile) || !profile.equals(WorkoutProfiles.current(app))) return;
        SharedPreferences.Editor edit = history(app).edit().putString(profile + ".outcome", result.name());
        if (result == Outcome.SUCCESS) edit.putLong(profile + ".success", System.currentTimeMillis());
        edit.apply();
    }

    static SyncStatus read(Context app, long pending) {
        String profile = WorkoutProfiles.current(app);
        SharedPreferences prefs = history(app);
        Outcome outcome = Outcome.valueOf(prefs.getString(profile + ".outcome", Outcome.NONE.name()));
        return new SyncStatus(profile, outcome, prefs.getLong(profile + ".success", 0), pending);
    }

    int heading(boolean running, boolean queued, boolean conflict) {
        if (conflict) return R.string.sync_conflict;
        if (running) return R.string.sync_running;
        if (queued) return R.string.sync_waiting;
        if (outcome == Outcome.SIGN_IN) return R.string.sync_sign_in;
        if (outcome == Outcome.RETRY) return R.string.sync_retry;
        if (outcome == Outcome.BLOCKED) return R.string.sync_attention;
        if (pending > 0) return R.string.sync_pending;
        return outcome == Outcome.SUCCESS ? R.string.sync_success : R.string.sync_waiting;
    }
}
