package com.example.fitnessapp.storage;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.storage.WorkoutSyncRepository.Change;
import com.example.fitnessapp.storage.WorkoutSyncRepository.Operation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** One authenticated pass. Never keep a database transaction open during HTTP. */
public final class WorkoutExchange {
    public enum Upload { ACCEPTED, CONFLICT, INVALID }

    public interface Api {
        JSONArray list(int offset) throws IOException, JSONException;
        JSONObject get(UUID id) throws IOException, JSONException; // null only for 404
        Upload send(Change change, JSONObject payload) throws IOException, JSONException;
    }

    private final Context context;
    private final String profile;
    private final BooleanSupplier stopped;
    private final Api api;
    public boolean changed;
    public boolean pending;
    public WorkoutConflict conflict;

    public WorkoutExchange(Context context, UUID verifiedUser, Api api, BooleanSupplier stopped) {
        this.context = context;
        this.profile = WorkoutProfiles.databaseFor(verifiedUser);
        this.api = api;
        this.stopped = stopped;
    }

    private void check(SQLiteDatabase db, long expected) throws IOException {
        if (stopped.getAsBoolean() || !profile.equals(WorkoutProfiles.current(context))
                || generation(db) != expected) throw new IOException("Sync interrupted");
    }

    private static long generation(SQLiteDatabase db) {
        return DatabaseUtils.longForQuery(db, "SELECT generation FROM sync_context", null);
    }

    public boolean run() throws IOException, JSONException {
        if (!profile.equals(WorkoutProfiles.current(context))) throw new IOException("Inactive profile");
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context, profile)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            long epoch = generation(db);
            WorkoutSyncRepository queue = new WorkoutSyncRepository(db, context, profile);
            boolean clean = true;
            for (Change change : queue.pending(Integer.MAX_VALUE)) {
                JSONObject payload = null;
                if (change.operation != Operation.DELETE) {
                    db.beginTransaction();
                    try {
                        check(db, epoch);
                        payload = WorkoutPayload.read(db, change);
                        db.setTransactionSuccessful();
                    } finally {
                        db.endTransaction();
                    }
                    if (payload == null) continue;
                }
                check(db, epoch);
                Upload result = api.send(change, payload);
                if (result == Upload.INVALID) {
                    clean = false;
                    continue;
                }
                if (result == Upload.CONFLICT) {
                    check(db, epoch);
                    JSONObject current = api.get(change.workoutId);
                    check(db, epoch);
                    if (current == null && change.operation == Operation.DELETE) {
                        queue.acknowledgeDelete(change);
                        continue;
                    }
                    WorkoutConflict candidate = new WorkoutConflict(change, payload, current);
                    if (candidate.identical()) {
                        candidate.resolve(context, WorkoutConflict.Choice.SERVER);
                    } else {
                        if (conflict == null && candidate.canResolve()) conflict = candidate;
                        clean = false;
                    }
                    continue;
                }
                if (change.operation == Operation.DELETE) queue.acknowledgeDelete(change);
                else queue.acknowledgeWrite(change, change.serverVersion + 1);
            }
            pull(db, epoch);
            check(db, epoch);
            pending = queue.hasReadyChanges();
            return clean;
        }
    }

    private void pull(SQLiteDatabase db, long epoch) throws IOException, JSONException {
        Map<UUID, Long> local = new HashMap<>();
        try (Cursor rows = db.rawQuery("SELECT sync_id,server_version FROM workout_session "
                + "WHERE server_version>0 AND synced_revision=local_revision AND status=1", null)) {
            while (rows.moveToNext()) local.put(UUID.fromString(rows.getString(0)), rows.getLong(1));
        }
        int offset = 0;
        while (true) {
            check(db, epoch);
            JSONArray page = api.list(offset);
            for (int i = 0; i < page.length(); i++) {
                JSONObject row = page.getJSONObject(i);
                UUID id = UUID.fromString(row.getString("id"));
                Long version = local.remove(id);
                if (!row.isNull("endedAtMs") && (version == null || version < row.getLong("version"))) {
                    fetch(db, epoch, id, version);
                }
            }
            offset += page.length();
            if (page.length() < 100) break;
        }
        // Offset pagination can skip a row when another device deletes a workout.
        // Confirm every apparent deletion against its individual endpoint.
        for (Map.Entry<UUID, Long> entry : local.entrySet()) {
            fetch(db, epoch, entry.getKey(), entry.getValue());
        }
    }

    private void fetch(SQLiteDatabase db, long epoch, UUID id, Long expected) throws IOException, JSONException {
        check(db, epoch);
        JSONObject response = api.get(id);
        JSONObject data = response == null ? null : response.getJSONObject("workout");
        long version = response == null ? 0 : response.getLong("version");
        if (data != null && (!id.toString().equals(data.getString("id")) || version < 1)) {
            throw new IOException("Invalid workout response");
        }
        if (data == null && expected == null) return;
        if (data != null && (data.isNull("endedAtMs") || expected != null && version <= expected)) return;
        String[] args = {id.toString()};
        db.beginTransaction();
        try {
            check(db, epoch);
            if (DatabaseUtils.queryNumEntries(db, "deleted_workout", "sync_id=?", args) != 0) return;
            Long existing = null;
            try (Cursor row = db.rawQuery("SELECT id,server_version,local_revision,synced_revision,status "
                    + "FROM workout_session WHERE sync_id=?", args)) {
                if (row.moveToFirst()) {
                    if (expected == null || expected != row.getLong(1) || row.getLong(2) != row.getLong(3)
                            || row.getInt(4) != 1) return;
                    existing = row.getLong(0);
                } else if (expected != null) return;
            }
            if (data == null) {
                db.execSQL("UPDATE workout_session SET server_version=0 WHERE sync_id=?", args);
                db.delete("workout_session", "sync_id=?", args);
            } else {
                WorkoutPayload.save(db, id, data, version, existing);
            }
            db.setTransactionSuccessful();
            changed = true;
        } finally {
            db.endTransaction();
        }
    }
}
