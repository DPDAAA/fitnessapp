package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.model.*;

import java.util.ArrayList;
import java.util.List;

/** Exercise catalog and its links to presets. */
public final class ExerciseRepository {
    private final SQLiteDatabase db;
    private final DatabaseWrites writes;

    ExerciseRepository(SQLiteDatabase db, DatabaseWrites writes) {
        this.db = db;
        this.writes = writes;
    }

    public long insertExercise(Exercise exercise) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_EXERCISE_NAME, exercise.getName());
        cv.put(WorkoutDbHelper.COL_EXERCISE_MUSCLE, exercise.getMuscleGroup());
        return db.insert(WorkoutDbHelper.TABLE_EXERCISE, null, cv);
    }

    public int updateExercise(Exercise exercise) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_EXERCISE_NAME, exercise.getName());
        cv.put(WorkoutDbHelper.COL_EXERCISE_MUSCLE, exercise.getMuscleGroup());
        return db.update(WorkoutDbHelper.TABLE_EXERCISE, cv, WorkoutDbHelper.COL_EXERCISE_ID + " = ?", new String[]{String.valueOf(exercise.getId())});
    }

    public boolean deleteExercise(long exerciseId) {
        String[] args = {String.valueOf(exerciseId)};
        return writes.run(() -> {
            List<Long> presets = new ArrayList<>();
            try (Cursor rows = db.rawQuery("SELECT DISTINCT preset_id FROM preset_exercise WHERE exercise_id=?", args)) {
                while (rows.moveToNext()) presets.add(rows.getLong(0));
            }
            db.delete(WorkoutDbHelper.TABLE_PRESET_EX, WorkoutDbHelper.COL_PRESET_EX_EXERCISE_ID + "=?", args);
            for (long presetId : presets) writes.normalizeOrder(WorkoutDbHelper.TABLE_PRESET_EX, "preset_id", presetId);
            return db.delete(WorkoutDbHelper.TABLE_EXERCISE, WorkoutDbHelper.COL_EXERCISE_ID + "=?", args);
        }) == 1;
    }

    public List<Exercise> getAllExercises() {
        List<Exercise> list = new ArrayList<>();
        Cursor cursor = db.query(WorkoutDbHelper.TABLE_EXERCISE, null, null, null, null, null, WorkoutDbHelper.COL_EXERCISE_NAME + " ASC");
        while (cursor.moveToNext()) {
            list.add(new Exercise(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_EXERCISE_ID)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_EXERCISE_NAME)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_EXERCISE_MUSCLE))
            ));
        }
        cursor.close();
        return list;
    }

    public int getExerciseCount() {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + WorkoutDbHelper.TABLE_EXERCISE, null);
        int count = 0;
        if(c.moveToFirst()) count = c.getInt(0);
        c.close();
        return count;
    }
}
