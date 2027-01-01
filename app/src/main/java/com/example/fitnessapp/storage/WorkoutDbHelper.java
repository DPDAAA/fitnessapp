package com.example.fitnessapp.storage;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteException;

import com.example.fitnessapp.util.TimeUtils;

public class WorkoutDbHelper extends SQLiteOpenHelper {

    public static final String DATABASE_NAME = "fitness_tracker.db";
    public static final int DATABASE_VERSION = 7;

    // === Table: exercise ===
    public static final String TABLE_EXERCISE = "exercise";
    public static final String COL_EXERCISE_ID = "id";
    public static final String COL_EXERCISE_NAME = "name";
    public static final String COL_EXERCISE_MUSCLE = "muscle_group"; // New in v3

    // === Table: workout_preset ===
    public static final String TABLE_PRESET = "workout_preset";
    public static final String COL_PRESET_ID = "id";
    public static final String COL_PRESET_NAME = "name";
    public static final String COL_PRESET_CREATED = "created_at";

    // === Table: preset_exercise ===
    public static final String TABLE_PRESET_EX = "preset_exercise";
    public static final String COL_PRESET_EX_ID = "id";
    public static final String COL_PRESET_EX_PRESET_ID = "preset_id";
    public static final String COL_PRESET_EX_EXERCISE_ID = "exercise_id";
    public static final String COL_PRESET_EX_ORDER = "order_index";

    // === Table: workout_session ===
    public static final String TABLE_SESSION = "workout_session";
    public static final String COL_SESSION_ID = "id";
    public static final String COL_SESSION_PRESET_ID = "preset_id"; // Nullable
    public static final String COL_SESSION_START = "start_time";
    public static final String COL_SESSION_END = "end_time";
    public static final String COL_SESSION_STATUS = "status"; // 0=active, 1=completed

    // === Table: session_exercise ===
    public static final String TABLE_SESSION_EX = "session_exercise";
    public static final String COL_SESSION_EX_ID = "id";
    public static final String COL_SESSION_EX_SESSION_ID = "session_id";
    public static final String COL_SESSION_EX_EXERCISE_ID = "exercise_id"; // Nullable
    public static final String COL_SESSION_EX_NAME = "name";
    public static final String COL_SESSION_EX_MUSCLE = "muscle_group";
    public static final String COL_SESSION_EX_ORDER = "order_index";

    // === Table: exercise_set ===
    public static final String TABLE_SET = "exercise_set";
    public static final String COL_SET_ID = "id";
    public static final String COL_SET_SESSION_EX_ID = "session_exercise_id";
    public static final String COL_SET_NUMBER = "set_number";
    public static final String COL_SET_REPS = "reps"; // Nullable
    public static final String COL_SET_WEIGHT = "weight"; // Nullable
    public static final String COL_SET_NOTE = "note";
    public static final String COL_SET_COMPLETED = "is_completed"; // Default 0

    public WorkoutDbHelper(Context context) {
        this(context, WorkoutProfiles.current(context));
    }

