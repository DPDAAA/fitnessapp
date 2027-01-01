package com.example.fitnessapp.storage;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.storage.WorkoutSyncRepository.Change;
import com.example.fitnessapp.storage.WorkoutSyncRepository.Operation;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.UUID;

/** A comparison is valid only for this account, restore generation and pair of revisions. */
public final class WorkoutConflict {
    public enum Choice { DEVICE, SERVER }

    private final Change change;
    private final JSONObject device;
    private final JSONObject server;
    private final long version;

    WorkoutConflict(Change change, JSONObject payload, JSONObject current) throws JSONException, IOException {
        this.change = change;
        device = payload;
        server = current == null ? null : current.getJSONObject("workout");
        version = current == null ? 0 : current.getLong("version");
        if (server != null && (!change.workoutId.toString().equals(server.getString("id"))
                || version <= change.serverVersion)) throw new IOException("Unexpected conflict response");
    }

    public boolean active(Context context) {
        return change.profile.equals(WorkoutProfiles.current(context));
    }

    public JSONObject snapshot(Choice side) throws JSONException {
        JSONObject data = side == Choice.DEVICE ? device : server;
        return data == null ? null : new JSONObject(data.toString());
    }

    boolean canResolve() {
        return server == null || !server.isNull("endedAtMs");
    }

    boolean identical() throws JSONException {
        return device != null && server != null && WorkoutPayload.sameContent(device, server);
    }

    private boolean unchanged(SQLiteDatabase db) {
        if (DatabaseUtils.longForQuery(db, "SELECT generation FROM sync_context", null) != change.generation) return false;
        String id = change.workoutId.toString();
        String base = Long.toString(change.serverVersion);
        if (change.operation == Operation.DELETE) {
            return DatabaseUtils.queryNumEntries(db, "deleted_workout", "sync_id=? AND server_version=?",
                    new String[]{id, base}) == 1;
        }
        return DatabaseUtils.queryNumEntries(db, "workout_session",
                "sync_id=? AND server_version=? AND id=? AND local_revision=? AND local_revision>synced_revision AND status=1",
                new String[]{id, base, change.sessionId.toString(), Long.toString(change.revision)}) == 1;
    }

    public boolean resolve(Context context, Choice choice) throws JSONException {
        if (!active(context) || !canResolve()) return false;
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context, change.profile)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            db.beginTransaction();
            try {
                if (!active(context) || !unchanged(db)) return false;
                String id = change.workoutId.toString();
                if (identical()) {
                    // A lost response or a restored backup can already match a later server version.
                    db.execSQL("UPDATE workout_session SET server_version=?,synced_revision=local_revision WHERE sync_id=?",
                            new Object[]{version, id});
                } else if (server == null) {
                    if (choice == Choice.DEVICE) recreate(db, id);
                    db.execSQL("UPDATE workout_session SET server_version=0 WHERE sync_id=?", new Object[]{id});
                    db.delete("workout_session", "sync_id=?", new String[]{id});
                } else if (choice == Choice.DEVICE) {
                    // Keep the edit pending. The next PUT/DELETE must still match the displayed version.
                    String table = change.operation == Operation.DELETE ? "deleted_workout" : "workout_session";
                    db.execSQL("UPDATE " + table + " SET server_version=? WHERE sync_id=?", new Object[]{version, id});
                } else {
                    db.delete("deleted_workout", "sync_id=?", new String[]{id});
                    WorkoutPayload.save(db, change.workoutId, server, version, change.sessionId);
                }
                db.setTransactionSuccessful();
                return true;
            } finally {
                db.endTransaction();
            }
        }
    }

    private void recreate(SQLiteDatabase db, String oldId) {
        // Deleted UUIDs remain reserved on the server. Move the original exercise rows with their sets.
        String fresh = UUID.randomUUID().toString();
        db.execSQL("INSERT INTO workout_session(sync_id,preset_id,preset_snapshot,start_time,end_time,status) "
                + "SELECT ?,preset_id,preset_snapshot,start_time,end_time,status FROM workout_session WHERE sync_id=?",
                new Object[]{fresh, oldId});
        db.execSQL("UPDATE session_exercise SET session_id=(SELECT id FROM workout_session WHERE sync_id=?) "
                + "WHERE session_id=?", new Object[]{fresh, change.sessionId});
    }
}
