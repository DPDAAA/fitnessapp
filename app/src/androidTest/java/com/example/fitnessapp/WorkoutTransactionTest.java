package com.example.fitnessapp;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.fitnessapp.model.*;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutRepository;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WorkoutTransactionTest {
    private Context context;
    private WorkoutRepository repo;
    private WorkoutDbHelper helper;
    private SQLiteDatabase db;
    private long preset;

    @Before public void setup() {
        context = new TestDatabaseContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
        repo = new WorkoutRepository(context);
        helper = new WorkoutDbHelper(context);
        db = helper.getWritableDatabase();
        preset = repo.insertPreset(new WorkoutPreset("Push", "1"));
        for (int i = 0; i < 2; i++) {
            String name = "Test" + i;
            long id = repo.insertExercise(new Exercise(name, "Brust"));
            assertTrue(repo.insertPresetExercise(new PresetExercise(0, preset, id, i, name, "Brust")) > 0);
        }
    }

    @After public void cleanup() {
        repo.close();
        helper.close();
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
    }

    @Test public void failedSecondExerciseRollsBackSessionAndAllowsRetry() {
        db.execSQL("CREATE TRIGGER fail BEFORE INSERT ON session_exercise WHEN NEW.order_index=1 "
                + "BEGIN SELECT RAISE(IGNORE); END");
        assertEquals(-1, repo.startSession(preset, "1000"));
        assertNull(repo.getActiveSession());
        db.execSQL("DROP TRIGGER fail");
        long session = repo.startSession(preset, "1000");
        assertEquals(2, repo.getExercisesForSession(session).size());
        assertEquals(-1, repo.startSession(preset, "1500"));
        assertEquals(1, repo.completeSession(session, "2000"));
        assertEquals(0, repo.completeSession(session, "3000"));
    }

    @Test public void rejectedPresetDeleteRestoresLinks() {
        db.execSQL("CREATE TRIGGER fail BEFORE DELETE ON workout_preset BEGIN SELECT RAISE(ABORT,'test'); END");
        assertFalse(repo.deletePreset(preset));
        assertEquals(2, repo.getExercisesForPreset(preset).size());
        db.execSQL("DROP TRIGGER fail");
        assertTrue(repo.deletePreset(preset));
        assertNull(repo.getPresetById(preset));
    }

    @Test public void reorderRollsBackBothDatabaseAndModelIndexes() {
        List<PresetExercise> exercises = repo.getExercisesForPreset(preset);
        Collections.reverse(exercises);
        db.execSQL("CREATE TRIGGER fail BEFORE UPDATE ON preset_exercise WHEN NEW.order_index=1 "
                + "BEGIN SELECT RAISE(IGNORE); END");
        assertFalse(repo.savePresetOrder(preset, exercises));
        assertEquals(1, exercises.get(0).getOrderIndex());
        assertEquals(1, repo.getExercisesForPreset(preset).get(1).getOrderIndex());
        db.execSQL("DROP TRIGGER fail");
        assertTrue(repo.savePresetOrder(preset, exercises));
        assertEquals(exercises.get(0).getId(), repo.getExercisesForPreset(preset).get(0).getId());
    }

    @Test public void renumberFailureKeepsOriginalSetsAndCascadeDeletesThemTogether() {
        long session = repo.startSession(preset, "1000");
        List<SessionExercise> exercises = repo.getExercisesForSession(session);
        Collections.reverse(exercises);
        assertTrue(repo.saveSessionOrder(session, exercises));
        long id = repo.getExercisesForSession(session).get(0).getId();
        assertEquals(exercises.get(0).getId(), id);
        long first = repo.insertWorkoutSet(new WorkoutSet(id, 1, 10, 20.0, true));
        repo.insertWorkoutSet(new WorkoutSet(id, 2, 8, 25.0, true));
        db.execSQL("CREATE TRIGGER fail BEFORE UPDATE ON exercise_set BEGIN SELECT RAISE(IGNORE); END");
        assertFalse(repo.deleteWorkoutSet(first));
        assertEquals(2, repo.getSetsForSessionExercise(id).size());
        assertTrue(repo.deleteSessionExercise(id));
        assertTrue(repo.getSetsForSessionExercise(id).isEmpty());
    }

    @Test public void invalidPlanDoesNotLeaveAnOrphanExercise() {
        int count = repo.getAllExercises().size();
        assertEquals(-1, repo.insertPlanExercise(-999, "Invalid", "Brust", 3, 10, 20));
        assertEquals(count, repo.getAllExercises().size());
    }

    @Test public void deletingThenAppendingKeepsPresetAndSessionOrderDense() {
        PresetExercise first = repo.getExercisesForPreset(preset).get(0);
        assertTrue(repo.deletePresetExercise(first.getId()));
        long appended = repo.appendPresetExercise(preset, first.getExerciseId());
        List<PresetExercise> plan = repo.getExercisesForPreset(preset);
        assertEquals(0, plan.get(0).getOrderIndex());
        assertEquals(1, plan.get(1).getOrderIndex());
        assertEquals(appended, plan.get(1).getId());

        long session = repo.startSession(preset, "1000");
        List<SessionExercise> original = repo.getExercisesForSession(session);
        assertTrue(repo.deleteSessionExercise(original.get(0).getId()));
        long last = repo.appendSessionExercise(session, null, "Extra", "Brust");
        List<SessionExercise> exercises = repo.getExercisesForSession(session);
        assertEquals(original.get(1).getId(), exercises.get(0).getId());
        assertEquals(0, exercises.get(0).getOrderIndex());
        assertEquals(last, exercises.get(1).getId());
        assertEquals(1, exercises.get(1).getOrderIndex());
        assertEquals(2, repo.getExercisesForPreset(preset).size());
    }

    @Test public void oldDuplicatesUseStableIdsAndAreRepairedOnAppend() {
        List<PresetExercise> before = repo.getExercisesForPreset(preset);
        db.execSQL("UPDATE preset_exercise SET order_index=7");
        long session = repo.startSession(preset, "1000");
        List<SessionExercise> copy = repo.getExercisesForSession(session);
        for (int i = 0; i < 2; i++) {
            assertEquals(before.get(i).getExerciseId(), copy.get(i).getExerciseId().longValue());
            assertEquals(i, copy.get(i).getOrderIndex());
        }
        long last = repo.appendPresetExercise(preset, before.get(0).getExerciseId());
        List<PresetExercise> repaired = repo.getExercisesForPreset(preset);
        assertEquals(last, repaired.get(2).getId());
        for (int i = 0; i < 3; i++) assertEquals(i, repaired.get(i).getOrderIndex());
    }

    @Test public void failedReindexRestoresDeletedExerciseAndItsSets() {
        long session = repo.startSession(preset, "1000");
        long first = repo.getExercisesForSession(session).get(0).getId();
        long set = repo.insertWorkoutSet(new WorkoutSet(first, 1, 10, 20.0, true));
        db.execSQL("CREATE TRIGGER fail BEFORE UPDATE OF order_index ON session_exercise "
                + "BEGIN SELECT RAISE(IGNORE); END");
        assertFalse(repo.deleteSessionExercise(first));
        assertEquals(2, repo.getExercisesForSession(session).size());
        assertEquals(set, repo.getSetsForSessionExercise(first).get(0).getId());
    }
}
