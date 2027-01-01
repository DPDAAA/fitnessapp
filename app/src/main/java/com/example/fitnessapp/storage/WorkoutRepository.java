package com.example.fitnessapp.storage;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

/** Owns the connection for one WorkoutQuery. The individual repositories never close it. */
public final class WorkoutRepository implements AutoCloseable {
    private final WorkoutDbHelper helper;
    public final ExerciseRepository exercises;
    public final PresetRepository presets;
    public final SessionRepository sessions;
    public final SetRepository sets;
    public final StatisticsRepository statistics;
    public final WorkoutSyncRepository sync;

    public WorkoutRepository(Context context) {
        helper = new WorkoutDbHelper(context);
        SQLiteDatabase db = helper.getWritableDatabase();
        DatabaseWrites writes = new DatabaseWrites(db);
        exercises = new ExerciseRepository(db);
        presets = new PresetRepository(db, writes);
        sessions = new SessionRepository(db, writes, presets);
        sets = new SetRepository(db, writes);
        statistics = new StatisticsRepository(db, sets);
        sync = new WorkoutSyncRepository(db, context, helper.getDatabaseName());
    }

    @Override public void close() {
        helper.close();
    }
}
