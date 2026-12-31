package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.model.*;

import java.util.ArrayList;
import java.util.List;

/** Workout lifecycle, exercise snapshots and session history. */
public final class SessionRepository {
    private final SQLiteDatabase db;
    private final DatabaseWrites writes;
    private final PresetRepository presetRepository;

    SessionRepository(SQLiteDatabase db, DatabaseWrites writes, PresetRepository presetRepository) {
        this.db = db;
        this.writes = writes;
        this.presetRepository = presetRepository;
    }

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

    public long startSession(Long presetId, String startTime) {
        return writes.run(() -> {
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
                List<PresetExercise> presetExercises = presetRepository.getExercisesForPreset(presetId);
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
        return writes.removeExerciseRow(WorkoutDbHelper.TABLE_SESSION_EX, "session_id", sessionExerciseId);
    }

    public boolean saveSessionOrder(long sessionId, List<SessionExercise> exercises) {
        boolean saved = writes.run(() -> {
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
        return writes.run(() -> {
            ContentValues cv = new ContentValues();
            cv.put(WorkoutDbHelper.COL_SESSION_EX_SESSION_ID, sessionId);
            cv.put(WorkoutDbHelper.COL_SESSION_EX_EXERCISE_ID, exerciseId);
            cv.put(WorkoutDbHelper.COL_SESSION_EX_NAME, name);
            cv.put(WorkoutDbHelper.COL_SESSION_EX_MUSCLE, muscle);
            cv.put(WorkoutDbHelper.COL_SESSION_EX_ORDER,
                    writes.normalizeOrder(WorkoutDbHelper.TABLE_SESSION_EX, "session_id", sessionId));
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

    public int getWorkoutCount() {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + WorkoutDbHelper.TABLE_SESSION + " WHERE status = " + Session.STATUS_COMPLETED, null);
        int count = 0;
        if(c.moveToFirst()) count = c.getInt(0);
        c.close();
        return count;
    }

    public long insertSession(Session session) {
        return startSession(session.getPresetId(), session.getStartTime());
    }
}