    WorkoutDbHelper(Context context, String database) {
        super(context, database, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // Build tables for fresh install
        db.execSQL("CREATE TABLE " + TABLE_EXERCISE + " ("
                + COL_EXERCISE_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_EXERCISE_NAME + " TEXT NOT NULL, "
                + COL_EXERCISE_MUSCLE + " TEXT NOT NULL);");

        createWorkoutTables(db, true);
        WorkoutSyncSchema.install(db);
        addPresetSnapshot(db);
    }

    private static void addPresetSnapshot(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE workout_session ADD COLUMN preset_snapshot TEXT");
    }

    private static void createWorkoutTables(SQLiteDatabase db, boolean withNotes) {
        db.execSQL("CREATE TABLE " + TABLE_PRESET + " ("
                + COL_PRESET_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_PRESET_NAME + " TEXT NOT NULL, "
                + COL_PRESET_CREATED + " TEXT);");

        db.execSQL("CREATE TABLE " + TABLE_PRESET_EX + " ("
                + COL_PRESET_EX_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_PRESET_EX_PRESET_ID + " INTEGER NOT NULL, "
                + COL_PRESET_EX_EXERCISE_ID + " INTEGER NOT NULL, "
                + COL_PRESET_EX_ORDER + " INTEGER NOT NULL, "
                + "FOREIGN KEY(" + COL_PRESET_EX_PRESET_ID + ") REFERENCES " + TABLE_PRESET + "(" + COL_PRESET_ID + "), "
                + "FOREIGN KEY(" + COL_PRESET_EX_EXERCISE_ID + ") REFERENCES " + TABLE_EXERCISE + "(" + COL_EXERCISE_ID + "));");

        db.execSQL("CREATE TABLE " + TABLE_SESSION + " ("
                + COL_SESSION_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_SESSION_PRESET_ID + " INTEGER, "
                + COL_SESSION_START + " TEXT, "
                + COL_SESSION_END + " TEXT, "
                + COL_SESSION_STATUS + " INTEGER NOT NULL DEFAULT 1, "
                + "FOREIGN KEY(" + COL_SESSION_PRESET_ID + ") REFERENCES " + TABLE_PRESET + "(" + COL_PRESET_ID + ") ON DELETE SET NULL);");
                
        // Ensure only one active session exists
        db.execSQL("CREATE UNIQUE INDEX idx_active_session ON " + TABLE_SESSION + " (" + COL_SESSION_STATUS + ") WHERE " + COL_SESSION_STATUS + " = 0;");

        db.execSQL("CREATE TABLE " + TABLE_SESSION_EX + " ("
                + COL_SESSION_EX_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_SESSION_EX_SESSION_ID + " INTEGER NOT NULL, "
                + COL_SESSION_EX_EXERCISE_ID + " INTEGER, "
                + COL_SESSION_EX_NAME + " TEXT NOT NULL, "
                + COL_SESSION_EX_MUSCLE + " TEXT NOT NULL, "
                + COL_SESSION_EX_ORDER + " INTEGER NOT NULL, "
                + "FOREIGN KEY(" + COL_SESSION_EX_SESSION_ID + ") REFERENCES " + TABLE_SESSION + "(" + COL_SESSION_ID + ") ON DELETE CASCADE, "
                + "FOREIGN KEY(" + COL_SESSION_EX_EXERCISE_ID + ") REFERENCES " + TABLE_EXERCISE + "(" + COL_EXERCISE_ID + ") ON DELETE SET NULL);");

        db.execSQL("CREATE TABLE " + TABLE_SET + " ("
                + COL_SET_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_SET_SESSION_EX_ID + " INTEGER NOT NULL, "
                + COL_SET_NUMBER + " INTEGER NOT NULL, "
                + COL_SET_REPS + " INTEGER, "
                + COL_SET_WEIGHT + " REAL, "
                + COL_SET_COMPLETED + " INTEGER NOT NULL DEFAULT 0, "
                + (withNotes ? COL_SET_NOTE + " TEXT NOT NULL DEFAULT '', " : "")
                + "FOREIGN KEY(" + COL_SET_SESSION_EX_ID + ") REFERENCES " + TABLE_SESSION_EX + "(" + COL_SESSION_EX_ID + ") ON DELETE CASCADE);");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // SQLiteOpenHelper wraps all steps and the version change in one transaction.
        if (oldVersion < 3 && newVersion >= 3) migrateLegacy(db, oldVersion);
        if (oldVersion < 4 && newVersion >= 4) {
            db.execSQL("ALTER TABLE exercise_set ADD COLUMN note TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 5 && newVersion >= 5) normalizeSessionTimes(db);
        if (oldVersion < 6 && newVersion >= 6) WorkoutSyncSchema.install(db);
        if (oldVersion < 7 && newVersion >= 7) addPresetSnapshot(db);
        try (Cursor issues = db.rawQuery("PRAGMA foreign_key_check", null)) {
            if (issues.moveToFirst()) {
                throw new SQLiteException("Broken foreign key in " + issues.getString(0));
            }
        }
    }

    private static void migrateLegacy(SQLiteDatabase db, int version) {
        db.execSQL("ALTER TABLE exercise ADD COLUMN muscle_group TEXT NOT NULL DEFAULT 'Unknown'");
        createWorkoutTables(db, false);
        if (version == 2) migratePlans(db);

        db.execSQL("INSERT INTO workout_session(id, start_time, end_time, status) "
                + "SELECT id, date || ' ' || startzeit, date || ' ' || endzeit, 1 FROM session");
        // Preserve the first appearance of each exercise, even with alternating sets.
        db.execSQL("CREATE TEMP TABLE first_set AS SELECT session_id, exercise_id, MIN(id) AS first_id "
                + "FROM workout_set GROUP BY session_id, exercise_id");
        db.execSQL("INSERT INTO session_exercise(session_id, exercise_id, name, muscle_group, order_index) "
                + "SELECT f.session_id, e.id, e.name, e.muscle_group, "
                + "(SELECT COUNT(*) FROM first_set p WHERE p.session_id=f.session_id AND p.first_id<f.first_id) "
                + "FROM first_set f JOIN exercise e ON e.id=f.exercise_id");
        db.execSQL("DROP TABLE first_set");
        db.execSQL("INSERT INTO exercise_set(id, session_exercise_id, set_number, reps, weight, is_completed) "
                + "SELECT w.id, se.id, (SELECT COUNT(*) FROM workout_set p WHERE p.session_id=w.session_id "
                + "AND p.exercise_id=w.exercise_id AND p.id<=w.id), w.reps, w.weight, 1 "
                + "FROM workout_set w JOIN session_exercise se "
                + "ON se.session_id=w.session_id AND se.exercise_id=w.exercise_id");
        verifyCount(db, "session", TABLE_SESSION);
        verifyCount(db, "workout_set", TABLE_SET);
        db.execSQL("DROP TABLE workout_set");
        db.execSQL("DROP TABLE session");
    }

    private static void migratePlans(SQLiteDatabase db) {
        // Only infer a historical muscle when all plans agree on it.
        db.execSQL("UPDATE exercise SET muscle_group=COALESCE((SELECT MIN(p.muscle_group) "
                + "FROM plan_exercise p WHERE p.exercise_name=exercise.name GROUP BY p.exercise_name "
                + "HAVING COUNT(DISTINCT p.muscle_group)=1), 'Unknown')");
        db.execSQL("INSERT INTO exercise(name, muscle_group) "
                + "SELECT DISTINCT p.exercise_name, COALESCE(p.muscle_group,'Unknown') FROM plan_exercise p "
                + "WHERE NOT EXISTS (SELECT 1 FROM exercise e WHERE e.name=p.exercise_name "
                + "AND e.muscle_group=COALESCE(p.muscle_group,'Unknown'))");
        // A rest day with exercises still contains a plan worth preserving.
        db.execSQL("INSERT INTO workout_preset(id, name, created_at) SELECT id, day_name, CURRENT_TIMESTAMP "
                + "FROM training_day d WHERE is_rest=0 OR EXISTS (SELECT 1 FROM plan_exercise WHERE day_id=d.id)");
        db.execSQL("INSERT INTO preset_exercise(id, preset_id, exercise_id, order_index) "
                + "SELECT p.id, p.day_id, (SELECT MIN(e.id) FROM exercise e WHERE e.name=p.exercise_name "
                + "AND e.muscle_group=COALESCE(p.muscle_group,'Unknown')), "
                + "(SELECT COUNT(*) FROM plan_exercise prev WHERE prev.day_id=p.day_id AND prev.id<p.id) "
                + "FROM plan_exercise p");
        verifyCount(db, "plan_exercise", TABLE_PRESET_EX);
        db.execSQL("DROP TABLE plan_exercise");
        db.execSQL("DROP TABLE training_day");
    }

    private static void verifyCount(SQLiteDatabase db, String source, String target) {
        if (DatabaseUtils.queryNumEntries(db, source) != DatabaseUtils.queryNumEntries(db, target)) {
            throw new SQLiteException("Incomplete migration of " + source);
        }
    }

    static void normalizeSessionTimes(SQLiteDatabase db) {
        // Read a stable set of IDs. Updating the filtered table during a cursor refill can skip rows.
        db.execSQL("CREATE TEMP TABLE legacy_times AS SELECT id, start_time, end_time FROM workout_session "
                + "WHERE start_time LIKE '____-__-__%' OR end_time LIKE '____-__-__%'");
        try (Cursor rows = db.rawQuery("SELECT id, start_time, end_time FROM legacy_times", null)) {
            while (rows.moveToNext()) {
                db.execSQL("UPDATE workout_session SET start_time=?, end_time=? WHERE id=?",
                        new Object[]{timestamp(rows.getString(1)), timestamp(rows.getString(2)), rows.getLong(0)});
            }
        }
        db.execSQL("DROP TABLE legacy_times");
    }

    private static String timestamp(String value) {
        if (value == null || !value.contains("-")) return value;
        long ms = TimeUtils.parseTimeMs(value);
        return ms > 0 ? Long.toString(ms) : value;
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }
}
