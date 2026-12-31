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
        preset = repo.presets.insertPreset(new WorkoutPreset("Push", "1"));
        for (int i = 0; i < 2; i++) {
            String name = "Test" + i;
            long id = repo.exercises.insertExercise(new Exercise(name, "Brust"));
            assertTrue(repo.presets.appendPresetExercise(preset, id) > 0);
        }
    }

    @After public void cleanup() {
        repo.close();
        helper.close();
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
    }

    @Test public void presetWorkoutAndProgressShareDataAcrossReopening() {
        PresetExercise planned = repo.presets.getExercisesForPreset(preset).get(0);
        long session = repo.sessions.startSession(preset, "1000");
        SessionExercise exercise = repo.sessions.getExercisesForSession(session).get(0);
        assertEquals(planned.getExerciseId(), exercise.getExerciseId().longValue());
        long set = repo.sets.insertWorkoutSet(new WorkoutSet(exercise.getId(), 1, 8, 25.0, true));
        assertTrue(set > 0);
        assertEquals(1, repo.sets.updateWorkoutSetNote(set, "Grip"));
        assertEquals(0, repo.statistics.getPeriodStats(0, 3000).workouts);
        assertEquals(1, repo.sessions.completeSession(session, "2000"));

        repo.close();
        repo = new WorkoutRepository(context);
        assertEquals("Push", repo.sessions.getSessionSummaryById(session).getPresetName());
        assertEquals("Grip", repo.sets.getSetsForSessionExercise(exercise.getId()).get(0).getNote());
        assertEquals(200.0, repo.statistics.getPeriodStats(0, 3000).volume, 0.001);
        assertEquals(1, repo.statistics.getExerciseProgress(exercise.getExerciseId(), exercise.getName()).size());
    }

    @Test public void failedSecondExerciseRollsBackSessionAndAllowsRetry() {
        db.execSQL("CREATE TRIGGER fail BEFORE INSERT ON session_exercise WHEN NEW.order_index=1 "
                + "BEGIN SELECT RAISE(IGNORE); END");
        assertEquals(-1, repo.sessions.startSession(preset, "1000"));
        assertNull(repo.sessions.getActiveSession());
        db.execSQL("DROP TRIGGER fail");
        long session = repo.sessions.startSession(preset, "1000");
        assertEquals(2, repo.sessions.getExercisesForSession(session).size());
        assertEquals(-1, repo.sessions.startSession(preset, "1500"));
        assertEquals(1, repo.sessions.completeSession(session, "2000"));
        assertEquals(0, repo.sessions.completeSession(session, "3000"));
    }

    @Test public void rejectedPresetDeleteRestoresLinks() {
        db.execSQL("CREATE TRIGGER fail BEFORE DELETE ON workout_preset BEGIN SELECT RAISE(ABORT,'test'); END");
        assertFalse(repo.presets.deletePreset(preset));
        assertEquals(2, repo.presets.getExercisesForPreset(preset).size());
        db.execSQL("DROP TRIGGER fail");
        assertTrue(repo.presets.deletePreset(preset));
        assertNull(repo.presets.getPresetById(preset));
    }

    @Test public void reorderRollsBackBothDatabaseAndModelIndexes() {
        List<PresetExercise> exercises = repo.presets.getExercisesForPreset(preset);
        Collections.reverse(exercises);
        db.execSQL("CREATE TRIGGER fail BEFORE UPDATE ON preset_exercise WHEN NEW.order_index=1 "
                + "BEGIN SELECT RAISE(IGNORE); END");
        assertFalse(repo.presets.savePresetOrder(preset, exercises));
        assertEquals(1, exercises.get(0).getOrderIndex());
        assertEquals(1, repo.presets.getExercisesForPreset(preset).get(1).getOrderIndex());
        db.execSQL("DROP TRIGGER fail");
        assertTrue(repo.presets.savePresetOrder(preset, exercises));
        assertEquals(exercises.get(0).getId(), repo.presets.getExercisesForPreset(preset).get(0).getId());
    }

    @Test public void renumberFailureKeepsOriginalSetsAndCascadeDeletesThemTogether() {
        long session = repo.sessions.startSession(preset, "1000");
        List<SessionExercise> exercises = repo.sessions.getExercisesForSession(session);
        Collections.reverse(exercises);
        assertTrue(repo.sessions.saveSessionOrder(session, exercises));
        long id = repo.sessions.getExercisesForSession(session).get(0).getId();
        assertEquals(exercises.get(0).getId(), id);
        long first = repo.sets.insertWorkoutSet(new WorkoutSet(id, 1, 10, 20.0, true));
        repo.sets.insertWorkoutSet(new WorkoutSet(id, 2, 8, 25.0, true));
        db.execSQL("CREATE TRIGGER fail BEFORE UPDATE ON exercise_set BEGIN SELECT RAISE(IGNORE); END");
        assertFalse(repo.sets.deleteWorkoutSet(first));
        assertEquals(2, repo.sets.getSetsForSessionExercise(id).size());
        assertTrue(repo.sessions.deleteSessionExercise(id));
        assertTrue(repo.sets.getSetsForSessionExercise(id).isEmpty());
    }

    @Test public void invalidExerciseDoesNotCommitPendingReordering() {
        db.execSQL("UPDATE preset_exercise SET order_index=order_index+5");
        assertEquals(-1, repo.presets.appendPresetExercise(preset, -999));
        List<PresetExercise> plan = repo.presets.getExercisesForPreset(preset);
        assertEquals(2, plan.size());
        assertEquals(5, plan.get(0).getOrderIndex());
        assertEquals(6, plan.get(1).getOrderIndex());
    }

    @Test public void deletingThenAppendingKeepsPresetAndSessionOrderDense() {
        PresetExercise first = repo.presets.getExercisesForPreset(preset).get(0);
        assertTrue(repo.presets.deletePresetExercise(first.getId()));
        long appended = repo.presets.appendPresetExercise(preset, first.getExerciseId());
        List<PresetExercise> plan = repo.presets.getExercisesForPreset(preset);
        assertEquals(0, plan.get(0).getOrderIndex());
        assertEquals(1, plan.get(1).getOrderIndex());
        assertEquals(appended, plan.get(1).getId());

        long session = repo.sessions.startSession(preset, "1000");
        List<SessionExercise> original = repo.sessions.getExercisesForSession(session);
        assertTrue(repo.sessions.deleteSessionExercise(original.get(0).getId()));
        long last = repo.sessions.appendSessionExercise(session, null, "Extra", "Brust");
        List<SessionExercise> exercises = repo.sessions.getExercisesForSession(session);
        assertEquals(original.get(1).getId(), exercises.get(0).getId());
        assertEquals(0, exercises.get(0).getOrderIndex());
        assertEquals(last, exercises.get(1).getId());
        assertEquals(1, exercises.get(1).getOrderIndex());
        assertEquals(2, repo.presets.getExercisesForPreset(preset).size());
    }

    @Test public void oldDuplicatesUseStableIdsAndAreRepairedOnAppend() {
        List<PresetExercise> before = repo.presets.getExercisesForPreset(preset);
        db.execSQL("UPDATE preset_exercise SET order_index=7");
        long session = repo.sessions.startSession(preset, "1000");
        List<SessionExercise> copy = repo.sessions.getExercisesForSession(session);
        for (int i = 0; i < 2; i++) {
            assertEquals(before.get(i).getExerciseId(), copy.get(i).getExerciseId().longValue());
            assertEquals(i, copy.get(i).getOrderIndex());
        }
        long last = repo.presets.appendPresetExercise(preset, before.get(0).getExerciseId());
        List<PresetExercise> repaired = repo.presets.getExercisesForPreset(preset);
        assertEquals(last, repaired.get(2).getId());
        for (int i = 0; i < 3; i++) assertEquals(i, repaired.get(i).getOrderIndex());
    }

    @Test public void failedReindexRestoresDeletedExerciseAndItsSets() {
        long session = repo.sessions.startSession(preset, "1000");
        long first = repo.sessions.getExercisesForSession(session).get(0).getId();
        long set = repo.sets.insertWorkoutSet(new WorkoutSet(first, 1, 10, 20.0, true));
        db.execSQL("CREATE TRIGGER fail BEFORE UPDATE OF order_index ON session_exercise "
                + "BEGIN SELECT RAISE(IGNORE); END");
        assertFalse(repo.sessions.deleteSessionExercise(first));
        assertEquals(2, repo.sessions.getExercisesForSession(session).size());
        assertEquals(set, repo.sets.getSetsForSessionExercise(first).get(0).getId());
    }
}
