package com.example.fitnessapp;

import android.content.Context;
import android.os.Looper;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.storage.WorkoutProfiles;
import java.util.UUID;
import com.example.fitnessapp.ui.SetWriter;
import com.example.fitnessapp.ui.WorkoutQuery;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class WorkoutQueryTest {
    private static class Screen implements LifecycleOwner {
        final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
        @Override public Lifecycle getLifecycle() { return lifecycle; }
        Screen() { lifecycle.setCurrentState(Lifecycle.State.RESUMED); }
        void close() { lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY); }
    }

    private Context context;
    private Screen screen;
    private WorkoutQuery query;

    private void main(Runnable action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
    }

    @Before public void setup() {
        context = new TestDatabaseContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
        main(() -> {
            screen = new Screen();
            query = new WorkoutQuery(context, screen);
        });
    }

    @After public void cleanup() {
        main(() -> screen.close());
        context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
    }

    @Test public void onlyLatestReadRendersOnMainThread() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean stale = new AtomicBoolean();
        AtomicBoolean correctThreads = new AtomicBoolean();
        main(() -> {
            query.load(repo -> 1, ignored -> stale.set(true));
            query.load(repo -> Looper.myLooper() != Looper.getMainLooper(), background -> {
                correctThreads.set(background && Looper.myLooper() == Looper.getMainLooper());
                done.countDown();
            });
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertTrue(correctThreads.get());
        assertFalse(stale.get());
    }

    @Test public void pausedScreenDefersResultsAndDiscardsOutdatedReads() throws Exception {
        CountDownLatch worked = new CountDownLatch(1);
        CountDownLatch rendered = new CountDownLatch(1);
        AtomicBoolean stale = new AtomicBoolean();
        main(() -> {
            screen.lifecycle.setCurrentState(Lifecycle.State.CREATED);
            query.load(repo -> 1, ignored -> stale.set(true));
            query.run(repo -> 2, ignored -> rendered.countDown());
            query.run(repo -> { worked.countDown(); return 3; }, ignored -> {});
        });
        assertTrue(worked.await(10, TimeUnit.SECONDS));
        main(() -> {}); // Drain already posted callbacks while the screen is stopped.
        assertEquals(1, rendered.getCount());
        main(() -> {
            query.load(repo -> 4, ignored -> {});
            screen.lifecycle.setCurrentState(Lifecycle.State.RESUMED);
        });
        assertTrue(rendered.await(10, TimeUnit.SECONDS));
        assertFalse(stale.get());
    }

    @Test public void switchingProfilesDrainsPendingWritesAndDropsStaleCallbacks() throws Exception {
        UUID user = UUID.randomUUID();
        AtomicBoolean stale = new AtomicBoolean();
        CountDownLatch switched = new CountDownLatch(1);
        main(() -> {
            screen.lifecycle.setCurrentState(Lifecycle.State.CREATED);
            query.run(repo -> repo.sessions.startSession(null, "1000"), ignored -> stale.set(true));
            WorkoutQuery.changeProfile(() -> {
                WorkoutProfiles.enter(context, user, WorkoutProfiles.Choice.MOVE);
                switched.countDown();
            });
        });
        assertTrue(switched.await(10, TimeUnit.SECONDS));
        String database = WorkoutProfiles.current(context);
        try {
            main(() -> screen.lifecycle.setCurrentState(Lifecycle.State.RESUMED));
            main(() -> {});
            assertFalse(stale.get());
            try (WorkoutRepository repo = new WorkoutRepository(context)) {
                assertNotNull(repo.sessions.getActiveSession());
            }
        } finally {
            WorkoutProfiles.guest(context);
            context.deleteDatabase(database);
        }
    }

    @Test public void rapidEditsSurviveNavigationAndPrecedeCompletion() throws Exception {
        long session, exercise;
        try (WorkoutRepository repo = new WorkoutRepository(context)) {
            session = repo.sessions.startSession(null, "1000");
            exercise = repo.sessions.appendSessionExercise(session, null, "Test", "Brust");
        }
        AtomicBoolean stale = new AtomicBoolean();
        AtomicReference<List<WorkoutSet>> result = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        main(() -> {
            WorkoutSet row = new WorkoutSet(exercise, 1, null, 8.0, false);
            SetWriter writer = new SetWriter(query, 0);
            Runnable unexpected = () -> stale.set(true);
            writer.save(row, unexpected, unexpected);
            row.setWeight(80.0);
            writer.save(row, unexpected, unexpected);
            row.setReps(12);
            row.setCompleted(true);
            writer.save(row, unexpected, unexpected);
            row.setWeight(999.0); // Unsubmitted edits must not leak into an earlier request.
            query.run(repo -> repo.sessions.completeSession(session, "2000"), ignored -> stale.set(true));
            screen.close();
            screen = new Screen();
            query = new WorkoutQuery(context, screen);
            query.load(repo -> repo.sessions.getActiveSession() == null
                    ? repo.sets.getSetsForSessionExercise(exercise) : null, sets -> {
                result.set(sets);
                done.countDown();
            });
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertFalse(stale.get());
        assertNotNull(result.get());
        assertEquals(1, result.get().size());
        WorkoutSet saved = result.get().get(0);
        assertEquals(80.0, saved.getWeight(), 0.001);
        assertEquals(Integer.valueOf(12), saved.getReps());
        assertTrue(saved.isCompleted());
    }
}
