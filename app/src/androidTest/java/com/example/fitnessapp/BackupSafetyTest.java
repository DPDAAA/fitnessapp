package com.example.fitnessapp;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.fitnessapp.model.WorkoutPreset;
import com.example.fitnessapp.storage.BackupDatabase;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.util.BackupManager;
import com.example.fitnessapp.util.SettingsManager;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class BackupSafetyTest {
    private Context source, target;
    private BackupManager importer;
    private byte[] archive;

    @Before public void setup() {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        source = new TestDatabaseContext(app);
        target = new TestDatabaseContext(app);
        importer = new BackupManager(target);
        new SettingsManager(source).setKeepScreenOnEnabled(true);
        try (WorkoutRepository repo = new WorkoutRepository(source)) {
            repo.presets.insertPreset(new WorkoutPreset("Neu", "1"));
            repo.sessions.completeSession(repo.sessions.startSession(null, "1000"), "2000");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(new BackupManager(source).createBackup(out).success);
        archive = out.toByteArray();
    }

    @After public void cleanup() {
        source.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
        target.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
    }

    private BackupManager.RestoreMetadata inspect() {
        BackupManager.RestoreMetadata preview = importer.inspectBackup(new ByteArrayInputStream(archive));
        assertTrue(preview.message, preview.valid);
        return preview;
    }

    @Test public void failedInsertPreservesOriginalDataAndAllowsRetry() {
        try (WorkoutRepository openReader = new WorkoutRepository(target);
             WorkoutDbHelper helper = new WorkoutDbHelper(target)) {
            long id = openReader.presets.insertPreset(new WorkoutPreset("Original", "2"));
            SQLiteDatabase db = helper.getWritableDatabase();
            db.execSQL("CREATE TRIGGER fail_import BEFORE INSERT ON workout_session " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated failure'); END");
            assertFalse(importer.executeRestore(inspect()).success);
            assertEquals("Original", openReader.presets.getPresetById(id).getName());
            assertEquals(0, openReader.statistics.getPeriodStats(0, Long.MAX_VALUE).workouts);
            assertFalse(new SettingsManager(target).isKeepScreenOnEnabled());
            db.execSQL("DROP TRIGGER fail_import");
            BackupManager.RestoreMetadata preview = inspect();
            assertTrue(importer.executeRestore(preview).success);
            assertFalse(importer.executeRestore(preview).success);
            assertEquals(1, openReader.statistics.getPeriodStats(0, Long.MAX_VALUE).workouts);
            assertEquals("Neu", openReader.presets.getAllPresets().get(0).getName());
            assertTrue(new SettingsManager(target).isKeepScreenOnEnabled());
        }
    }

    @Test public void activeWorkoutStartedAfterPreviewBlocksRestore() {
        BackupManager.RestoreMetadata preview = inspect();
        try (WorkoutRepository repo = new WorkoutRepository(target)) {
            long id = repo.sessions.startSession(null, "2000");
            assertFalse(importer.executeRestore(preview).success);
            assertEquals(id, repo.sessions.getActiveSession().getId());
            assertFalse(importer.createBackup(new ByteArrayOutputStream()).success);
        }
    }

    @Test public void rejectsUnrelatedSchemaAndVersionMismatch() throws IOException {
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            db.execSQL("CREATE TABLE unrelated (id INTEGER)");
            db.setVersion(4);
            try {
                BackupDatabase.validate(db, 4);
                fail("Unrelated database accepted");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("Tabelle") || expected.getMessage().contains("tabelle"));
            }
        }
        try (WorkoutDbHelper helper = new WorkoutDbHelper(source)) {
            try {
                BackupDatabase.validate(helper.getWritableDatabase(), 3);
                fail("Version mismatch accepted");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("Version") || expected.getMessage().contains("version"));
            }
        }
    }
}
