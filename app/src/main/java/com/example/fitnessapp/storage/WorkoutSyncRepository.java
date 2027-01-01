package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Local work for the authenticated profile. No network calls or authentication data here. */
public final class WorkoutSyncRepository {
    public enum Operation { CREATE, UPDATE, DELETE }

    public static final class Change {
        public final UUID workoutId;
        public final Long sessionId;
        public final long revision;
        public final long serverVersion;
        public final Operation operation;
        final String profile;
        final long generation;

        private Change(String profile, Cursor row) {
            this.profile = profile;
            workoutId = UUID.fromString(row.getString(0));
            sessionId = row.isNull(1) ? null : row.getLong(1);
            revision = row.getLong(2);
            serverVersion = row.getLong(3);
            generation = row.getLong(4);
            operation = sessionId == null ? Operation.DELETE
                    : serverVersion == 0 ? Operation.CREATE : Operation.UPDATE;
        }
    }

    private final SQLiteDatabase db;
    private final Context context;
    private final String profile;

    WorkoutSyncRepository(SQLiteDatabase db, Context context, String profile) {
        this.db = db;
        this.context = context.getApplicationContext();
        this.profile = profile;
    }

    private boolean activeAccount() {
        return !WorkoutDbHelper.DATABASE_NAME.equals(profile) && profile.equals(WorkoutProfiles.current(context));
    }

    public boolean hasReadyChanges() {
        return activeAccount() && android.database.DatabaseUtils.longForQuery(db,
                "SELECT EXISTS(SELECT 1 FROM deleted_workout) OR EXISTS(SELECT 1 FROM workout_session "
                        + "WHERE status=1 AND local_revision>synced_revision)", null) != 0;
    }

    /** One outstanding change per completed workout, including pending deletions. */
    public long readyCount() {
        if (!activeAccount()) return 0;
        return android.database.DatabaseUtils.longForQuery(db,
                "SELECT (SELECT COUNT(*) FROM deleted_workout) + (SELECT COUNT(*) FROM workout_session "
                        + "WHERE status=1 AND local_revision>synced_revision)", null);
    }

    public List<Change> pending(int limit) {
        if (limit < 1) throw new IllegalArgumentException("Expected a positive limit");
        List<Change> changes = new ArrayList<>();
        if (!activeAccount()) return changes;
        try (Cursor rows = db.rawQuery(
                "SELECT changes.*, generation FROM sync_context CROSS JOIN ("
                        + "SELECT sync_id,id,local_revision,server_version FROM workout_session "
                        + "WHERE local_revision > synced_revision "
                        + "UNION ALL SELECT sync_id,NULL,0,server_version FROM deleted_workout) AS changes "
                        + "ORDER BY sync_id LIMIT ?", new String[]{Integer.toString(limit)})) {
            while (rows.moveToNext()) changes.add(new Change(profile, rows));
        }
        return changes;
    }

    // Only acknowledge the sent revision. New edits made during an upload stay pending.
    public boolean acknowledgeWrite(Change sent, long serverVersion) {
        if (!activeAccount() || !profile.equals(sent.profile) || sent.operation == Operation.DELETE
                || serverVersion != sent.serverVersion + 1) return false;
        ContentValues values = new ContentValues();
        values.put("server_version", serverVersion);
        values.put("synced_revision", sent.revision);
        return db.update("workout_session", values,
                "sync_id=? AND server_version=? AND local_revision>=? AND synced_revision<? "
                        + "AND (SELECT generation FROM sync_context)=?",
                new String[]{sent.workoutId.toString(), Long.toString(sent.serverVersion),
                        Long.toString(sent.revision), Long.toString(sent.revision), Long.toString(sent.generation)}) == 1;
    }

    public boolean acknowledgeDelete(Change sent) {
        if (!activeAccount() || !profile.equals(sent.profile) || sent.operation != Operation.DELETE) return false;
        return db.delete("deleted_workout",
                "sync_id=? AND server_version=? AND (SELECT generation FROM sync_context)=?",
                new String[]{sent.workoutId.toString(), Long.toString(sent.serverVersion),
                        Long.toString(sent.generation)}) == 1;
    }
}
