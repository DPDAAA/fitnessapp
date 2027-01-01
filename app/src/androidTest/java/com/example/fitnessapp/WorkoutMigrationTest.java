package com.example.fitnessapp;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.fitnessapp.storage.BackupDatabase;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.util.TimeUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WorkoutMigrationTest {
    private Context context;

    @Before public void setup() {
        context = new TestDatabaseContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
    }

    @After public void cleanup() {
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
    }

    private SQLiteDatabase raw() {
        return context.openOrCreateDatabase(WorkoutDbHelper.DATABASE_NAME, Context.MODE_PRIVATE, null);
    }

    private static long number(SQLiteDatabase db, String sql) {
        return DatabaseUtils.longForQuery(db, sql, null);
    }

    private static String text(SQLiteDatabase db, String sql) {
        return DatabaseUtils.stringForQuery(db, sql, null);
    }

    // Schema from a9b1278. Version 1 had no plan tables.
    private void legacy(int version) {
        try (SQLiteDatabase db = raw()) {
            db.execSQL("CREATE TABLE exercise(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)");
            db.execSQL("CREATE TABLE session(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT, startzeit TEXT, endzeit TEXT)");
            db.execSQL("CREATE TABLE workout_set(id INTEGER PRIMARY KEY AUTOINCREMENT, weight REAL, reps INTEGER, "
                    + "exercise_id INTEGER REFERENCES exercise(id), session_id INTEGER REFERENCES session(id))");
            db.execSQL("INSERT INTO exercise VALUES (4,'Press'),(9,'Row')");
            db.execSQL("INSERT INTO session VALUES (6,'2024-06-05','10:00','11:30:15')");
            db.execSQL("INSERT INTO workout_set VALUES (1,42.5,10,9,6),(4,NULL,8,4,6),(8,40,9,9,6)");
            if (version == 2) {
                // Reconstructed from the columns referenced by the original v2 upgrade.
                db.execSQL("CREATE TABLE training_day(id INTEGER PRIMARY KEY, day_name TEXT, is_rest INTEGER)");
                db.execSQL("CREATE TABLE plan_exercise(id INTEGER PRIMARY KEY, day_id INTEGER REFERENCES training_day(id), "
                        + "exercise_name TEXT, muscle_group TEXT)");
                db.execSQL("INSERT INTO training_day VALUES (1,'Push',0),(2,'Rest',1)");
                db.execSQL("INSERT INTO plan_exercise VALUES (3,1,'Press','Chest'),(4,1,'Press','Shoulders'),"
                        + "(7,1,'Row','Back'),(9,1,'Press','Chest')");
            }
            db.setVersion(version);
        }
    }

    @Test public void v1WithoutPlansPreservesHistoryAndOrdering() {
        legacy(1);
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            assertEquals(WorkoutDbHelper.DATABASE_VERSION, db.getVersion());
            assertEquals(3, number(db, "SELECT COUNT(*) FROM exercise_set"));
            assertEquals(2, number(db, "SELECT set_number FROM exercise_set WHERE id=8"));
            assertEquals(9, number(db, "SELECT exercise_id FROM session_exercise WHERE order_index=0"));
            assertEquals(1, number(db, "SELECT order_index FROM session_exercise WHERE exercise_id=4"));
            assertEquals(1, number(db, "SELECT COUNT(*) FROM exercise_set WHERE id=1 AND weight=42.5 AND reps=10 AND note=''"));
            assertEquals(TimeUtils.parseTimeMs("2024-06-05 10:00"), number(db, "SELECT start_time FROM workout_session"));
            assertEquals(TimeUtils.parseTimeMs("2024-06-05 11:30:15"), number(db, "SELECT end_time FROM workout_session"));
            assertHealthy(db);
        }
    }

    @Test public void v2RepeatedNamesAndDifferentMusclesKeepTheirLinks() {
        legacy(2);
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            assertEquals(1, number(db, "SELECT COUNT(*) FROM workout_preset"));
            assertEquals(4, number(db, "SELECT COUNT(*) FROM preset_exercise"));
            assertEquals(0, number(db, "SELECT order_index FROM preset_exercise WHERE id=3"));
            assertEquals(3, number(db, "SELECT order_index FROM preset_exercise WHERE id=9"));
            assertEquals("Chest", text(db, "SELECT muscle_group FROM exercise WHERE id=(SELECT exercise_id FROM preset_exercise WHERE id=3)"));
            assertEquals("Shoulders", text(db, "SELECT muscle_group FROM exercise WHERE id=(SELECT exercise_id FROM preset_exercise WHERE id=4)"));
            assertEquals("Back", text(db, "SELECT muscle_group FROM session_exercise WHERE exercise_id=9"));
            assertHealthy(db);
        }
    }

    @Test public void orphanSetAbortsUpgradeAndRetryAfterRepairIsSafe() {
        legacy(1);
        try (SQLiteDatabase db = raw()) {
            db.execSQL("INSERT INTO workout_set VALUES (10,20,7,NULL,6)");
        }
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            helper.getWritableDatabase();
            fail("Incomplete migration was committed");
        } catch (SQLiteException expected) {
            assertTrue(expected.getMessage().contains("workout_set"));
        }
        try (SQLiteDatabase db = raw()) {
            assertEquals(1, db.getVersion());
            assertEquals(4, number(db, "SELECT COUNT(*) FROM workout_set"));
            assertEquals(0, number(db, "SELECT COUNT(*) FROM sqlite_master WHERE name='workout_session'"));
            db.execSQL("UPDATE workout_set SET exercise_id=4 WHERE id=10");
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
                SQLiteDatabase db = helper.getWritableDatabase();
                assertEquals(4, number(db, "SELECT COUNT(*) FROM exercise_set"));
                assertHealthy(db);
            }
        }
    }

    private static void assertHealthy(SQLiteDatabase db) {
        assertEquals("ok", text(db, "PRAGMA integrity_check"));
        try (Cursor errors = db.rawQuery("PRAGMA foreign_key_check", null)) {
            assertFalse(errors.moveToFirst());
        }
        assertEquals(1, number(db, "SELECT COUNT(*) FROM sqlite_master WHERE name='idx_active_session'"));
    }

    @Test public void freshInstallHasCurrentSchema() {
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            assertEquals(WorkoutDbHelper.DATABASE_VERSION, db.getVersion());
            assertEquals(0, number(db, "SELECT COUNT(note) FROM exercise_set"));
            assertHealthy(db);
        }
    }

    private static void createModernFixture(SQLiteDatabase db, int version) {
        db.execSQL("CREATE TABLE exercise(id INTEGER PRIMARY KEY, name TEXT NOT NULL, muscle_group TEXT NOT NULL)");
        db.execSQL("CREATE TABLE workout_preset(id INTEGER PRIMARY KEY, name TEXT NOT NULL, created_at TEXT)");
        db.execSQL("CREATE TABLE preset_exercise(id INTEGER PRIMARY KEY, preset_id INTEGER REFERENCES workout_preset(id), "
                + "exercise_id INTEGER REFERENCES exercise(id), order_index INTEGER)");
        db.execSQL("CREATE TABLE workout_session(id INTEGER PRIMARY KEY, preset_id INTEGER REFERENCES workout_preset(id), "
                + "start_time TEXT, end_time TEXT, status INTEGER NOT NULL DEFAULT 1)");
        db.execSQL("CREATE UNIQUE INDEX idx_active_session ON workout_session(status) WHERE status=0");
        db.execSQL("CREATE TABLE session_exercise(id INTEGER PRIMARY KEY, session_id INTEGER REFERENCES workout_session(id), "
                + "exercise_id INTEGER REFERENCES exercise(id), name TEXT, muscle_group TEXT, order_index INTEGER)");
        db.execSQL("CREATE TABLE exercise_set(id INTEGER PRIMARY KEY, session_exercise_id INTEGER REFERENCES session_exercise(id), "
                + "set_number INTEGER, reps INTEGER, weight REAL, is_completed INTEGER)");
        db.execSQL("INSERT INTO workout_session VALUES(6,NULL,'2024-06-05 10:00','2024-06-05 11:30:15',1)");
        db.execSQL("INSERT INTO session_exercise VALUES(4,6,NULL,'Row','Back',0)");
        db.execSQL("INSERT INTO exercise_set VALUES(7,4,2,10,42.5,1)");
        if (version >= 4) {
            db.execSQL("ALTER TABLE exercise_set ADD COLUMN note TEXT NOT NULL DEFAULT ''");
            db.execSQL("UPDATE exercise_set SET note='Grip'");
        }
        if (version >= 5) {
            db.execSQL("UPDATE workout_session SET start_time=?, end_time=?", new Object[]{
                    TimeUtils.parseTimeMs("2024-06-05 10:00"), TimeUtils.parseTimeMs("2024-06-05 11:30:15")});
        }
        db.setVersion(version);
    }

    private static void checkModernData(SQLiteDatabase db, String note) {
        assertEquals(WorkoutDbHelper.DATABASE_VERSION, db.getVersion());
        assertEquals(TimeUtils.parseTimeMs("2024-06-05 10:00"), number(db, "SELECT start_time FROM workout_session WHERE id=6"));
        assertEquals(note, text(db, "SELECT note FROM exercise_set WHERE id=7 AND reps=10 AND weight=42.5 AND is_completed=1"));
        assertHealthy(db);
    }

    @Test public void migrationFromV3PreservesSetAndAddsEmptyNote() {
        try (SQLiteDatabase db = raw()) {
            createModernFixture(db, 3);
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
                checkModernData(helper.getWritableDatabase(), "");
            }
        }
    }

    @Test public void v4PreservesExistingNoteAndActiveWorkout() {
        try (SQLiteDatabase db = raw()) {
            createModernFixture(db, 4);
            db.execSQL("INSERT INTO workout_session VALUES(8,NULL,'1750000000000',NULL,0)");
        }
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            checkModernData(db, "Grip");
            assertEquals(8, number(db, "SELECT id FROM workout_session WHERE status=0 AND end_time IS NULL"));
        }
    }

    @Test public void v5GetsStableIdsForActiveAndCompletedSessions() {
        try (SQLiteDatabase db = raw()) {
            createModernFixture(db, 5);
            db.execSQL("INSERT INTO workout_session VALUES(8,NULL,'1750000000000',NULL,0)");
        }
        String first;
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            checkModernData(db, "Grip");
            first = text(db, "SELECT sync_id FROM workout_session WHERE id=6");
            assertEquals(4, java.util.UUID.fromString(first).version());
            assertEquals(2, number(db, "SELECT COUNT(DISTINCT sync_id) FROM workout_session "
                    + "WHERE local_revision>synced_revision AND server_version=0"));
        }
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            assertEquals(first, text(helper.getWritableDatabase(), "SELECT sync_id FROM workout_session WHERE id=6"));
        }
    }

    @Test public void v6PreservesConfirmedWorkoutsAndAddsNullablePresetSnapshot() {
        try (SQLiteDatabase db = raw(); WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            createModernFixture(db, 5);
            helper.onUpgrade(db, 5, 6);
            db.execSQL("UPDATE workout_session SET server_version=3,synced_revision=local_revision");
            db.setVersion(6);
        }
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            assertEquals(1, number(db, "SELECT COUNT(*) FROM workout_session WHERE id=6 AND server_version=3 "
                    + "AND local_revision=synced_revision AND preset_snapshot IS NULL"));
        }
    }

    @Test public void oldBackupTimesAreConvertedDuringRestore() throws Exception {
        for (int version = 3; version <= 5; version++) {
            try (SQLiteDatabase snapshot = SQLiteDatabase.create(null)) {
                createModernFixture(snapshot, version);
                BackupDatabase.validate(snapshot, version);
                BackupDatabase.restore(context, snapshot);
            }
            try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
                SQLiteDatabase db = helper.getWritableDatabase();
                checkModernData(db, version == 3 ? "" : "Grip");
                assertEquals(4, java.util.UUID.fromString(text(db, "SELECT sync_id FROM workout_session")).version());
            }
        }
    }
}
