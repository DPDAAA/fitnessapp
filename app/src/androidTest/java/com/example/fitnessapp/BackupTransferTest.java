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
                long preset = repo.insertPreset(new WorkoutPreset("Push", "1000"));
                long session = repo.startSession(preset, "1000");
                exercise = repo.insertSessionExercise(new SessionExercise(session, null, "Dips", "Brust", 0));
                WorkoutSet set = new WorkoutSet(exercise, 1, 8, 12.5, true);
                set.setNote("Ruhig absenken");
                repo.insertWorkoutSet(set);
                repo.completeSession(session, "2000");
            }
            ByteArrayOutputStream archive = new ByteArrayOutputStream();
            BackupManager.BackupResult exported = new BackupManager(oldApp).createBackup(archive, 1, 0, 1);
            assertTrue(exported.message, exported.success);
            try (WorkoutRepository repo = new WorkoutRepository(newApp)) {
                assertEquals(0, repo.getWorkoutCount());
            }
            BackupManager importer = new BackupManager(newApp);
            BackupManager.RestoreMetadata meta = importer.inspectBackup(new ByteArrayInputStream(archive.toByteArray()));
            assertTrue(meta.message, meta.valid);
            // Keep the instrumentation host's actual preferences untouched.
            BackupManager.BackupResult restored = importer.executeRestore(null);
            assertTrue(restored.message, restored.success);
            try (WorkoutRepository repo = new WorkoutRepository(newApp)) {
                assertEquals(1, repo.getWorkoutCount());
                assertEquals("Push", repo.getCompletedSessionsSummary().get(0).getPresetName());
                assertEquals("Ruhig absenken", repo.getSetsForSessionExercise(exercise).get(0).getNote());
                assertEquals(100.0, repo.getPeriodStats(0, 3000).volume, 0.001);
            }
        } finally {
            oldApp.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
            newApp.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
            cache.delete();
        }
    }
}
