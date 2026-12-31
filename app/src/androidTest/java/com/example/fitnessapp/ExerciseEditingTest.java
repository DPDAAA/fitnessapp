package com.example.fitnessapp;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.fitnessapp.model.Exercise;
import com.example.fitnessapp.model.PresetExercise;
import com.example.fitnessapp.model.SessionExercise;
import com.example.fitnessapp.model.WorkoutPreset;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutRepository;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ExerciseEditingTest {
    @Test
    public void catalogEditUpdatesAllPresetsButPreservesStartedSessions() {
        // Use an isolated fixture database, never the user's application database.
        Context context = new TestDatabaseContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
        assertNotEquals(context.getDatabasePath(WorkoutDbHelper.DATABASE_NAME),
                InstrumentationRegistry.getInstrumentation().getTargetContext().getDatabasePath(WorkoutDbHelper.DATABASE_NAME));
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
        WorkoutRepository repo = new WorkoutRepository(context);
        try {
            long exerciseId = repo.exercises.insertExercise(new Exercise("Rudern", "Brust"));
            long firstPreset = repo.presets.insertPreset(new WorkoutPreset("A", "1000"));
            long secondPreset = repo.presets.insertPreset(new WorkoutPreset("B", "1000"));
            repo.presets.insertPresetExercise(new PresetExercise(0, firstPreset, exerciseId, 0, "", ""));
            repo.presets.insertPresetExercise(new PresetExercise(0, secondPreset, exerciseId, 0, "", ""));
            long sessionId = repo.sessions.startSession(firstPreset, "1000");
            assertTrue(sessionId > 0);

            assertEquals(1, repo.exercises.updateExercise(new Exercise(exerciseId, "Kabelrudern", "Rücken")));
            for (long presetId : new long[]{firstPreset, secondPreset}) {
                PresetExercise edited = repo.presets.getExercisesForPreset(presetId).get(0);
                assertEquals(exerciseId, edited.getExerciseId());
                assertEquals("Kabelrudern", edited.getName());
                assertEquals("Rücken", edited.getMuscleGroup());
            }
            SessionExercise snapshot = repo.sessions.getExercisesForSession(sessionId).get(0);
            assertEquals("Rudern", snapshot.getName());
            assertEquals("Brust", snapshot.getMuscleGroup());
            repo.sessions.completeSession(sessionId, "2000");
            long nextSession = repo.sessions.startSession(secondPreset, "3000");
            assertEquals("Rücken", repo.sessions.getExercisesForSession(nextSession).get(0).getMuscleGroup());
            assertEquals("Brust", repo.sessions.getExercisesForSession(sessionId).get(0).getMuscleGroup());
        } finally {
            repo.close();
            context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
        }
    }
}
