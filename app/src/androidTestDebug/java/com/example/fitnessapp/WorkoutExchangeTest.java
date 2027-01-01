package com.example.fitnessapp;

import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutExchange;
import com.example.fitnessapp.storage.WorkoutExchange.Upload;
import com.example.fitnessapp.storage.WorkoutConflict;
import com.example.fitnessapp.storage.WorkoutConflict.Choice;
import com.example.fitnessapp.storage.WorkoutProfiles;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.storage.WorkoutSyncRepository.Change;
import com.example.fitnessapp.storage.WorkoutSyncRepository.Operation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.UUID;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WorkoutExchangeTest implements WorkoutExchange.Api {
    private final TestDatabaseContext context = new TestDatabaseContext(
            InstrumentationRegistry.getInstrumentation().getTargetContext());
    private final UUID account = UUID.randomUUID();
    private WorkoutDbHelper helper;
    private SQLiteDatabase db;
    private WorkoutRepository repo;
    private JSONObject remote;
    private Change sent;
    private boolean offline, conflict, omit;
    private int gets;
    private Runnable duringFetch = () -> {};

    @Before public void setup() {
        assertTrue(WorkoutProfiles.enter(context, account, WorkoutProfiles.Choice.KEEP_SEPARATE));
        helper = new WorkoutDbHelper(context);
        db = helper.getWritableDatabase();
        repo = new WorkoutRepository(context);
    }

    @After public void cleanup() {
        repo.close();
        helper.close();
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
        context.deleteDatabase(WorkoutProfiles.databaseFor(account));
        WorkoutProfiles.selection(context).edit().clear().commit();
    }

    @Override public JSONArray list(int offset) throws JSONException {
        JSONArray page = new JSONArray();
        if (remote != null && !omit) page.put(new JSONObject(remote.getJSONObject("workout").toString())
                .put("version", remote.getLong("version")));
        return page;
    }

    @Override public JSONObject get(UUID id) {
        gets++;
        duringFetch.run();
        return remote;
    }

    @Override public Upload send(Change change, JSONObject payload) throws IOException, JSONException {
        sent = change;
        if (offline) throw new IOException();
        if (conflict) return Upload.CONFLICT;
        remote = payload == null ? null : new JSONObject().put("workout", payload).put("version", change.serverVersion + 1);
        return Upload.ACCEPTED;
    }

    private boolean sync() throws Exception {
        return new WorkoutExchange(context, account, this, () -> false).run();
    }

    private long workout() {
        long id = repo.sessions.startSession(null, "1000");
        long exercise = repo.sessions.appendSessionExercise(id, null, "Dips", "Brust");
        repo.sets.insertWorkoutSet(new WorkoutSet(exercise, 1, 8, 12.5, true));
        repo.sessions.completeSession(id, "2000");
        return id;
    }

    private long number(String sql) {
        return DatabaseUtils.longForQuery(db, sql, null);
    }

    @Test public void retriesSameIdAndSendsVersionedUpdatesAndDeletes() throws Exception {
        workout();
        offline = true;
        try { sync(); fail(); } catch (IOException expected) { }
        UUID id = sent.workoutId;
        assertEquals(1, repo.sync.pending(10).size());
        offline = false;
        assertTrue(sync());
        assertEquals(id, sent.workoutId);
        assertEquals(Operation.CREATE, sent.operation);
        db.execSQL("UPDATE exercise_set SET note='Pause'");
        assertTrue(sync());
        assertEquals(Operation.UPDATE, sent.operation);
        assertEquals(1, sent.serverVersion);
        assertEquals("Pause", remote.getJSONObject("workout").getJSONArray("exercises").getJSONObject(0)
                .getJSONArray("sets").getJSONObject(0).getString("note"));
        db.execSQL("DELETE FROM workout_session");
        assertTrue(sync());
        assertEquals(Operation.DELETE, sent.operation);
        assertEquals(2, sent.serverVersion);
        assertTrue(repo.sync.pending(10).isEmpty());
    }

    @Test public void downloadsSnapshotOnceAndConfirmsMissingRowsBeforeRemoval() throws Exception {
        workout();
        sync();
        db.execSQL("UPDATE workout_session SET server_version=0");
        db.execSQL("DELETE FROM workout_session");
        remote.getJSONObject("workout").put("presetName", "Push");
        sync();
        sync();
        assertEquals(1, gets);
        assertEquals(1, number("SELECT COUNT(*) FROM exercise_set WHERE weight=12.5 AND reps=8 AND is_completed=1"));
        assertEquals(1, number("SELECT COUNT(*) FROM workout_session WHERE preset_snapshot='Push'"));
        assertTrue(repo.sync.pending(1).isEmpty());
        omit = true;
        sync();
        assertEquals(2, gets);
        assertEquals(1, number("SELECT COUNT(*) FROM workout_session"));
        remote = null;
        sync();
        assertEquals(0, number("SELECT COUNT(*) FROM exercise_set"));
        assertTrue(repo.sync.pending(1).isEmpty());
    }

    @Test public void lostPutResponseAcknowledgesOnlyIdenticalNextVersion() throws Exception {
        workout();
        sync();
        db.execSQL("UPDATE exercise_set SET reps=11");
        remote.put("version", 2);
        remote.getJSONObject("workout").put("presetName", JSONObject.NULL).getJSONArray("exercises")
                .getJSONObject(0).getJSONArray("sets").getJSONObject(0).put("reps", 11);
        conflict = true;
        assertTrue(sync());
        assertTrue(repo.sync.pending(1).isEmpty());
        assertEquals(2, number("SELECT server_version FROM workout_session"));
        db.execSQL("UPDATE exercise_set SET reps=15");
        remote.put("version", 3);
        assertFalse(sync());
        assertEquals(1, repo.sync.pending(1).size());
    }

    @Test public void concurrentEditAndConflictNeverOverwriteLocalData() throws Exception {
        workout();
        sync();
        remote.put("version", 2);
        duringFetch = () -> db.execSQL("UPDATE exercise_set SET reps=12");
        sync();
        duringFetch = () -> {};
        conflict = true;
        assertFalse(sync());
        assertEquals(12, number("SELECT reps FROM exercise_set"));
        assertEquals(1, repo.sync.pending(1).size());
    }

    private WorkoutConflict dispute() throws Exception {
        conflict = true;
        WorkoutExchange pass = new WorkoutExchange(context, account, this, () -> false);
        assertFalse(pass.run());
        assertNotNull(pass.conflict);
        return pass.conflict;
    }

    private WorkoutConflict editBoth() throws Exception {
        workout();
        sync();
        db.execSQL("UPDATE exercise_set SET reps=12");
        remote.put("version", 3);
        return dispute();
    }

    @Test public void deviceChoiceRetriesAgainstComparedVersionOnly() throws Exception {
        WorkoutConflict item = editBoth();
        assertTrue(item.resolve(context, Choice.DEVICE));
        assertFalse(item.resolve(context, Choice.SERVER));
        assertEquals(3, repo.sync.pending(1).get(0).serverVersion);
        assertEquals(12, number("SELECT reps FROM exercise_set"));
        conflict = false;
        assertTrue(sync());
        assertEquals(Operation.UPDATE, sent.operation);
        assertEquals(4, remote.getLong("version"));
        assertTrue(repo.sync.pending(1).isEmpty());
    }

    @Test public void serverChoiceReplacesNestedRowsWithoutEcho() throws Exception {
        WorkoutConflict item = editBoth();
        assertTrue(item.resolve(context, Choice.SERVER));
        assertEquals(8, number("SELECT reps FROM exercise_set"));
        assertEquals(3, number("SELECT server_version FROM workout_session"));
        assertTrue(repo.sync.pending(1).isEmpty());
        assertFalse(item.resolve(context, Choice.DEVICE));
    }

    @Test public void oldDecisionCannotReplaceNewEditsRestoresOrGuestData() throws Exception {
        WorkoutConflict item = editBoth();
        db.execSQL("UPDATE exercise_set SET reps=18");
        assertFalse(item.resolve(context, Choice.SERVER));
        item = dispute();
        db.execSQL("UPDATE sync_context SET generation=generation+1");
        assertFalse(item.resolve(context, Choice.DEVICE));
        item = dispute();
        WorkoutProfiles.guest(context);
        assertFalse(item.resolve(context, Choice.SERVER));
        assertEquals(18, number("SELECT reps FROM exercise_set"));
    }

    @Test public void remoteDeletionCanBeAcceptedOrRecoveredWithNewIdentity() throws Exception {
        editBoth();
        UUID old = sent.workoutId;
        remote = null;
        assertTrue(dispute().resolve(context, Choice.DEVICE));
        Change recovered = repo.sync.pending(1).get(0);
        assertNotEquals(old, recovered.workoutId);
        assertEquals(Operation.CREATE, recovered.operation);
        assertEquals(12, number("SELECT reps FROM exercise_set"));
        assertEquals(1, number("SELECT COUNT(*) FROM workout_session"));
        assertTrue(dispute().resolve(context, Choice.SERVER));
        assertEquals(0, number("SELECT COUNT(*) FROM exercise_set"));
        assertTrue(repo.sync.pending(1).isEmpty());
    }

    @Test public void localDeletionCanBeCancelledOrConfirmedForNewVersion() throws Exception {
        editBoth();
        db.execSQL("DELETE FROM workout_session");
        assertTrue(dispute().resolve(context, Choice.SERVER));
        assertEquals(8, number("SELECT reps FROM exercise_set"));
        assertTrue(repo.sync.pending(1).isEmpty());
        db.execSQL("DELETE FROM workout_session");
        remote.put("version", 4);
        assertTrue(dispute().resolve(context, Choice.DEVICE));
        Change deletion = repo.sync.pending(1).get(0);
        assertEquals(Operation.DELETE, deletion.operation);
        assertEquals(4, deletion.serverVersion);
    }

    @Test public void identicalRestoredSnapshotAdoptsLatestVersionWithoutReplacingRows() throws Exception {
        long session = workout();
        sync();
        db.execSQL("UPDATE workout_session SET synced_revision=0,server_version=0");
        remote.put("version", 7);
        conflict = true;
        assertTrue(sync());
        assertEquals(session, number("SELECT id FROM workout_session WHERE server_version=7"));
        assertTrue(repo.sync.pending(1).isEmpty());
    }

    @Test public void ignoresActiveAndStopsAfterSignOut() throws Exception {
        repo.sessions.startSession(null, "1000");
        sync();
        assertNull(sent);
        WorkoutProfiles.guest(context);
        try { sync(); fail(); } catch (IOException expected) { }
        assertNull(sent);
    }

    @Test public void signOutDuringDownloadDoesNotApplyAnotherAccountResponse() throws Exception {
        workout();
        sync();
        remote.put("version", 2);
        duringFetch = () -> WorkoutProfiles.guest(context);
        try { sync(); fail(); } catch (IOException expected) { }
        assertEquals(1, number("SELECT server_version FROM workout_session"));
    }

    @Test public void restoreDuringDownloadInvalidatesResponse() throws Exception {
        workout();
        sync();
        remote.put("version", 2);
        duringFetch = () -> db.execSQL("UPDATE sync_context SET generation=generation+1");
        try { sync(); fail(); } catch (IOException expected) { }
        assertEquals(1, number("SELECT server_version FROM workout_session"));
    }
}
