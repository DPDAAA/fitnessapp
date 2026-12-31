package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.SQLException;
import android.util.Log;
import android.util.SparseLongArray;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.model.*;
import com.example.fitnessapp.util.TimeUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

public class WorkoutRepository implements AutoCloseable {

    private WorkoutDbHelper dbHelper;
    private SQLiteDatabase db;

    private static boolean timestampsNormalized = false;

    public WorkoutRepository(Context context) {
        dbHelper = new WorkoutDbHelper(context);
        db = dbHelper.getWritableDatabase();
        if (!timestampsNormalized) {
            normalizeTimestamps();
            timestampsNormalized = true;
        }
    }

    /**
     * Fixes the V2 migration issue where old string timestamps like "2023-10-25 14:30"
     * prevent CAST(start_time AS INTEGER) from working in V3 queries.
     */
    private void normalizeTimestamps() {
        Cursor cursor = db.rawQuery("SELECT id, start_time, end_time FROM " + WorkoutDbHelper.TABLE_SESSION + 
                                    " WHERE start_time LIKE '%-%' OR end_time LIKE '%-%'", null);
        if (cursor.getCount() == 0) {
            cursor.close();
            return;
        }

        db.beginTransaction();
        try {
            while(cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String start = cursor.getString(1);
                String end = cursor.getString(2);

                ContentValues cv = new ContentValues();
                if (start != null && start.contains("-")) {
                    long startMs = TimeUtils.parseTimeMs(start);
                    if (startMs > 0) cv.put(WorkoutDbHelper.COL_SESSION_START, String.valueOf(startMs));
                }
                if (end != null && end.contains("-")) {
                    long endMs = TimeUtils.parseTimeMs(end);
                    if (endMs > 0) cv.put(WorkoutDbHelper.COL_SESSION_END, String.valueOf(endMs));
                }

                if (cv.size() > 0) {
                    db.update(WorkoutDbHelper.TABLE_SESSION, cv, "id = ?", new String[]{String.valueOf(id)});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            cursor.close();
        }
    }

    /** A positive row ID or affected row count commits the entire operation. */
    private long writeAtomically(LongSupplier operation) {
        try {
            db.beginTransaction();
            try {
                long result = operation.getAsLong();
                if (result > 0) db.setTransactionSuccessful();
                return result;
            } finally {
                db.endTransaction();
            }
        } catch (SQLException failure) {
            Log.e("WorkoutRepository", "Database transaction failed", failure);
            return -1;
        }
    }

    // ================= EXERCISE =================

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
        return writeAtomically(() -> {
            List<Long> presets = new ArrayList<>();
            try (Cursor rows = db.rawQuery("SELECT DISTINCT preset_id FROM preset_exercise WHERE exercise_id=?", args)) {
                while (rows.moveToNext()) presets.add(rows.getLong(0));
            }
            db.delete(WorkoutDbHelper.TABLE_PRESET_EX, WorkoutDbHelper.COL_PRESET_EX_EXERCISE_ID + "=?", args);
            for (long presetId : presets) normalizeOrder(WorkoutDbHelper.TABLE_PRESET_EX, "preset_id", presetId);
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

    // ================= PRESETS =================

    public boolean deletePreset(long presetId) {
        String[] args = {String.valueOf(presetId)};
        return writeAtomically(() -> {
            db.delete(WorkoutDbHelper.TABLE_PRESET_EX, WorkoutDbHelper.COL_PRESET_EX_PRESET_ID + "=?", args);
            return db.delete(WorkoutDbHelper.TABLE_PRESET, WorkoutDbHelper.COL_PRESET_ID + "=?", args);
        }) == 1;
    }

    public void updatePresetName(long presetId, String newName) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_PRESET_NAME, newName);
        db.update(WorkoutDbHelper.TABLE_PRESET, cv, WorkoutDbHelper.COL_PRESET_ID + " = ?", new String[]{String.valueOf(presetId)});
    }

    // Called inside the same transaction as the insert/delete. IDs break ties in older backups.
    private int normalizeOrder(String table, String parent, long parentId) {
        String[] args = {String.valueOf(parentId)};
        SparseLongArray changed = new SparseLongArray();
        int count = 0;
        try (Cursor rows = db.query(table, new String[]{"id", "order_index"}, parent + "=?",
                args, null, null, "order_index, id")) {
            while (rows.moveToNext()) {
                if (rows.getLong(1) != count) changed.append(count, rows.getLong(0));
                count++;
            }
        }
        ContentValues values = new ContentValues();
        for (int i = 0; i < changed.size(); i++) {
            values.put("order_index", changed.keyAt(i));
            if (db.update(table, values, "id=?", new String[]{String.valueOf(changed.valueAt(i))}) != 1) {
                throw new SQLException("Could not normalize exercise order");
            }
        }
        return count;
    }

    private boolean removeExerciseRow(String table, String parent, long id) {
        return writeAtomically(() -> {
            String[] args = {String.valueOf(id)};
            long parentId;
            try (Cursor row = db.query(table, new String[]{parent}, "id=?", args, null, null, null)) {
                if (!row.moveToFirst()) return -1;
                parentId = row.getLong(0);
            }
            if (db.delete(table, "id=?", args) != 1) return -1;
            normalizeOrder(table, parent, parentId);
            return 1;
        }) == 1;
    }

    public boolean deletePresetExercise(long presetExerciseId) {
        return removeExerciseRow(WorkoutDbHelper.TABLE_PRESET_EX, "preset_id", presetExerciseId);
    }

    public boolean savePresetOrder(long presetId, List<PresetExercise> exercises) {
        boolean saved = writeAtomically(() -> {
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
        return writeAtomically(() -> appendPresetRow(presetId, exerciseId));
    }

    private long appendPresetRow(long presetId, long exerciseId) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_PRESET_EX_PRESET_ID, presetId);
        cv.put(WorkoutDbHelper.COL_PRESET_EX_EXERCISE_ID, exerciseId);
        cv.put(WorkoutDbHelper.COL_PRESET_EX_ORDER,
                normalizeOrder(WorkoutDbHelper.TABLE_PRESET_EX, "preset_id", presetId));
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

    // ================= SESSIONS =================

    public Session getLastCompletedSession() {
        Cursor cursor = db.query(WorkoutDbHelper.TABLE_SESSION, null, WorkoutDbHelper.COL_SESSION_STATUS + " = ?", new String[]{String.valueOf(Session.STATUS_COMPLETED)}, null, null, "CAST(start_time AS INTEGER) DESC, id DESC", "1");
        Session session = null;
        if (cursor.moveToFirst()) {
            Long presetId = null;
            if (!cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_PRESET_ID))) {
                presetId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_PRESET_ID));
            }
            session = new Session(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_ID)),
                    presetId,
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_START)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_END)),
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_STATUS))
            );
        }
        cursor.close();
        return session;
    }

    public int getExerciseCountForSession(long sessionId) {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + WorkoutDbHelper.TABLE_SESSION_EX + " WHERE " + WorkoutDbHelper.COL_SESSION_EX_SESSION_ID + " = ?", new String[]{String.valueOf(sessionId)});
        int count = 0;
        if (c.moveToFirst()) count = c.getInt(0);
        c.close();
        return count;
    }

    public int getSetCountForSession(long sessionId) {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + WorkoutDbHelper.TABLE_SET + " s JOIN " + WorkoutDbHelper.TABLE_SESSION_EX + " se ON s." + WorkoutDbHelper.COL_SET_SESSION_EX_ID + " = se." + WorkoutDbHelper.COL_SESSION_EX_ID + " WHERE se." + WorkoutDbHelper.COL_SESSION_EX_SESSION_ID + " = ?", new String[]{String.valueOf(sessionId)});
        int count = 0;
        if (c.moveToFirst()) count = c.getInt(0);
        c.close();
        return count;
    }

    public Session getActiveSession() {
        Cursor cursor = db.query(WorkoutDbHelper.TABLE_SESSION, null, WorkoutDbHelper.COL_SESSION_STATUS + " = ?", new String[]{String.valueOf(Session.STATUS_ACTIVE)}, null, null, null);
        Session session = null;
        if (cursor.moveToFirst()) {
            Long presetId = null;
            if (!cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_PRESET_ID))) {
                presetId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_PRESET_ID));
            }
            session = new Session(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_ID)),
                    presetId,
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_START)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_END)),
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_STATUS))
            );
        }
        cursor.close();
        return session;
    }

    public Session getSessionById(long sessionId) {
        Cursor cursor = db.query(WorkoutDbHelper.TABLE_SESSION, null, WorkoutDbHelper.COL_SESSION_ID + " = ?", new String[]{String.valueOf(sessionId)}, null, null, null);
        Session session = null;
        if (cursor.moveToFirst()) {
            Long presetId = null;
            if (!cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_PRESET_ID))) {
                presetId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_PRESET_ID));
            }
            session = new Session(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_ID)),
                    presetId,
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_START)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_END)),
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_STATUS))
            );
        }
        cursor.close();
        return session;
    }

    public List<SessionSummary> getCompletedSessionsSummary() {
        return getCompletedSessionsForTimeRange(0, Long.MAX_VALUE);
    }
    
    public List<SessionSummary> getCompletedSessionsForTimeRange(long startMs, long endMs) {
        return querySummaries("s.status=1 AND CAST(s.start_time AS INTEGER)>=? AND CAST(s.start_time AS INTEGER)<?",
                new String[]{String.valueOf(startMs), String.valueOf(endMs)});
    }

    public SessionSummary getSessionSummaryById(long sessionId) {
        List<SessionSummary> rows = querySummaries("s.id=?", new String[]{String.valueOf(sessionId)});
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<SessionSummary> querySummaries(String filter, String[] args) {
        List<SessionSummary> list = new ArrayList<>();
        String query = "SELECT s." + WorkoutDbHelper.COL_SESSION_ID + ", s." + WorkoutDbHelper.COL_SESSION_START + ", s." + WorkoutDbHelper.COL_SESSION_END + ", " +
                "COUNT(DISTINCT se." + WorkoutDbHelper.COL_SESSION_EX_ID + ") as exercise_count, " +
                "SUM(CASE WHEN es." + WorkoutDbHelper.COL_SET_COMPLETED + " = 1 THEN 1 ELSE 0 END) as completed_sets, " +
                "SUM(CASE WHEN es." + WorkoutDbHelper.COL_SET_COMPLETED + " = 1 AND es." + WorkoutDbHelper.COL_SET_WEIGHT + " IS NOT NULL AND es." + WorkoutDbHelper.COL_SET_REPS + " IS NOT NULL THEN (es." + WorkoutDbHelper.COL_SET_WEIGHT + " * es." + WorkoutDbHelper.COL_SET_REPS + ") ELSE 0 END) as total_volume, p.name AS preset_name " +
                "FROM " + WorkoutDbHelper.TABLE_SESSION + " s " +
                "LEFT JOIN workout_preset p ON p.id=s.preset_id " +
                "LEFT JOIN " + WorkoutDbHelper.TABLE_SESSION_EX + " se ON s." + WorkoutDbHelper.COL_SESSION_ID + " = se." + WorkoutDbHelper.COL_SESSION_EX_SESSION_ID + " " +
                "LEFT JOIN " + WorkoutDbHelper.TABLE_SET + " es ON se." + WorkoutDbHelper.COL_SESSION_EX_ID + " = es." + WorkoutDbHelper.COL_SET_SESSION_EX_ID + " " +
                "WHERE " + filter + " GROUP BY s.id ORDER BY CAST(s.start_time AS INTEGER) DESC, s.id DESC";

        try (Cursor cursor = db.rawQuery(query, args)) {
            while (cursor.moveToNext()) {
                list.add(new SessionSummary(
                        cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_ID)),
                        cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_START)),
                        cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_END)),
                        cursor.getInt(cursor.getColumnIndexOrThrow("exercise_count")),
                        cursor.getInt(cursor.getColumnIndexOrThrow("completed_sets")),
                        cursor.getDouble(cursor.getColumnIndexOrThrow("total_volume")),
                        cursor.getString(cursor.getColumnIndexOrThrow("preset_name"))
                ));
            }
        }
        return list;
    }

    public PeriodStats getPeriodStats(long startMs, long endMs) {
        PeriodStats result = new PeriodStats();
        String[] bounds = {String.valueOf(startMs), String.valueOf(endMs)};
        // Aggregate sessions separately so joining their sets cannot multiply durations.
        // NULL excludes implausible durations from both SUM and COUNT, keeping the workout.
        try (Cursor c = db.rawQuery("SELECT COUNT(*), SUM(valid_ms), COUNT(valid_ms) FROM (" +
                "SELECT CASE WHEN elapsed BETWEEN 1 AND 9000000 THEN elapsed END AS valid_ms FROM (" +
                "SELECT CAST(end_time AS INTEGER) - CAST(start_time AS INTEGER) AS elapsed " +
                "FROM workout_session WHERE status=1 AND CAST(start_time AS INTEGER)>=? AND CAST(start_time AS INTEGER)<?))", bounds)) {
            if (c.moveToFirst()) {
                result.workouts = c.getInt(0);
                result.durationMs = c.getLong(1);
                result.timedWorkouts = c.getInt(2);
            }
        }
        try (Cursor c = db.rawQuery("SELECT COUNT(*), SUM(CASE WHEN es.reps>0 THEN es.reps ELSE 0 END), " +
                "SUM(CASE WHEN es.weight>=0 AND es.reps>0 THEN es.weight*es.reps ELSE 0 END), " +
                "SUM(CASE WHEN es.weight>=0 AND es.reps>0 THEN 1 ELSE 0 END) " +
                "FROM exercise_set es JOIN session_exercise se ON se.id=es.session_exercise_id " +
                "JOIN workout_session s ON s.id=se.session_id WHERE s.status=1 AND es.is_completed=1 " +
                "AND CAST(s.start_time AS INTEGER)>=? AND CAST(s.start_time AS INTEGER)<?", bounds)) {
            if (c.moveToFirst()) {
                result.sets = c.getInt(0);
                result.reps = c.getInt(1);
                result.volume = c.getDouble(2);
                result.volumeSets = c.getInt(3);
            }
        }
        return result;
    }

    public StatsOverview getAdvancedStatsOverview(long startOf7DaysMs, long startOfCurrentWeekMs) {
        PeriodStats all = getPeriodStats(0, Long.MAX_VALUE);
        PeriodStats recent = getPeriodStats(startOf7DaysMs, Long.MAX_VALUE);
        PeriodStats week = getPeriodStats(startOfCurrentWeekMs, Long.MAX_VALUE);
        return new StatsOverview(all.workouts, recent.workouts, all.volume,
                all.workouts == 0 ? 0 : all.volume / all.workouts, week.volume,
                all.averageSets(), all.averageDurationMs());
    }

    public List<WeeklyVolume> getWeeklyVolumesAdvanced(long[] weekStartMs, String[] weekLabels) {
        List<WeeklyVolume> weeklyVolumes = new ArrayList<>();
        for (String label : weekLabels) {
            weeklyVolumes.add(new WeeklyVolume(label, 0, 0, 0));
        }

        String query = "SELECT CAST(s.start_time AS INTEGER) as start_ms, " +
                "SUM(CASE WHEN es.is_completed = 1 AND es.weight >= 0 AND es.reps > 0 THEN (es.weight * es.reps) ELSE 0 END) as session_volume, " +
                "SUM(CASE WHEN es.is_completed = 1 AND es.weight >= 0 AND es.reps > 0 THEN 1 ELSE 0 END) AS volume_sets, " +
                "SUM(CASE WHEN es.is_completed = 1 THEN 1 ELSE 0 END) as session_sets " +
                "FROM workout_session s " +
                "LEFT JOIN session_exercise se ON s.id = se.session_id " +
                "LEFT JOIN exercise_set es ON se.id = es.session_exercise_id " +
                "WHERE s.status = " + Session.STATUS_COMPLETED + " " +
                "AND CAST(s.start_time AS INTEGER)>=? GROUP BY s.id";
                
        try (Cursor cursor = db.rawQuery(query, new String[]{String.valueOf(weekStartMs[0])})) {
            while (cursor.moveToNext()) {
                long startMs = cursor.getLong(cursor.getColumnIndexOrThrow("start_ms"));
                double volume = cursor.getDouble(cursor.getColumnIndexOrThrow("session_volume"));
                int sets = cursor.getInt(cursor.getColumnIndexOrThrow("session_sets"));

                for (int i = 0; i < weekStartMs.length; i++) {
                    long weekStart = weekStartMs[i];
                    long weekEnd = (i == weekStartMs.length - 1) ? System.currentTimeMillis() : weekStartMs[i + 1];
                    if (startMs >= weekStart && startMs < weekEnd) {
                        WeeklyVolume wv = weeklyVolumes.get(i);
                        wv.addVolume(volume);
                        wv.addWorkout();
                        wv.addSets(sets);
                        wv.addVolumeSets(cursor.getInt(cursor.getColumnIndexOrThrow("volume_sets")));
                        break;
                    }
                }
            }
        }
        return weeklyVolumes;
    }

    public List<MuscleGroupStat> getMuscleGroupStats() {
        return getMuscleGroupStats(0, Long.MAX_VALUE);
    }

    public List<MuscleGroupStat> getMuscleGroupStats(long startMs, long endMs) {
        List<MuscleGroupStat> list = new ArrayList<>();
        String query = "SELECT se.muscle_group, " +
                       "COUNT(DISTINCT s.id) as workouts, " +
                       "SUM(CASE WHEN es.is_completed = 1 THEN 1 ELSE 0 END) as sets, " +
                       "SUM(CASE WHEN es.is_completed = 1 AND es.weight >= 0 AND es.reps > 0 THEN es.weight * es.reps ELSE 0 END) as volume " +
                       "FROM workout_session s " +
                       "JOIN session_exercise se ON s.id = se.session_id " +
                       "LEFT JOIN exercise_set es ON se.id = es.session_exercise_id " +
                       "WHERE s.status = " + Session.STATUS_COMPLETED + " " +
                       "AND es.is_completed = 1 AND CAST(s.start_time AS INTEGER)>=? AND CAST(s.start_time AS INTEGER)<? " +
                       "GROUP BY se.muscle_group " +
                       "ORDER BY sets DESC, se.muscle_group ASC";
        Cursor c = db.rawQuery(query, new String[]{String.valueOf(startMs), String.valueOf(endMs)});
        double totalSets = 0;
        while(c.moveToNext()) {
            String mg = c.getString(0);
            if(mg == null || mg.isEmpty()) mg = "Unbekannt";
            MuscleGroupStat stat = new MuscleGroupStat(mg, c.getInt(1), c.getInt(2), c.getDouble(3));
            totalSets += stat.getSets();
            list.add(stat);
        }
        c.close();
        
        for (MuscleGroupStat stat : list) {
            if (totalSets > 0) {
                stat.setSetPercentage((stat.getSets() / totalSets) * 100);
            } else {
                stat.setSetPercentage(0);
            }
        }
        return list;
    }

    public List<TrainedExercise> getTrainedExercisesAdvanced() {
        List<TrainedExercise> list = new ArrayList<>();
        String q = "SELECT se.exercise_id, COALESCE(e.name,se.name) FROM session_exercise se " +
                   "JOIN workout_session s ON se.session_id=s.id LEFT JOIN exercise e ON e.id=se.exercise_id " +
                   "WHERE s.status=1 AND EXISTS (SELECT 1 FROM exercise_set es WHERE es.session_exercise_id=se.id AND es.is_completed=1) " +
                   "GROUP BY se.exercise_id, COALESCE(e.name,se.name) ORDER BY COALESCE(e.name,se.name) COLLATE NOCASE ASC";
        Cursor c = db.rawQuery(q, null);
        while(c.moveToNext()) {
            Long id = c.isNull(0) ? null : c.getLong(0);
            list.add(new TrainedExercise(id, c.getString(1)));
        }
        c.close();
        return list;
    }

    public List<ExerciseProgressEntry> getExerciseProgressAdvanced(Long exerciseId, String exerciseName) {
        List<ExerciseProgressEntry> entries = new ArrayList<>();
        
        String where = (exerciseId != null) ? 
            "(se.exercise_id = ? OR (se.exercise_id IS NULL AND se.name = ?))" : 
            "se.exercise_id IS NULL AND se.name = ?";
            
        String[] args = (exerciseId != null) ? 
            new String[]{String.valueOf(exerciseId), exerciseName} : 
            new String[]{exerciseName};
        
        String query = "SELECT s.id, s.start_time, se.id as se_id " +
                       "FROM " + WorkoutDbHelper.TABLE_SESSION + " s " +
                       "JOIN " + WorkoutDbHelper.TABLE_SESSION_EX + " se ON s.id = se.session_id " +
                       "WHERE s.status = " + Session.STATUS_COMPLETED + " AND " + where + " " +
                       "ORDER BY CAST(s.start_time AS INTEGER) DESC";
                       
        Cursor c = db.rawQuery(query, args);
        while(c.moveToNext()) {
            long sessionId = c.getLong(0);
            long startTimeMs = TimeUtils.parseTimeMs(c.getString(1));
            long seId = c.getLong(2);
            
            List<WorkoutSet> sets = getSetsForSessionExercise(seId);
            List<WorkoutSet> completedSets = new ArrayList<>();
            double totalWeight = 0;
            int validWeightCount = 0;
            
            for(WorkoutSet ws : sets) {
                if(ws.isCompleted()) {
                    completedSets.add(ws);
                    if(ws.getWeight() != null) {
                        totalWeight += ws.getWeight();
                        validWeightCount++;
                    }
                }
            }
            
            if(!completedSets.isEmpty()) {
                double avgWeight = validWeightCount > 0 ? totalWeight / validWeightCount : 0;
                entries.add(new ExerciseProgressEntry(sessionId, startTimeMs, avgWeight, completedSets));
            }
        }
        c.close();
        java.util.LinkedHashMap<Long, ExerciseProgressEntry> bySession = new java.util.LinkedHashMap<>();
        for (ExerciseProgressEntry entry : entries) {
            ExerciseProgressEntry existing = bySession.get(entry.getSessionId());
            if (existing == null) bySession.put(entry.getSessionId(), entry);
            else existing.getCompletedSets().addAll(entry.getCompletedSets());
        }
        return new ArrayList<>(bySession.values());
    }

    public long startSession(Long presetId, String startTime) {
        return writeAtomically(() -> {
            // Abort if an active session exists
            if (getActiveSession() != null) {
                return -1;
            }

            ContentValues cv = new ContentValues();
            cv.put(WorkoutDbHelper.COL_SESSION_PRESET_ID, presetId);
            cv.put(WorkoutDbHelper.COL_SESSION_START, startTime);
            cv.put(WorkoutDbHelper.COL_SESSION_STATUS, Session.STATUS_ACTIVE);
            long sessionId = db.insertOrThrow(WorkoutDbHelper.TABLE_SESSION, null, cv);
            if (sessionId <= 0) return -1;

            if (presetId != null) {
                List<PresetExercise> presetExercises = getExercisesForPreset(presetId);
                int order = 0;
                for (PresetExercise pe : presetExercises) {
                    ContentValues secv = new ContentValues();
                    secv.put(WorkoutDbHelper.COL_SESSION_EX_SESSION_ID, sessionId);
                    secv.put(WorkoutDbHelper.COL_SESSION_EX_EXERCISE_ID, pe.getExerciseId());
                    secv.put(WorkoutDbHelper.COL_SESSION_EX_NAME, pe.getName());
                    secv.put(WorkoutDbHelper.COL_SESSION_EX_MUSCLE, pe.getMuscleGroup());
                    secv.put(WorkoutDbHelper.COL_SESSION_EX_ORDER, order++);
                    if (db.insertOrThrow(WorkoutDbHelper.TABLE_SESSION_EX, null, secv) <= 0) return -1;
                }
            }
            return sessionId;
        });
    }

    public int completeSession(long sessionId, String endTime) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_SESSION_END, endTime);
        cv.put(WorkoutDbHelper.COL_SESSION_STATUS, Session.STATUS_COMPLETED);
        return db.update(WorkoutDbHelper.TABLE_SESSION, cv, "id=? AND status=?",
                new String[]{String.valueOf(sessionId), String.valueOf(Session.STATUS_ACTIVE)});
    }

    // ================= SESSION EXERCISES =================

    public boolean deleteSessionExercise(long sessionExerciseId) {
        // ON DELETE CASCADE removes the sets in the same transaction.
        return removeExerciseRow(WorkoutDbHelper.TABLE_SESSION_EX, "session_id", sessionExerciseId);
    }

    public boolean saveSessionOrder(long sessionId, List<SessionExercise> exercises) {
        boolean saved = writeAtomically(() -> {
            for (int i = 0; i < exercises.size(); i++) {
                SessionExercise exercise = exercises.get(i);
                if (exercise.getOrderIndex() == i) continue;
                ContentValues values = new ContentValues();
                values.put("order_index", i);
                String[] args = {String.valueOf(exercise.getId()), String.valueOf(sessionId)};
                if (db.update(WorkoutDbHelper.TABLE_SESSION_EX, values,
                        "id=? AND session_id=?", args) != 1) return -1;
            }
            return 1;
        }) == 1;
        if (saved) {
            for (int i = 0; i < exercises.size(); i++) exercises.get(i).setOrderIndex(i);
        }
        return saved;
    }

    public long insertSessionExercise(SessionExercise se) {
        return appendSessionExercise(se.getSessionId(), se.getExerciseId(), se.getName(), se.getMuscleGroup());
    }

    public long appendSessionExercise(long sessionId, Long exerciseId, String name, String muscle) {
        return writeAtomically(() -> {
            ContentValues cv = new ContentValues();
            cv.put(WorkoutDbHelper.COL_SESSION_EX_SESSION_ID, sessionId);
            cv.put(WorkoutDbHelper.COL_SESSION_EX_EXERCISE_ID, exerciseId);
            cv.put(WorkoutDbHelper.COL_SESSION_EX_NAME, name);
            cv.put(WorkoutDbHelper.COL_SESSION_EX_MUSCLE, muscle);
            cv.put(WorkoutDbHelper.COL_SESSION_EX_ORDER,
                    normalizeOrder(WorkoutDbHelper.TABLE_SESSION_EX, "session_id", sessionId));
            return db.insertOrThrow(WorkoutDbHelper.TABLE_SESSION_EX, null, cv);
        });
    }
    
    public List<SessionExercise> getExercisesForSession(long sessionId) {
        List<SessionExercise> list = new ArrayList<>();
        Cursor cursor = db.query(WorkoutDbHelper.TABLE_SESSION_EX, null, WorkoutDbHelper.COL_SESSION_EX_SESSION_ID + " = ?", new String[]{String.valueOf(sessionId)}, null, null, WorkoutDbHelper.COL_SESSION_EX_ORDER + ", id");
        while (cursor.moveToNext()) {
            Long exerciseId = null;
            if (!cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_EX_EXERCISE_ID))) {
                exerciseId = cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_EX_EXERCISE_ID));
            }
            list.add(new SessionExercise(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_EX_ID)),
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_EX_SESSION_ID)),
                    exerciseId,
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_EX_NAME)),
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_EX_MUSCLE)),
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SESSION_EX_ORDER))
            ));
        }
        cursor.close();
        return list;
    }

    public List<WorkoutSet> getSetsForSessionExercise(long sessionExerciseId) {
        List<WorkoutSet> list = new ArrayList<>();
        Cursor cursor = db.query(WorkoutDbHelper.TABLE_SET, null, WorkoutDbHelper.COL_SET_SESSION_EX_ID + " = ?", new String[]{String.valueOf(sessionExerciseId)}, null, null, WorkoutDbHelper.COL_SET_NUMBER + " ASC");
        while (cursor.moveToNext()) {
            Integer reps = null;
            if (!cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_REPS))) {
                reps = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_REPS));
            }
            Double weight = null;
            if (!cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_WEIGHT))) {
                weight = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_WEIGHT));
            }
            list.add(new WorkoutSet(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_ID)),
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_SESSION_EX_ID)),
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_NUMBER)),
                    reps,
                    weight,
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_COMPLETED)) == 1,
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_NOTE))
            ));
        }
        cursor.close();
        return list;
    }

    // ================= PROGRESS & STATS =================

    public List<String> getTrainedExerciseNames() {
        List<String> names = new ArrayList<>();
        String query = "SELECT DISTINCT se.name FROM " + WorkoutDbHelper.TABLE_SESSION_EX + " se " +
                       "JOIN " + WorkoutDbHelper.TABLE_SESSION + " s ON se.session_id = s.id " +
                       "WHERE s.status = " + Session.STATUS_COMPLETED + " " +
                       "ORDER BY se.name COLLATE NOCASE ASC";
        Cursor c = db.rawQuery(query, null);
        while(c.moveToNext()) {
            names.add(c.getString(0));
        }
        c.close();
        return names;
    }

    public List<ExerciseProgressEntry> getExerciseProgress(String exerciseName) {
        List<ExerciseProgressEntry> entries = new ArrayList<>();
        
        String query = "SELECT s.id, s.start_time, se.id as se_id " +
                       "FROM " + WorkoutDbHelper.TABLE_SESSION + " s " +
                       "JOIN " + WorkoutDbHelper.TABLE_SESSION_EX + " se ON s.id = se.session_id " +
                       "WHERE s.status = " + Session.STATUS_COMPLETED + " AND se.name = ? " +
                       "ORDER BY CAST(s.start_time AS INTEGER) DESC";
                       
        Cursor c = db.rawQuery(query, new String[]{exerciseName});
        while(c.moveToNext()) {
            long sessionId = c.getLong(0);
            long startTimeMs = TimeUtils.parseTimeMs(c.getString(1));
            long seId = c.getLong(2);
            
            List<WorkoutSet> sets = getSetsForSessionExercise(seId);
            List<WorkoutSet> completedSets = new ArrayList<>();
            double totalWeight = 0;
            int validWeightCount = 0;
            
            for(WorkoutSet ws : sets) {
                if(ws.isCompleted()) {
                    completedSets.add(ws);
                    if(ws.getWeight() != null) {
                        totalWeight += ws.getWeight();
                        validWeightCount++;
                    }
                }
            }
            
            if(!completedSets.isEmpty()) {
                double avgWeight = validWeightCount > 0 ? totalWeight / validWeightCount : 0;
                entries.add(new ExerciseProgressEntry(sessionId, startTimeMs, avgWeight, completedSets));
            }
        }
        c.close();
        return entries;
    }

    // ================= EXERCISE SETS =================

    /** Seed an untouched exercise once. History notes and completion flags belong to the old workout. */
    public boolean copyPreviousSets(long exerciseId, List<WorkoutSet> previous) {
        return writeAtomically(() -> {
            if (!getSetsForSessionExercise(exerciseId).isEmpty()) return -1;
            int number = 1;
            for (WorkoutSet source : previous) {
                WorkoutSet draft = new WorkoutSet(exerciseId, number++, source.getReps(), source.getWeight(), false);
                if (insertWorkoutSet(draft) < 0) return -1;
            }
            return 1;
        }) == 1;
    }

    public boolean deleteWorkoutSet(long setId) {
        return writeAtomically(() -> {
            String[] args = {String.valueOf(setId)};
            long exerciseId;
            try (Cursor c = db.rawQuery("SELECT session_exercise_id FROM exercise_set WHERE id=?", args)) {
                if (!c.moveToFirst()) return -1;
                exerciseId = c.getLong(0);
            }
            if (db.delete(WorkoutDbHelper.TABLE_SET, "id=?", args) != 1) return -1;
            int number = 1;
            for (WorkoutSet remaining : getSetsForSessionExercise(exerciseId)) {
                if (remaining.getSetNumber() != number) {
                    ContentValues values = new ContentValues();
                    values.put("set_number", number);
                    if (db.update(WorkoutDbHelper.TABLE_SET, values, "id=?",
                            new String[]{String.valueOf(remaining.getId())}) != 1) return -1;
                }
                number++;
            }
            return 1;
        }) == 1;
    }

    public int countCompletedSets(long sessionId) {
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM exercise_set s " +
                "JOIN session_exercise se ON se.id=s.session_exercise_id " +
                "WHERE se.session_id=? AND s.is_completed=1", new String[]{String.valueOf(sessionId)})) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    public List<WorkoutSet> getPreviousSetsForExercise(Long exerciseId, String name) {
        List<WorkoutSet> list = new ArrayList<>();
        
        // Find the most recent completed session that contains this exercise
        String subQuery = "SELECT sess.id FROM " + WorkoutDbHelper.TABLE_SESSION + " sess " +
                          "JOIN " + WorkoutDbHelper.TABLE_SESSION_EX + " se ON sess.id = se.session_id " +
                          "JOIN exercise_set prior ON prior.session_exercise_id=se.id AND prior.is_completed=1 " +
                          "WHERE sess.status = " + Session.STATUS_COMPLETED + " AND ";
        
        String[] args;
        if (exerciseId != null) {
            subQuery += "se.exercise_id = ?";
            args = new String[]{String.valueOf(exerciseId), String.valueOf(exerciseId)};
        } else {
            subQuery += "se.name = ?";
            args = new String[]{name, name};
        }

        subQuery += " ORDER BY CAST(sess.start_time AS INTEGER) DESC, sess.id DESC LIMIT 1";
        String query = "SELECT s.* FROM " + WorkoutDbHelper.TABLE_SET + " s " +
                       "JOIN " + WorkoutDbHelper.TABLE_SESSION_EX + " se ON s.session_exercise_id = se.id " +
                       "WHERE s.is_completed = 1 AND se.session_id = (" + subQuery + ") AND ";
        
        if (exerciseId != null) {
            query += "se.exercise_id = ? ORDER BY se.order_index, se.id, s.set_number, s.id";
        } else {
            query += "se.name = ? ORDER BY se.order_index, se.id, s.set_number, s.id";
        }

        Cursor cursor = db.rawQuery(query, args);
        while (cursor.moveToNext()) {
            Integer reps = null;
            if (!cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_REPS))) {
                reps = cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_REPS));
            }
            Double weight = null;
            if (!cursor.isNull(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_WEIGHT))) {
                weight = cursor.getDouble(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_WEIGHT));
            }
            list.add(new WorkoutSet(
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_ID)),
                    cursor.getLong(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_SESSION_EX_ID)),
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_NUMBER)),
                    reps,
                    weight,
                    cursor.getInt(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_COMPLETED)) == 1,
                    cursor.getString(cursor.getColumnIndexOrThrow(WorkoutDbHelper.COL_SET_NOTE))
            ));
        }
        cursor.close();
        return list;
    }

    public long insertWorkoutSet(WorkoutSet set) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_SET_NOTE, set.getNote());
        cv.put(WorkoutDbHelper.COL_SET_SESSION_EX_ID, set.getSessionExerciseId());
        cv.put(WorkoutDbHelper.COL_SET_NUMBER, set.getSetNumber());
        cv.put(WorkoutDbHelper.COL_SET_REPS, set.getReps());
        cv.put(WorkoutDbHelper.COL_SET_WEIGHT, set.getWeight());
        cv.put(WorkoutDbHelper.COL_SET_COMPLETED, set.isCompleted() ? 1 : 0);
        return db.insert(WorkoutDbHelper.TABLE_SET, null, cv);
    }

    public int updateWorkoutSetNote(long setId, String note) {
        ContentValues cv = new ContentValues();
        cv.put(WorkoutDbHelper.COL_SET_NOTE, note);
        return db.update(WorkoutDbHelper.TABLE_SET, cv, "id = ?", new String[]{String.valueOf(setId)});
    }

    public int updateWorkoutSet(WorkoutSet set) {
        ContentValues cv = new ContentValues();
        // A queued input edit must not undo renumbering after a deletion.
        cv.put(WorkoutDbHelper.COL_SET_REPS, set.getReps());
        cv.put(WorkoutDbHelper.COL_SET_WEIGHT, set.getWeight());
        cv.put(WorkoutDbHelper.COL_SET_COMPLETED, set.isCompleted() ? 1 : 0);
        return db.update(WorkoutDbHelper.TABLE_SET, cv, WorkoutDbHelper.COL_SET_ID + " = ?", new String[]{String.valueOf(set.getId())});
    }

    public void close() {
        if (db != null && db.isOpen()) {
            db.close();
        }
        if (dbHelper != null) {
            dbHelper.close();
        }
    }
    
    // For counting items in Backup
    public int getWorkoutCount() {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + WorkoutDbHelper.TABLE_SESSION + " WHERE status = " + Session.STATUS_COMPLETED, null);
        int count = 0;
        if(c.moveToFirst()) count = c.getInt(0);
        c.close();
        return count;
    }
    
    public int getExerciseCount() {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + WorkoutDbHelper.TABLE_EXERCISE, null);
        int count = 0;
        if(c.moveToFirst()) count = c.getInt(0);
        c.close();
        return count;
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
        return writeAtomically(() -> {
            long exerciseId = insertExercise(new Exercise(name, muscle));
            if (exerciseId <= 0) return -1;
            return appendPresetRow(dayId, exerciseId);
        });
    }

    public int deletePlanExercise(long exerciseId) {
        return deletePresetExercise(exerciseId) ? 1 : 0;
    }
    
    public long insertSession(Session session) {
        return startSession(session.getPresetId(), session.getStartTime());
    }
}
