package com.example.fitnessapp;

import android.content.Context;
import android.content.ContextWrapper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.fitnessapp.model.SessionExercise;
import com.example.fitnessapp.model.WorkoutPreset;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.util.BackupManager;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class BackupTransferTest {
    @Test public void backupMovesHistoryAndNotesBetweenSeparateDatabases() {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context oldApp = new TestDatabaseContext(app);
        File cache = new File(app.getCacheDir(), "backup-test-" + UUID.randomUUID());
        assertTrue(cache.mkdir());
        Context newApp = new TestDatabaseContext(new ContextWrapper(app) {
            @Override public File getCacheDir() { return cache; }
        });
        try {
            long exercise;
            try (WorkoutRepository repo = new WorkoutRepository(oldApp)) {
                long preset = repo.presets.insertPreset(new WorkoutPreset("Push", "1000"));
                long session = repo.sessions.startSession(preset, "1000");
                exercise = repo.sessions.insertSessionExercise(new SessionExercise(session, null, "Dips", "Brust", 0));
                WorkoutSet set = new WorkoutSet(exercise, 1, 8, 12.5, true);
                set.setNote("Ruhig absenken");
                repo.sets.insertWorkoutSet(set);
                repo.sessions.completeSession(session, "2000");
            }
            ByteArrayOutputStream archive = new ByteArrayOutputStream();
            BackupManager.BackupResult exported = new BackupManager(oldApp).createBackup(archive);
            assertTrue(exported.message, exported.success);
            try (WorkoutRepository repo = new WorkoutRepository(newApp)) {
                assertEquals(0, repo.sessions.getWorkoutCount());
            }
            BackupManager importer = new BackupManager(newApp);
            BackupManager.RestoreMetadata meta = importer.inspectBackup(new ByteArrayInputStream(archive.toByteArray()));
            assertTrue(meta.message, meta.valid);
            BackupManager.BackupResult restored = importer.executeRestore(meta);
            assertTrue(restored.message, restored.success);
            try (WorkoutRepository repo = new WorkoutRepository(newApp)) {
                assertEquals(1, repo.sessions.getWorkoutCount());
                assertEquals("Push", repo.sessions.getCompletedSessionsSummary().get(0).getPresetName());
                assertEquals("Ruhig absenken", repo.sets.getSetsForSessionExercise(exercise).get(0).getNote());
                assertEquals(100.0, repo.statistics.getPeriodStats(0, 3000).volume, 0.001);
            }
        } finally {
            oldApp.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
            newApp.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
            cache.delete();
        }
    }
}
