package com.example.fitnessapp.storage;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import java.util.UUID;

/** The original installation remains the guest profile. Only verified /me IDs select accounts. */
public final class WorkoutProfiles {
    private static final String ACTIVE = "active";
    private static final String GUEST = WorkoutDbHelper.DATABASE_NAME;

    public enum Choice { CHECK, MOVE, KEEP_SEPARATE }

    private WorkoutProfiles() {}

    public static SharedPreferences selection(Context context) {
        return context.getSharedPreferences("local_profile", Context.MODE_PRIVATE);
    }

    public static String databaseFor(UUID id) {
        return "fitness_" + id + ".db";
    }

    public static String current(Context context) {
        return selection(context).getString(ACTIVE, GUEST);
    }

    public static void guest(Context context) {
        synchronized (BackupDatabase.class) {
            select(context, GUEST);
        }
    }

    private static void select(Context context, String database) {
        if (!database.equals(current(context))
                && !selection(context).edit().putString(ACTIVE, database).commit()) {
            throw new IllegalStateException("Profile selection failed");
        }
    }

    private static boolean hasData(SQLiteDatabase db) {
        return DatabaseUtils.longForQuery(db, "SELECT EXISTS(SELECT 1 FROM workout_session) OR "
                + "EXISTS(SELECT 1 FROM workout_preset) OR EXISTS(SELECT 1 FROM exercise)", null) != 0;
    }

    /** Returns false only when a first login needs an explicit decision. Run on the workout queue. */
    public static boolean enter(Context context, UUID id, Choice choice) {
        String account = databaseFor(id);
        synchronized (BackupDatabase.class) {
            if (account.equals(current(context))) return true;
            try (WorkoutDbHelper target = new WorkoutDbHelper(context, account)) {
                SQLiteDatabase db = target.getWritableDatabase();
                db.execSQL("CREATE TABLE IF NOT EXISTS local_profile (id INTEGER PRIMARY KEY CHECK(id=1))");
                if (DatabaseUtils.queryNumEntries(db, "local_profile") == 0) {
                    try (WorkoutDbHelper guest = new WorkoutDbHelper(context, GUEST)) {
                        SQLiteDatabase source = guest.getWritableDatabase();
                        boolean available = hasData(source) && !hasData(db);
                        if (available && choice == Choice.CHECK) return false;
                        if (available && choice == Choice.MOVE) {
                            source.disableWriteAheadLogging();
                            moveAndRemember(db, source.getPath());
                        } else {
                            db.execSQL("INSERT INTO local_profile VALUES (1)");
                        }
                    }
                }
            }
            select(context, account);
            return true;
        }
    }

    private static void moveAndRemember(SQLiteDatabase db, String guestPath) {
        // A rollback journal makes changes to both files and the decision atomic.
        db.disableWriteAheadLogging();
        db.execSQL("ATTACH DATABASE ? AS guest", new Object[]{guestPath});
        db.beginTransaction();
        try {
            BackupDatabase.moveGuestRows(db);
            db.execSQL("INSERT INTO local_profile VALUES (1)");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        // The helper is closed immediately afterwards, releasing the attached guest database.
    }
}
