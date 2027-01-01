package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/** A full API snapshot. Array positions carry exercise and set order across devices. */
final class WorkoutPayload {
    private WorkoutPayload() {}

    // PostgreSQL may reorder keys, normalize numbers and return explicit nulls for omitted fields.
    static boolean sameContent(Object a, Object b) throws JSONException {
        if (a == null || a == JSONObject.NULL) return b == null || b == JSONObject.NULL;
        if (a instanceof Number && b instanceof Number) {
            return new java.math.BigDecimal(a.toString()).compareTo(new java.math.BigDecimal(b.toString())) == 0;
        }
        if (a instanceof JSONObject && b instanceof JSONObject) {
            JSONObject left = (JSONObject) a;
            JSONObject right = (JSONObject) b;
            java.util.Iterator<String> keys = left.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!sameContent(left.get(key), right.opt(key))) return false;
            }
            keys = right.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!left.has(key) && !right.isNull(key)) return false;
            }
            return true;
        }
        if (a instanceof JSONArray && b instanceof JSONArray) {
            JSONArray left = (JSONArray) a;
            JSONArray right = (JSONArray) b;
            if (left.length() != right.length()) return false;
            for (int i = 0; i < left.length(); i++) {
                if (!sameContent(left.get(i), right.get(i))) return false;
            }
            return true;
        }
        return a.equals(b);
    }

    static JSONObject read(SQLiteDatabase db, WorkoutSyncRepository.Change change) throws JSONException {
        try (Cursor session = db.rawQuery("SELECT start_time,end_time,COALESCE(p.name,s.preset_snapshot) "
                + "FROM workout_session s LEFT JOIN workout_preset p ON s.preset_id=p.id "
                + "WHERE sync_id=? AND local_revision=? AND server_version=? AND status=1 AND end_time IS NOT NULL",
                new String[]{change.workoutId.toString(), Long.toString(change.revision), Long.toString(change.serverVersion)})) {
            if (!session.moveToFirst()) return null;
            JSONArray exercises = new JSONArray();
            try (Cursor rows = db.rawQuery("SELECT id,name,muscle_group FROM session_exercise "
                    + "WHERE session_id=? ORDER BY order_index,id", new String[]{change.sessionId.toString()})) {
                while (rows.moveToNext()) {
                    exercises.put(new JSONObject().put("name", rows.getString(1)).put("muscleGroup", rows.getString(2))
                            .put("sets", sets(db, rows.getString(0))));
                }
            }
            return new JSONObject().put("id", change.workoutId.toString()).put("startedAtMs", session.getLong(0))
                    .put("endedAtMs", session.getLong(1)).put("presetName", session.getString(2))
                    .put("exercises", exercises);
        }
    }

    private static JSONArray sets(SQLiteDatabase db, String exercise) throws JSONException {
        JSONArray result = new JSONArray();
        try (Cursor rows = db.rawQuery("SELECT reps,weight,is_completed,note FROM exercise_set "
                + "WHERE session_exercise_id=? ORDER BY set_number,id", new String[]{exercise})) {
            while (rows.moveToNext()) {
                result.put(new JSONObject().put("reps", rows.isNull(0) ? null : rows.getInt(0))
                        .put("weightKg", rows.isNull(1) ? null : rows.getDouble(1))
                        .put("completed", rows.getInt(2) != 0).put("note", rows.getString(3)));
            }
        }
        return result;
    }

    static void save(SQLiteDatabase db, UUID id, JSONObject data, long version, Long existing) throws JSONException {
        ContentValues session = new ContentValues();
        session.put("start_time", data.getLong("startedAtMs"));
        session.put("end_time", data.getLong("endedAtMs"));
        session.put("status", 1);
        session.put("server_version", version);
        session.putNull("preset_id");
        if (!data.isNull("presetName")) session.put("preset_snapshot", data.getString("presetName"));
        else session.putNull("preset_snapshot");
        long localId;
        if (existing == null) {
            session.put("sync_id", id.toString());
            localId = db.insertOrThrow("workout_session", null, session);
        } else {
            localId = existing;
            String[] args = {existing.toString()};
            db.update("workout_session", session, "id=?", args);
            db.delete("session_exercise", "session_id=?", args);
        }
        JSONArray exercises = data.getJSONArray("exercises");
        for (int i = 0; i < exercises.length(); i++) {
            JSONObject item = exercises.getJSONObject(i);
            ContentValues exercise = new ContentValues();
            exercise.put("session_id", localId);
            exercise.put("name", item.getString("name"));
            exercise.put("muscle_group", item.getString("muscleGroup"));
            exercise.put("order_index", i);
            long exerciseId = db.insertOrThrow("session_exercise", null, exercise);
            JSONArray sets = item.getJSONArray("sets");
            for (int k = 0; k < sets.length(); k++) {
                JSONObject entry = sets.getJSONObject(k);
                ContentValues set = new ContentValues();
                set.put("session_exercise_id", exerciseId);
                set.put("set_number", k + 1);
                if (!entry.isNull("reps")) set.put("reps", entry.getInt("reps"));
                if (!entry.isNull("weightKg")) set.put("weight", entry.getDouble("weightKg"));
                set.put("is_completed", entry.getBoolean("completed"));
                set.put("note", entry.isNull("note") ? "" : entry.getString("note"));
                db.insertOrThrow("exercise_set", null, set);
            }
        }
        // Triggers have now counted every nested row. A download must never echo back as an edit.
        db.execSQL("UPDATE workout_session SET synced_revision=local_revision WHERE id=?", new Object[]{localId});
    }
}
