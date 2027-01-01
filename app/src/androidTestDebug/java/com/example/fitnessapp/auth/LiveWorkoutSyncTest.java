package com.example.fitnessapp.auth;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.fitnessapp.TestDatabaseContext;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.storage.WorkoutConflict;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutExchange;
import com.example.fitnessapp.storage.WorkoutProfiles;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.storage.WorkoutSyncRepository.Change;

import net.openid.appauth.TokenResponse;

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
import static org.junit.Assume.assumeTrue;

/** Opt in with -e liveAccount NAME on a disposable emulator and an empty development account. */
@RunWith(AndroidJUnit4.class)
public class LiveWorkoutSyncTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private UUID account;
    private WorkoutApi api;
    private UUID fixture;

    @Before public void connect() throws Exception {
        String expected = InstrumentationRegistry.getArguments().getString("liveAccount");
        assumeTrue("Local backend test disabled", expected != null && !expected.trim().isEmpty());
        KeycloakClient client = new KeycloakClient(app);
        try {
            TokenResponse token = TokenExchange.request(client, new SessionStore(app), null);
            assertNotNull("Sign into the debug app first", token);
            account = client.verifyAccount(token.accessToken);
            assertNotNull("Backend did not accept the session", account);
            assertTrue("Unexpected test account", expected.equals(KeycloakClient.displayUsername(token.accessToken)));
            assertEquals(WorkoutProfiles.databaseFor(account), WorkoutProfiles.current(app));
            api = new WorkoutApi(token.accessToken);
            assertEquals("Use an empty test account", 0, api.list(0).length());
        } finally {
            client.service.dispose();
        }
    }

    /** Separate SQLite files and profile selection for each simulated installation. */
    private final class Device implements AutoCloseable {
        final TestDatabaseContext context = new TestDatabaseContext(app);
        final WorkoutDbHelper helper;
        final SQLiteDatabase db;
        final WorkoutRepository repo;

        Device() {
            assertTrue(WorkoutProfiles.enter(context, account, WorkoutProfiles.Choice.KEEP_SEPARATE));
            helper = new WorkoutDbHelper(context);
            db = helper.getWritableDatabase();
            repo = new WorkoutRepository(context);
        }

        WorkoutExchange exchange() {
            return new WorkoutExchange(context, account, api, () -> false);
        }

        void sync() throws Exception {
            assertTrue(exchange().run());
            assertEquals(0, repo.sync.readyCount());
        }

        long number(String sql) {
            return DatabaseUtils.longForQuery(db, sql, null);
        }

        void note(String text) {
            repo.sets.updateWorkoutSetNote(number("SELECT id FROM exercise_set"), text);
        }

        String note() {
            return DatabaseUtils.stringForQuery(db, "SELECT note FROM exercise_set", null);
        }

        @Override public void close() {
            repo.close();
            helper.close();
            context.deleteDatabase(WorkoutProfiles.databaseFor(account));
            context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
            WorkoutProfiles.selection(context).edit().clear().commit();
        }
    }

    private void prepare(Device device) throws Exception {
        long session = device.repo.sessions.startSession(null, "1750000000000");
        long exercise = device.repo.sessions.appendSessionExercise(session, null, "Bankdrücken", "Brust");
        device.repo.sets.insertWorkoutSet(new WorkoutSet(exercise, 1, 8, 62.5, true));
        fixture = device.repo.sync.pending(1).get(0).workoutId;
        device.sync();
        assertNull("Active sessions must stay local", api.get(fixture));
        device.repo.sessions.completeSession(session, "1750003600000");
        assertEquals(1, device.repo.sync.readyCount());
    }

    @After public void removeFixture() throws Exception {
        if (fixture == null) return;
        JSONObject current = api.get(fixture);
        if (current == null) return;
        // Only this test's generated UUID may be removed, even after a failed assertion.
        try (Device cleanup = new Device()) {
            cleanup.db.execSQL("INSERT INTO deleted_workout(sync_id,server_version) VALUES(?,?)",
                    new Object[]{fixture.toString(), current.getLong("version")});
            Change deletion = cleanup.repo.sync.pending(1).get(0);
            assertEquals(fixture, deletion.workoutId);
            assertEquals(WorkoutExchange.Upload.ACCEPTED, api.send(deletion, null));
            assertNull(api.get(fixture));
        }
    }

    @Test public void twoInstallationsResolveOfflineEditsAndPropagateDeletion() throws Exception {
        try (Device first = new Device(); Device second = new Device()) {
            prepare(first);
            first.sync();
            assertEquals(1, api.get(fixture).getLong("version"));
            second.sync();
            assertEquals(1, second.number("SELECT COUNT(*) FROM exercise_set WHERE reps=8 AND weight=62.5 AND is_completed=1"));
            assertEquals("Bankdrücken", DatabaseUtils.stringForQuery(second.db, "SELECT name FROM session_exercise", null));

            first.note("Schwer");
            second.note("Nächstes Mal erhöhen");
            first.sync();
            WorkoutExchange stale = second.exchange();
            assertFalse(stale.run());
            assertNotNull(stale.conflict);
            assertEquals("Nächstes Mal erhöhen", second.note());
            assertEquals(2, api.get(fixture).getLong("version"));
            assertTrue(stale.conflict.resolve(second.context, WorkoutConflict.Choice.DEVICE));
            second.sync();
            first.sync();
            assertEquals("Nächstes Mal erhöhen", first.note());
            assertEquals(3, api.get(fixture).getLong("version"));

            first.db.delete("workout_session", "sync_id=?", new String[]{fixture.toString()});
            first.sync();
            assertNull(api.get(fixture));
            second.sync();
            assertEquals(0, second.number("SELECT COUNT(*) FROM workout_session"));
            assertEquals(0, second.number("SELECT COUNT(*) FROM exercise_set"));
        }
    }

    @Test public void retriesAfterLostCreateAndUpdateResponsesDoNotDuplicateWrites() throws Exception {
        try (Device first = new Device()) {
            prepare(first);
            loseAcknowledgement(first);
            first.sync();
            assertEquals(1, api.list(0).length());
            assertEquals(1, api.get(fixture).getLong("version"));
            first.note("Pause");
            loseAcknowledgement(first);
            first.sync();
            assertEquals(2, api.get(fixture).getLong("version"));
            assertEquals(2, first.number("SELECT server_version FROM workout_session"));
        }
    }

    private void loseAcknowledgement(Device device) throws Exception {
        WorkoutExchange.Api interrupted = new WorkoutExchange.Api() {
            @Override public JSONArray list(int offset) { throw new AssertionError(); }
            @Override public JSONObject get(UUID id) { throw new AssertionError(); }
            @Override public WorkoutExchange.Upload send(Change change, JSONObject payload) throws IOException, JSONException {
                assertEquals(WorkoutExchange.Upload.ACCEPTED, api.send(change, payload));
                throw new IOException("Simulated lost response");
            }
        };
        try {
            new WorkoutExchange(device.context, account, interrupted, () -> false).run();
            fail("Expected interruption");
        } catch (IOException expected) {
            assertEquals("Simulated lost response", expected.getMessage());
        }
        assertEquals(1, device.repo.sync.readyCount());
    }
}
