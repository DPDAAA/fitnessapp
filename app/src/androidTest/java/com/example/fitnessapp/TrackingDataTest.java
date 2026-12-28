package com.example.fitnessapp;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.fitnessapp.model.*;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutRepository;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TrackingDataTest {
    private Context context;
    private WorkoutRepository repo;

    @Before public void setup() {
        context = new TestDatabaseContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
        assertNotEquals(context.getDatabasePath(WorkoutDbHelper.DATABASE_NAME),
                InstrumentationRegistry.getInstrumentation().getTargetContext().getDatabasePath(WorkoutDbHelper.DATABASE_NAME));
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
    }
    @After public void cleanup() {
        if (repo != null) repo.close();
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
    }

    @Test public void migrationFromV3PreservesSetAndAddsEmptyNote() {
        try (SQLiteDatabase db = context.openOrCreateDatabase(WorkoutDbHelper.DATABASE_NAME, Context.MODE_PRIVATE, null)) {
            db.execSQL("CREATE TABLE exercise_set (id INTEGER PRIMARY KEY AUTOINCREMENT, session_exercise_id INTEGER NOT NULL, set_number INTEGER NOT NULL, reps INTEGER, weight REAL, is_completed INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("INSERT INTO exercise_set VALUES (7, 4, 2, 10, 42.5, 1)");
            db.setVersion(3);
        }
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            assertEquals(4, db.getVersion());
            try (Cursor c = db.rawQuery("SELECT id, reps, weight, is_completed, note FROM exercise_set", null)) {
                assertTrue(c.moveToFirst());
                assertEquals(7, c.getInt(0));
                assertEquals(10, c.getInt(1));
                assertEquals(42.5, c.getDouble(2), 0.001);
                assertEquals(1, c.getInt(3));
                assertEquals("", c.getString(4));
            }
        }
        try (WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            assertEquals(4, helper.getWritableDatabase().getVersion());
        }
    }

    @Test public void noteSurvivesSetEditsAndReopeningAndCanBeRemoved() {
        repo = new WorkoutRepository(context);
        long session = repo.startSession(null, "1000");
        long exercise = repo.insertSessionExercise(new SessionExercise(session, null, "Rudern", "Rücken", 0));
        WorkoutSet set = new WorkoutSet(exercise, 1, 10, 30.0, false);
        set.setId(repo.insertWorkoutSet(set));
        assertEquals(1, repo.updateWorkoutSetNote(set.getId(), "Enger Griff\nSitz 3"));
        set.setCompleted(true);
        set.setWeight(35.0);
        repo.updateWorkoutSet(set); // This object intentionally still has the old empty note.
        repo.close();
        repo = new WorkoutRepository(context);
        assertEquals("Enger Griff\nSitz 3", repo.getSetsForSessionExercise(exercise).get(0).getNote());
        repo.completeSession(session, "2000");
        assertEquals("Enger Griff\nSitz 3", repo.getExerciseProgressAdvanced(null, "Rudern").get(0).getCompletedSets().get(0).getNote());
        repo.updateWorkoutSetNote(set.getId(), "");
        assertEquals("", repo.getSetsForSessionExercise(exercise).get(0).getNote());
    }

    @Test public void statisticsExcludeActiveAndUncheckedSetsAndRespectBounds() {
        repo = new WorkoutRepository(context);
        long session = repo.startSession(null, "1000");
        long exercise = repo.insertSessionExercise(new SessionExercise(session, null, "Rudern", "Rücken", 0));
        repo.insertWorkoutSet(new WorkoutSet(exercise, 1, 10, 20.0, true));
        repo.insertWorkoutSet(new WorkoutSet(exercise, 2, 8, null, true));
        repo.insertWorkoutSet(new WorkoutSet(exercise, 3, 12, 0.0, true));
        repo.insertWorkoutSet(new WorkoutSet(exercise, 4, 99, 999.0, false));
        repo.completeSession(session, "3000");
        long empty = repo.startSession(null, "2000");
        repo.completeSession(empty, "");
        long active = repo.startSession(null, "2500");
        long activeExercise = repo.insertSessionExercise(new SessionExercise(active, null, "Test", "Brust", 0));
        repo.insertWorkoutSet(new WorkoutSet(activeExercise, 1, 99, 999.0, true));

        PeriodStats stats = repo.getPeriodStats(1000, 3000);
        assertEquals(2, stats.workouts);
        assertEquals(3, stats.sets);
        assertEquals(30, stats.reps);
        assertEquals(200, stats.volume, 0.001);
        assertEquals(2, stats.volumeSets);
        assertEquals(2000, stats.averageDurationMs());
        assertEquals(1.5, stats.averageSets(), 0.001);
        assertEquals(0, repo.getPeriodStats(0, 1000).workouts);
        assertEquals(1, repo.getPeriodStats(2000, 3000).workouts);
        assertEquals(1, repo.getMuscleGroupStats(1000, 3000).size());
        assertEquals(100, repo.getMuscleGroupStats(1000, 3000).get(0).getSetPercentage(), 0.001);
    }

    @Test public void exerciseHistoryCombinesRepeatedExerciseAndSurvivesRename() {
        repo = new WorkoutRepository(context);
        long id = repo.insertExercise(new Exercise("Rudern", "Rücken"));
        long session = repo.startSession(null, "1000");
        long first = repo.insertSessionExercise(new SessionExercise(session, id, "Rudern", "Rücken", 0));
        long second = repo.insertSessionExercise(new SessionExercise(session, id, "Rudern", "Rücken", 1));
        repo.insertWorkoutSet(new WorkoutSet(first, 1, 10, 20.0, true));
        repo.insertWorkoutSet(new WorkoutSet(second, 1, 8, 25.0, true));
        repo.completeSession(session, "2000");
        repo.updateExercise(new Exercise(id, "Kabelrudern", "Rücken"));
        assertEquals(1, repo.getTrainedExercisesAdvanced().size());
        assertEquals("Kabelrudern", repo.getTrainedExercisesAdvanced().get(0).getName());
        java.util.List<ExerciseProgressEntry> entries = repo.getExerciseProgressAdvanced(id, "Kabelrudern");
        assertEquals(1, entries.size());
        assertEquals(2, entries.get(0).getCompletedSets().size());
        assertEquals(400, entries.get(0).getVolume(), 0.001);
    }

    @Test public void durationLimitDoesNotExcludeWorkoutsOrVolume() {
        repo = new WorkoutRepository(context);
        long preset = repo.insertPreset(new WorkoutPreset("Push", "1000"));
        long first = repo.startSession(preset, "1000");
        repo.completeSession(first, "9001000");
        long second = repo.startSession(null, "10000000");
        long exercise = repo.insertSessionExercise(new SessionExercise(second, null, "Test", "Brust", 0));
        repo.insertWorkoutSet(new WorkoutSet(exercise, 1, 10, 25.0, true));
        repo.completeSession(second, "19000001");

        PeriodStats stats = repo.getPeriodStats(0, 20000000);
        assertEquals(2, stats.workouts);
        assertEquals(1, stats.timedWorkouts);
        assertEquals(9000000L, stats.averageDurationMs());
        assertEquals(250, stats.volume, 0.001);
        assertEquals(0, repo.getPeriodStats(10000000, 20000000).timedWorkouts);
        assertEquals("Push", repo.getSessionSummaryById(first).getPresetName());
        assertNull(repo.getCompletedSessionsForTimeRange(0, 20000000).get(0).getPresetName());
        WeeklyVolume week = repo.getWeeklyVolumesAdvanced(new long[]{0}, new String[]{"KW1"}).get(0);
        assertEquals(1, week.getVolumeSets());
        assertEquals(250, week.getVolume(), 0.001);
    }

    @Test public void deletingMiddleSetRenumbersRemainingSetsAndSkipsEmptyHistory() {
        repo = new WorkoutRepository(context);
        long session = repo.startSession(null, "1000");
        long exercise = repo.insertSessionExercise(new SessionExercise(session, null, "Rudern", "Rücken", 0));
        repo.insertWorkoutSet(new WorkoutSet(exercise, 1, 10, 25.0, true));
        long middle = repo.insertWorkoutSet(new WorkoutSet(exercise, 2, 8, 30.0, false));
        long last = repo.insertWorkoutSet(new WorkoutSet(exercise, 3, 6, 32.5, true));
        repo.deleteWorkoutSet(middle);
        repo.deleteWorkoutSet(middle);
        assertEquals(2, repo.countCompletedSets(session));
        assertEquals(2, repo.getSetsForSessionExercise(exercise).get(1).getSetNumber());
        repo.completeSession(session, "2000");
        long empty = repo.startSession(null, "3000");
        repo.insertSessionExercise(new SessionExercise(empty, null, "Rudern", "Rücken", 0));
        repo.completeSession(empty, "4000");
        assertEquals(last, repo.getPreviousSetsForExercise(null, "Rudern").get(1).getId());
    }

    @Test public void copiedSetsAreOpenAndDoNotDuplicateOrCopyNotes() {
        repo = new WorkoutRepository(context);
        long session = repo.startSession(null, "1000");
        long exercise = repo.insertSessionExercise(new SessionExercise(session, null, "Rudern", "Rücken", 0));
        WorkoutSet source = new WorkoutSet(3, 5, 2, 8, 42.5, true, "Alte Notiz");
        java.util.List<WorkoutSet> history = java.util.Arrays.asList(source, source);
        assertTrue(repo.copyPreviousSets(exercise, history));
        assertFalse(repo.copyPreviousSets(exercise, history));
        assertEquals(0, repo.countCompletedSets(session));
        java.util.List<WorkoutSet> drafts = repo.getSetsForSessionExercise(exercise);
        assertEquals(2, drafts.size());
        assertEquals(1, drafts.get(0).getSetNumber());
        assertEquals("", drafts.get(0).getNote());
        assertEquals(42.5, drafts.get(1).getWeight(), 0.001);
        assertEquals(Integer.valueOf(8), drafts.get(1).getReps());
    }
}
