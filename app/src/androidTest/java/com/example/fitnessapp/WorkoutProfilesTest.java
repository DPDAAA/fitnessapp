package com.example.fitnessapp;

import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.fitnessapp.model.Exercise;
import com.example.fitnessapp.model.WorkoutPreset;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutProfiles;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.util.BackupManager;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

import static com.example.fitnessapp.storage.WorkoutProfiles.Choice.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WorkoutProfilesTest {
    private final TestDatabaseContext context = new TestDatabaseContext(
            InstrumentationRegistry.getInstrumentation().getTargetContext());
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @After public void cleanup() {
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
        context.deleteDatabase("fitness_" + alice + ".db");
        context.deleteDatabase("fitness_" + bob + ".db");
        WorkoutProfiles.selection(context).edit().clear().commit();
    }

    private void seed(String name) {
        try (WorkoutRepository repo = new WorkoutRepository(context)) {
            long exercise = repo.exercises.insertExercise(new Exercise(name, "Brust"));
            long preset = repo.presets.insertPreset(new WorkoutPreset(name, "1000"));
            repo.presets.appendPresetExercise(preset, exercise);
            long session = repo.sessions.startSession(preset, "1000");
            long row = repo.sessions.getExercisesForSession(session).get(0).getId();
            WorkoutSet set = new WorkoutSet(row, 1, 8, 25.0, true);
            set.setNote(name);
            repo.sets.insertWorkoutSet(set);
            repo.sessions.completeSession(session, "2000");
        }
    }

    private void check(String name) {
        try (WorkoutRepository repo = new WorkoutRepository(context)) {
            int expected = name == null ? 0 : 1;
            assertEquals(expected, repo.exercises.getAllExercises().size());
            assertEquals(expected, repo.statistics.getPeriodStats(0, 3000).workouts);
            if (name != null) {
                assertEquals(name, repo.sessions.getSessionSummaryById(1).getPresetName());
                assertEquals(name, repo.sets.getSetsForSessionExercise(1).get(0).getNote());
                assertEquals(1, repo.presets.getExercisesForPreset(1).size());
            }
        }
    }

    @Test public void movePreservesRelationshipsAndIsNotRepeated() {
        seed("Gast");
        try (WorkoutRepository openScreen = new WorkoutRepository(context)) {
            assertFalse(WorkoutProfiles.enter(context, alice, CHECK));
            check("Gast");
            assertTrue(WorkoutProfiles.enter(context, alice, MOVE));
            assertTrue(openScreen.exercises.getAllExercises().isEmpty());
        }
        check("Gast");
        WorkoutProfiles.guest(context);
        check(null);
        seed("Neu");
        assertTrue(WorkoutProfiles.enter(context, alice, CHECK));
        check("Gast");
        WorkoutProfiles.guest(context);
        assertEquals("Neu", newGuestExercise());
    }

    private String newGuestExercise() {
        try (WorkoutRepository repo = new WorkoutRepository(context)) {
            return repo.exercises.getAllExercises().get(0).getName();
        }
    }

    @Test public void refusalIsRememberedPerAccountAndDoesNotAffectOtherUsers() {
        seed("Gast");
        assertFalse(WorkoutProfiles.enter(context, alice, CHECK));
        assertTrue(WorkoutProfiles.enter(context, alice, KEEP_SEPARATE));
        check(null);
        seed("Alice");
        WorkoutProfiles.guest(context);
        check("Gast");
        assertFalse(WorkoutProfiles.enter(context, bob, CHECK));
        assertTrue(WorkoutProfiles.enter(context, bob, KEEP_SEPARATE));
        check(null);
        seed("Bob");
        WorkoutProfiles.guest(context);
        assertTrue(WorkoutProfiles.enter(context, alice, CHECK));
        check("Alice");
        WorkoutProfiles.guest(context);
        check("Gast");
    }

    @Test public void emptyGuestDoesNotPromptAndActiveSessionsArePrivate() {
        assertTrue(WorkoutProfiles.enter(context, alice, CHECK));
        try (WorkoutRepository repo = new WorkoutRepository(context)) {
            long preset = repo.presets.insertPreset(new WorkoutPreset("Alice", "1000"));
            repo.sessions.startSession(preset, "1000");
        }
        WorkoutProfiles.guest(context);
        try (WorkoutRepository repo = new WorkoutRepository(context)) {
            assertNull(repo.sessions.getActiveSession());
        }
        seed("Gast");
        assertTrue(WorkoutProfiles.enter(context, alice, CHECK));
        try (WorkoutRepository repo = new WorkoutRepository(context)) {
            assertNotNull(repo.sessions.getActiveSession());
        }
    }

    @Test public void failedMoveRollsBackBothFilesAndAllowsRetry() {
        seed("Gast");
        assertFalse(WorkoutProfiles.enter(context, alice, CHECK));
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            SQLiteDatabase guest = helper.getWritableDatabase();
            guest.execSQL("CREATE TRIGGER stop_move BEFORE DELETE ON exercise BEGIN SELECT RAISE(ABORT,'stop'); END");
            try {
                WorkoutProfiles.enter(context, alice, MOVE);
                fail("Expected failure");
            } catch (SQLiteException expected) {
                assertEquals(WorkoutDbHelper.DATABASE_NAME, WorkoutProfiles.current(context));
            }
            guest.execSQL("DROP TRIGGER stop_move");
        }
        check("Gast");
        assertFalse(WorkoutProfiles.enter(context, alice, CHECK));
        assertTrue(WorkoutProfiles.enter(context, alice, MOVE));
        check("Gast");
    }

    @Test public void backupPreviewCannotOverwriteAnotherProfile() {
        seed("Gast");
        BackupManager manager = new BackupManager(context);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(manager.createBackup(out).success);
        BackupManager.RestoreMetadata preview = manager.inspectBackup(new ByteArrayInputStream(out.toByteArray()));
        assertTrue(preview.valid);
        assertTrue(WorkoutProfiles.enter(context, alice, KEEP_SEPARATE));
        assertFalse(manager.executeRestore(preview).success);
        check(null);
    }
}
