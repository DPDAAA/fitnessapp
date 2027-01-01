package com.example.fitnessapp.storage;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import java.util.UUID;

/** The API versions a whole workout. Track nested edits in the same transaction as the edit. */
final class WorkoutSyncSchema {
    private WorkoutSyncSchema() {}

    static void install(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE workout_session ADD COLUMN sync_id TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE workout_session ADD COLUMN local_revision INTEGER NOT NULL DEFAULT 1");
        db.execSQL("ALTER TABLE workout_session ADD COLUMN synced_revision INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE workout_session ADD COLUMN server_version INTEGER NOT NULL DEFAULT 0");

        try (Cursor rows = db.rawQuery("SELECT id FROM workout_session", null);
             SQLiteStatement update = db.compileStatement("UPDATE workout_session SET sync_id=? WHERE id=?")) {
            while (rows.moveToNext()) {
                update.bindString(1, UUID.randomUUID().toString());
                update.bindLong(2, rows.getLong(0));
                update.executeUpdateDelete();
            }
        }
        db.execSQL("CREATE UNIQUE INDEX workout_sync_id ON workout_session(sync_id)");
        db.execSQL("CREATE TRIGGER require_workout_id BEFORE INSERT ON workout_session "
                + "WHEN length(NEW.sync_id) != 36 BEGIN SELECT RAISE(ABORT, 'Missing workout UUID'); END");
        db.execSQL("CREATE TRIGGER immutable_workout_id BEFORE UPDATE OF sync_id ON workout_session "
                + "WHEN NEW.sync_id IS NOT OLD.sync_id BEGIN SELECT RAISE(ABORT, 'Immutable workout UUID'); END");

        // A restore can recreate the same UUID and revision with different training data.
        db.execSQL("CREATE TABLE sync_context(id INTEGER PRIMARY KEY CHECK(id=1), generation INTEGER NOT NULL)");
        db.execSQL("INSERT INTO sync_context VALUES(1,0)");
        db.execSQL("CREATE TABLE deleted_workout(sync_id TEXT PRIMARY KEY NOT NULL, server_version INTEGER NOT NULL)");
        db.execSQL("CREATE TRIGGER workout_removed AFTER DELETE ON workout_session WHEN OLD.server_version > 0 "
                + "BEGIN INSERT INTO deleted_workout VALUES(OLD.sync_id, OLD.server_version); END");

        track(db, "workout_session", "id", "id", "preset_id", "start_time", "end_time", "status");
        track(db, "workout_preset", "preset_id", "id", "name");
        track(db, "session_exercise", "id", "session_id", "session_id", "name", "muscle_group", "order_index");
        track(db, "exercise_set", "id", "session_exercise_id",
                "session_exercise_id", "set_number", "reps", "weight", "is_completed", "note");
    }

    private static void track(SQLiteDatabase db, String table, String column, String parent, String... fields) {
        String oldId = "OLD." + parent;
        String newId = "NEW." + parent;
        if ("exercise_set".equals(table)) {
            String lookup = "(SELECT session_id FROM session_exercise WHERE id=";
            oldId = lookup + oldId + ")";
            newId = lookup + newId + ")";
        }
        String bump = " BEGIN UPDATE workout_session SET local_revision=local_revision+1 WHERE " + column;
        if ("session_exercise".equals(table) || "exercise_set".equals(table)) {
            db.execSQL("CREATE TRIGGER " + table + "_added AFTER INSERT ON " + table + bump + "=" + newId + "; END");
            db.execSQL("CREATE TRIGGER " + table + "_removed AFTER DELETE ON " + table + bump + "=" + oldId + "; END");
        }
        // SQLite's IS NOT handles nullable weights, repetitions and preset references.
        StringBuilder changed = new StringBuilder();
        for (String field : fields) {
            if (changed.length() > 0) changed.append(" OR ");
            changed.append("OLD.").append(field).append(" IS NOT NEW.").append(field);
        }
        db.execSQL("CREATE TRIGGER " + table + "_edited AFTER UPDATE ON " + table + " WHEN " + changed
                + bump + " IN (" + oldId + "," + newId + "); END");
    }
}
