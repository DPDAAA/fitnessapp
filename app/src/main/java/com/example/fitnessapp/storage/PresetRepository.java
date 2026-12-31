package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.model.*;

import java.util.ArrayList;
import java.util.List;

/** Training plans and their ordered exercise lists. */
public final class PresetRepository {
    private final SQLiteDatabase db;
    private final DatabaseWrites writes;
    private final ExerciseRepository exerciseRepository;

    PresetRepository(SQLiteDatabase db, DatabaseWrites writes, ExerciseRepository exerciseRepository) {
        this.db = db;
        this.writes = writes;
        this.exerciseRepository = exerciseRepository;
    }

    public boolean deletePreset(long presetId) {
        String[] args = {String.valueOf(presetId)};
        return writes.run(() -> {
            db.delete(WorkoutDbHelper.TABLE_PRESET_EX, WorkoutDbHelper.COL_PRESET_EX_PRESET_ID + "=?", args);
            return db.delete(WorkoutDbHelper.TABLE_PRESET, WorkoutDbHelper.COL_PRESET_ID + "=?", args);
        }) == 1;
    }

    public void updatePresetName(long presetId, String newName) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_PRESET_NAME, newName);
        db.update(WorkoutDbHelper.TABLE_PRESET, cv, WorkoutDbHelper.COL_PRESET_ID + " = ?", new String[]{String.valueOf(presetId)});
    }

    public boolean deletePresetExercise(long presetExerciseId) {
        return writes.removeExerciseRow(WorkoutDbHelper.TABLE_PRESET_EX, "preset_id", presetExerciseId);
    }

    public boolean savePresetOrder(long presetId, List<PresetExercise> exercises) {
        boolean saved = writes.run(() -> {
            for (int i = 0; i < exercises.size(); i++) {
                PresetExercise exercise = exercises.get(i);
                if (exercise.getOrderIndex() == i) continue;
                ContentValues values = new ContentValues();
                values.put("order_index", i);
                String[] args = {String.valueOf(exercise.getId()), String.valueOf(presetId)};
                if (db.update(WorkoutDbHelper.TABLE_PRESET_EX, values,
                        "id=? AND preset_id=?", args) != 1) return -1;
            }
            return 1;
        }) == 1;
        if (saved) {
            for (int i = 0; i < exercises.size(); i++) exercises.get(i).setOrderIndex(i);
        }
        return saved;
    }

    public WorkoutPreset getPresetById(long presetId) {
        Cursor cursor = db.query(WorkoutDbHelper.TABLE_PRESET, null, WorkoutDbHelper.COL_PRESET_ID + " = ?", new String[]{String.valueOf(presetId)}, null, null, null);
        WorkoutPreset preset = null;
        if (cursor.moveToFirst()) {
            preset = new WorkoutPreset(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_ID)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_NAME)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_CREATED))
            );
        }
        cursor.close();
        return preset;
    }

    public long insertPreset(WorkoutPreset preset) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_PRESET_NAME, preset.getName());
        cv.put(WorkoutDbHelper.COL_PRESET_CREATED, preset.getCreatedAt());
        return db.insert(WorkoutDbHelper.TABLE_PRESET, null, cv);
    }

    public List<WorkoutPreset> getAllPresets() {
        List<WorkoutPreset> list = new ArrayList<>();
        Cursor cursor = db.query(WorkoutDbHelper.TABLE_PRESET, null, null, null, null, null, WorkoutDbHelper.COL_PRESET_ID + " ASC");
        while (cursor.moveToNext()) {
            list.add(new WorkoutPreset(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_ID)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_NAME)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_CREATED))
            ));
        }
        cursor.close();
        return list;
    }

    public long insertPresetExercise(PresetExercise pe) {
        return appendPresetExercise(pe.getPresetId(), pe.getExerciseId());
    }

    public long appendPresetExercise(long presetId, long exerciseId) {
        return writes.run(() -> appendPresetRow(presetId, exerciseId));
    }

    private long appendPresetRow(long presetId, long exerciseId) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_PRESET_EX_PRESET_ID, presetId);
        cv.put(WorkoutDbHelper.COL_PRESET_EX_EXERCISE_ID, exerciseId);
        cv.put(WorkoutDbHelper.COL_PRESET_EX_ORDER,
                writes.normalizeOrder(WorkoutDbHelper.TABLE_PRESET_EX, "preset_id", presetId));
        return db.insertOrThrow(WorkoutDbHelper.TABLE_PRESET_EX, null, cv);
    }

    public List<PresetExercise> getExercisesForPreset(long presetId) {
        List<PresetExercise> list = new ArrayList<>();
        String query = "SELECT pe.*, e.name, e.muscle_group FROM " + WorkoutDbHelper.TABLE_PRESET_EX + " pe " +
                       "JOIN " + WorkoutDbHelper.TABLE_EXERCISE + " e ON pe.exercise_id = e.id " +
                       "WHERE pe.preset_id = ? ORDER BY pe.order_index, pe.id";
        Cursor cursor = db.rawQuery(query, new String[]{String.valueOf(presetId)});
        while (cursor.moveToNext()) {
            list.add(new PresetExercise(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_EX_ID)),
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_EX_PRESET_ID)),
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_EX_EXERCISE_ID)),
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_PRESET_EX_ORDER)),
                    cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    cursor.getString(cursor.getColumnIndexOrThrow("muscle_group"))
            ));
        }
        cursor.close();
        return list;
    }

    public int getPresetCount() {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + WorkoutDbHelper.TABLE_PRESET, null);
        int count = 0;
        if(c.moveToFirst()) count = c.getInt(0);
        c.close();
        return count;
    }

    // ================= LEGACY SHIMS (for UI compilation) =================

    public List<TrainingDay> getAllDays() {
        List<TrainingDay> days = new ArrayList<>();
        List<WorkoutPreset> presets = getAllPresets();
        for (WorkoutPreset p : presets) {
            days.add(new TrainingDay(p.getId(), p.getName(), false));
        }
        return days;
    }

    public void updateTrainingDay(TrainingDay day) {
        // No-op for now
    }

    public List<PlanExercise> getExercisesForDay(long dayId) {
        List<PlanExercise> list = new ArrayList<>();
        List<PresetExercise> presetExercises = getExercisesForPreset(dayId);
        for (PresetExercise pe : presetExercises) {
            list.add(new PlanExercise(pe.getId(), pe.getPresetId(), pe.getName(), pe.getMuscleGroup(), 0, 0, 0.0));
        }
        return list;
    }

    public long insertPlanExercise(long dayId, String name, String muscle, int sets, int reps, double weight) {
        return writes.run(() -> {
            long exerciseId = exerciseRepository.insertExercise(new Exercise(name, muscle));
            if (exerciseId <= 0) return -1;
            return appendPresetRow(dayId, exerciseId);
        });
    }

    public int deletePlanExercise(long exerciseId) {
        return deletePresetExercise(exerciseId) ? 1 : 0;
    }
}
