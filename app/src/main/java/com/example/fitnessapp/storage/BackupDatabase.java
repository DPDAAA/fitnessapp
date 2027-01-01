package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.IOException;
import java.util.UUID;

/** Copy only application data, never schema objects or journal files from a backup. */
public final class BackupDatabase {
    // Parents first for insertion, children first for deletion.
    private static final String[] TABLES = {
            "exercise", "workout_preset", "preset_exercise",
            "workout_session", "session_exercise", "exercise_set"
    };
    private static final String[] COLUMNS = {
            "id,name,muscle_group", "id,name,created_at", "id,preset_id,exercise_id,order_index",
            "id,preset_id,start_time,end_time,status,sync_id,preset_snapshot", "id,session_id,exercise_id,name,muscle_group,order_index",
            "id,session_exercise_id,set_number,reps,weight,is_completed,note"
    };

    private BackupDatabase() {}

    public static void exportSnapshot(Context context, File snapshot) throws IOException {
        exportSnapshot(context, snapshot, WorkoutProfiles.current(context));
    }

    public static synchronized void exportSnapshot(Context context, File snapshot, String profile) throws IOException {
        if (!profile.equals(WorkoutProfiles.current(context))) throw new IOException("Profil gewechselt.");
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context);
             SQLiteDatabase copy = SQLiteDatabase.openOrCreateDatabase(snapshot, null)) {
            helper.onConfigure(copy);
            helper.onCreate(copy);
            copy.setVersion(WorkoutDbHelper.DATABASE_VERSION);
            SQLiteDatabase live = helper.getWritableDatabase();
            // The read snapshot includes committed WAL data. Release the lock before ZIP compression.
            live.beginTransactionNonExclusive();
            try {
                replace(live, copy);
                live.setTransactionSuccessful();
            } finally {
                live.endTransaction();
            }
        }
    }

    public static SQLiteDatabase openSnapshot(File file) {
        return SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
    }

    public static void validate(SQLiteDatabase db, int declaredVersion) throws IOException {
        if (declaredVersion != db.getVersion() || declaredVersion < 3 || declaredVersion > WorkoutDbHelper.DATABASE_VERSION) {
            throw new IOException("Inkompatible Datenbankversion.");
        }
        try (Cursor check = db.rawQuery("PRAGMA integrity_check", null)) {
            if (!check.moveToFirst() || !"ok".equals(check.getString(0))) {
                throw new IOException("Beschädigte Datenbank.");
            }
        }
        for (int i = 0; i < TABLES.length; i++) {
            if (DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?",
                    new String[]{TABLES[i]}) != 1) throw new IOException("Fehlende Trainingstabelle.");
            try (Cursor ignored = db.rawQuery(select(i, declaredVersion) + " LIMIT 0", null)) {
                ignored.getCount();
            }
        }
        checkRelations(db);
        checkSessions(db);
        if (declaredVersion >= 6) {
            try (Cursor ids = db.rawQuery("SELECT sync_id FROM workout_session", null)) {
                while (ids.moveToNext()) validateId(ids.getString(0));
            }
        }
    }

    private static void validateId(String value) throws IOException {
        try {
            if (value != null && UUID.fromString(value).toString().equals(value)) return;
        } catch (IllegalArgumentException ignored) {
            // Report malformed and non-canonical IDs as an invalid backup.
        }
        throw new IOException("Ungültige Trainings-ID.");
    }

    private static void checkRelations(SQLiteDatabase db) throws IOException {
        try (Cursor errors = db.rawQuery("PRAGMA foreign_key_check", null)) {
            if (errors.moveToFirst()) throw new IOException("Ungültige Verknüpfungen im Backup.");
        }
    }

    private static void checkSessions(SQLiteDatabase db) throws IOException {
        if (DatabaseUtils.longForQuery(db,
                "SELECT COUNT(*) FROM workout_session WHERE status IS NULL OR status != 1", null) != 0) {
            throw new IOException("Ein laufendes oder ungültiges Training verhindert die Übertragung.");
        }
    }

    private static String select(int index, int version) {
        String columns = COLUMNS[index];
        if (version < 7) columns = columns.replace(",preset_snapshot", "");
        if (version < 6 && TABLES[index].equals("workout_session")) {
            columns = columns.replace(",sync_id", "");
        }
        // Version 3 predates set notes.
        if (version == 3 && TABLES[index].equals("exercise_set")) {
            columns = columns.replace(",note", ",'' AS note");
        }
        return "SELECT " + columns + " FROM " + TABLES[index];
    }

    public static void restore(Context context, SQLiteDatabase snapshot) throws IOException {
        restore(context, snapshot, WorkoutProfiles.current(context));
    }

    public static synchronized void restore(Context context, SQLiteDatabase snapshot, String profile) throws IOException {
        if (!profile.equals(WorkoutProfiles.current(context))) throw new IOException("Profil gewechselt.");
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            replace(snapshot, helper.getWritableDatabase());
        }
    }

    // Both files are local, migrated and use the same schema. The caller owns the transaction.
    static void moveGuestRows(SQLiteDatabase account) {
        for (int i = 0; i < TABLES.length; i++) {
            account.execSQL("INSERT INTO main." + TABLES[i] + " (" + COLUMNS[i] + ") SELECT "
                    + COLUMNS[i] + " FROM guest." + TABLES[i]);
        }
        for (int i = TABLES.length - 1; i >= 0; i--) {
            account.execSQL("DELETE FROM guest." + TABLES[i]);
        }
    }

    private static void replace(SQLiteDatabase source, SQLiteDatabase target) throws IOException {
        int version = source.getVersion();
        target.beginTransaction();
        try {
            // Recheck under the write lock, even if the user already confirmed the preview.
            checkSessions(target);
            checkSessions(source);
            // A local restore is not a request to delete server data. Never import another
            // profile's acknowledgements or pending deletes from an archive.
            target.execSQL("UPDATE sync_context SET generation=generation+1");
            target.execSQL("UPDATE workout_session SET server_version=0 WHERE server_version>0");
            for (int i = TABLES.length - 1; i >= 0; i--) {
                target.delete(TABLES[i], null, null);
            }
            for (int i = 0; i < TABLES.length; i++) {
                try (Cursor rows = source.rawQuery(select(i, version), null)) {
                    ContentValues values = new ContentValues();
                    while (rows.moveToNext()) {
                        values.clear();
                        for (int column = 0; column < rows.getColumnCount(); column++) {
                            String name = rows.getColumnName(column);
                            switch (rows.getType(column)) {
                                case Cursor.FIELD_TYPE_NULL: values.putNull(name); break;
                                case Cursor.FIELD_TYPE_INTEGER: values.put(name, rows.getLong(column)); break;
                                case Cursor.FIELD_TYPE_FLOAT: values.put(name, rows.getDouble(column)); break;
                                case Cursor.FIELD_TYPE_STRING: values.put(name, rows.getString(column)); break;
                                default: throw new IOException("Ungültiger Spaltentyp.");
                            }
                        }
                        if (TABLES[i].equals("workout_session")) {
                            if (version < 6) values.put("sync_id", UUID.randomUUID().toString());
                            else validateId(values.getAsString("sync_id"));
                            target.delete("deleted_workout", "sync_id=?", new String[]{values.getAsString("sync_id")});
                        }
                        if (target.insertOrThrow(TABLES[i], null, values) == -1) {
                            throw new IOException("Datensatz konnte nicht übernommen werden.");
                        }
                    }
                    if (DatabaseUtils.queryNumEntries(target, TABLES[i]) != rows.getCount()) {
                        throw new IOException("Unvollständige Übertragung.");
                    }
                }
            }
            if (version < 5) WorkoutDbHelper.normalizeSessionTimes(target);
            checkRelations(target);
            target.setTransactionSuccessful();
        } finally {
            target.endTransaction();
        }
    }
}
