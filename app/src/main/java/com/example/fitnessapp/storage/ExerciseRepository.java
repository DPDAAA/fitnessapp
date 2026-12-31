package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.model.Exercise;

import java.util.ArrayList;
import java.util.List;

/** Exercise catalog shared by presets and live workouts. */
public final class ExerciseRepository {
    private final SQLiteDatabase db;

    ExerciseRepository(SQLiteDatabase db) {
        this.db = db;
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
}
