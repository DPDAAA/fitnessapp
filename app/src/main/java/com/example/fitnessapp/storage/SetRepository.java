package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.model.*;

import java.util.ArrayList;
import java.util.List;

/** Sets, notes and previous values for the active workout. */
public final class SetRepository {
    private final SQLiteDatabase db;
    private final DatabaseWrites writes;

    SetRepository(SQLiteDatabase db, DatabaseWrites writes) {
        this.db = db;
        this.writes = writes;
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

    /** Seed an untouched exercise once. History notes and completion flags belong to the old workout. */
    public boolean copyPreviousSets(long exerciseId, List<WorkoutSet> previous) {
        return writes.run(() -> {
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
        return writes.run(() -> {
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
}
