package com.example.fitnessapp;

import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.fitnessapp.model.WorkoutPreset;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutProfiles;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.storage.WorkoutSyncRepository.Change;
import com.example.fitnessapp.util.BackupManager;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.UUID;

import static com.example.fitnessapp.storage.WorkoutSyncRepository.Operation.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WorkoutSyncTest {
    private final TestDatabaseContext context = new TestDatabaseContext(
            InstrumentationRegistry.getInstrumentation().getTargetContext());
    private final UUID account = UUID.randomUUID();

    @After public void cleanup() {
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
        context.deleteDatabase("fitness_" + account + ".db");
        WorkoutProfiles.selection(context).edit().clear().commit();
    }

    private WorkoutRepository login() {
        assertTrue(WorkoutProfiles.enter(context, account, WorkoutProfiles.Choice.MOVE));
        return new WorkoutRepository(context);
    }

    private Change only(WorkoutRepository repo) {
        List<Change> pending = repo.sync.pending(10);
        assertEquals(1, pending.size());
        return pending.get(0);
    }

    @Test public void guestTransferKeepsIdAndOldProfileCannotAcknowledge() {
        UUID id;
        try (WorkoutRepository guest = new WorkoutRepository(context);
             WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            guest.sessions.startSession(null, "1000");
            assertTrue(guest.sync.pending(10).isEmpty());
            id = UUID.fromString(DatabaseUtils.stringForQuery(helper.getReadableDatabase(),
                    "SELECT sync_id FROM workout_session", null));
        }
        try (WorkoutRepository repo = login()) {
            Change sent = only(repo);
            assertEquals(id, sent.workoutId);
            assertEquals(CREATE, sent.operation);
            WorkoutProfiles.guest(context);
            assertTrue(repo.sync.pending(10).isEmpty());
            assertFalse(repo.sync.acknowledgeWrite(sent, 1));
        }
        try (WorkoutRepository repo = login()) {
            assertEquals(id, only(repo).workoutId);
        }
    }

    @Test public void readyCountIncludesCompletedWorkoutsAndDeletesButNotActiveSessions() {
        try (WorkoutRepository repo = login(); WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            long first = repo.sessions.startSession(null, "1000");
            assertEquals(0, repo.sync.readyCount());
            repo.sessions.completeSession(first, "2000");
            assertEquals(1, repo.sync.readyCount());
            assertTrue(repo.sync.acknowledgeWrite(only(repo), 1));
            assertEquals(0, repo.sync.readyCount());
            helper.getWritableDatabase().delete("workout_session", "id=?", new String[]{Long.toString(first)});
            assertEquals(1, repo.sync.readyCount());
            long second = repo.sessions.startSession(null, "3000");
            repo.sessions.completeSession(second, "4000");
            assertEquals(2, repo.sync.readyCount());
            WorkoutProfiles.guest(context);
            assertEquals(0, repo.sync.readyCount());
        }
    }

    @Test public void acknowledgementNeverSwallowsConcurrentSetEdits() {
        try (WorkoutRepository repo = login()) {
            long session = repo.sessions.startSession(null, "1000");
            long exercise = repo.sessions.appendSessionExercise(session, null, "Dips", "Brust");
            long set = repo.sets.insertWorkoutSet(new WorkoutSet(exercise, 1, 8, 20.0, true));
            Change first = only(repo);
            repo.sets.updateWorkoutSetNote(set, "Pause");
            assertFalse(repo.sync.acknowledgeWrite(first, 7));
            assertTrue(repo.sync.acknowledgeWrite(first, 1));
            assertFalse(repo.sync.acknowledgeWrite(first, 1));
            Change edit = only(repo);
            assertEquals(UPDATE, edit.operation);
            assertEquals(first.workoutId, edit.workoutId);
            assertTrue(edit.revision > first.revision);
            assertEquals(1, edit.serverVersion);
            assertTrue(repo.sync.acknowledgeWrite(edit, 2));
            repo.sets.updateWorkoutSetNote(set, "Pause");
            assertTrue(repo.sync.pending(10).isEmpty());
            assertTrue(repo.sets.deleteWorkoutSet(set));
            assertTrue(repo.sync.acknowledgeWrite(only(repo), 3));
            assertTrue(repo.sessions.deleteSessionExercise(exercise));
            assertTrue(repo.sync.acknowledgeWrite(only(repo), 4));
            repo.sessions.completeSession(session, "2000");
            assertEquals(4, only(repo).serverVersion);
        }
    }

    @Test public void presetRenamesAndTransactionsAffectOnlyRelatedWorkouts() {
        try (WorkoutRepository repo = login(); WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            long preset = repo.presets.insertPreset(new WorkoutPreset("Push", "1000"));
            long session = repo.sessions.startSession(preset, "1000");
            repo.sessions.completeSession(session, "2000");
            repo.sessions.startSession(null, "3000");
            assertEquals(1, repo.sync.pending(1).size());
            for (Change change : repo.sync.pending(10)) assertTrue(repo.sync.acknowledgeWrite(change, 1));
            SQLiteDatabase db = helper.getWritableDatabase();
            db.beginTransaction();
            try {
                db.execSQL("UPDATE workout_session SET end_time='2100' WHERE status=1");
            } finally {
                db.endTransaction();
            }
            assertTrue(repo.sync.pending(10).isEmpty());
            repo.presets.updatePresetName(preset, "Push A");
            assertEquals(session, only(repo).sessionId.longValue());
            assertTrue(repo.sync.acknowledgeWrite(only(repo), 2));
            assertTrue(repo.presets.deletePreset(preset));
            assertEquals(session, only(repo).sessionId.longValue());
        }
    }

    @Test public void deletedServerWorkoutRetainsOnlyIdAndVersionUntilConfirmed() {
        try (WorkoutRepository repo = login(); WorkoutDbHelper helper = new WorkoutDbHelper(context)) {
            repo.sessions.startSession(null, "1000");
            Change created = only(repo);
            assertTrue(repo.sync.acknowledgeWrite(created, 1));
            helper.getWritableDatabase().delete("workout_session", null, null);
            Change deleted = only(repo);
            assertEquals(DELETE, deleted.operation);
            assertEquals(created.workoutId, deleted.workoutId);
            assertNull(deleted.sessionId);
            assertEquals(1, deleted.serverVersion);
            assertTrue(repo.sync.acknowledgeDelete(deleted));
            assertFalse(repo.sync.acknowledgeDelete(deleted));
            repo.sessions.startSession(null, "2000");
            helper.getWritableDatabase().delete("workout_session", null, null);
            assertTrue(repo.sync.pending(10).isEmpty());
        }
    }

    @Test public void lateReplyCannotConfirmAReplacedSnapshot() {
        try (WorkoutRepository repo = login()) {
            long id = repo.sessions.startSession(null, "1000");
            repo.sessions.completeSession(id, "2000");
            BackupManager backups = new BackupManager(context);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertTrue(backups.createBackup(out).success);
            assertTrue(backups.executeRestore(backups.inspectBackup(new ByteArrayInputStream(out.toByteArray()))).success);
            Change sent = only(repo);
            assertTrue(backups.executeRestore(backups.inspectBackup(new ByteArrayInputStream(out.toByteArray()))).success);
            assertEquals(sent.revision, only(repo).revision);
            assertFalse(repo.sync.acknowledgeWrite(sent, 1));
            assertTrue(repo.sync.acknowledgeWrite(only(repo), 1));
        }
    }

    @Test public void restorePreservesUuidButNeverImportsServerAcknowledgementsOrDeletes() {
        try (WorkoutRepository repo = login()) {
            long id = repo.sessions.startSession(null, "1000");
            repo.sessions.completeSession(id, "2000");
            Change first = only(repo);
            assertTrue(repo.sync.acknowledgeWrite(first, 1));
            BackupManager backups = new BackupManager(context);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertTrue(backups.createBackup(out).success);
            long extra = repo.sessions.startSession(null, "3000");
            repo.sessions.completeSession(extra, "4000");
            assertTrue(repo.sync.acknowledgeWrite(only(repo), 1));
            for (int attempt = 0; attempt < 2; attempt++) {
                BackupManager.RestoreMetadata preview = backups.inspectBackup(new ByteArrayInputStream(out.toByteArray()));
                assertTrue(backups.executeRestore(preview).success);
                Change restored = only(repo);
                assertEquals(first.workoutId, restored.workoutId);
                assertEquals(CREATE, restored.operation);
            }
        }
    }
}
