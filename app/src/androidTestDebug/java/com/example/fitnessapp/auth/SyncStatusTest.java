package com.example.fitnessapp.auth;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutProfiles;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SyncStatusTest {
    private final Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final String prefix = "sync-test-" + UUID.randomUUID();
    private final Context isolated = new ContextWrapper(target) {
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return target.getSharedPreferences(prefix + name, mode);
        }
    };

    @After public void cleanup() {
        target.deleteSharedPreferences(prefix + "local_profile");
        target.deleteSharedPreferences(prefix + "workout_sync_status");
    }

    private String select() {
        String profile = WorkoutProfiles.databaseFor(UUID.randomUUID());
        WorkoutProfiles.selection(isolated).edit().putString("active", profile).commit();
        return profile;
    }

    @Test public void failuresAndPendingWorkDoNotAdvanceLastSuccess() {
        String profile = select();
        SyncStatus.record(isolated, profile, SyncStatus.Outcome.RETRY);
        assertEquals(0, SyncStatus.read(isolated, 1).lastSuccess);
        SyncStatus.record(isolated, profile, SyncStatus.Outcome.SUCCESS);
        long time = SyncStatus.read(isolated, 0).lastSuccess;
        assertTrue(time > 0);
        for (SyncStatus.Outcome outcome : SyncStatus.Outcome.values()) {
            if (outcome == SyncStatus.Outcome.SUCCESS) continue;
            SyncStatus.record(isolated, profile, outcome);
            assertEquals(time, SyncStatus.read(isolated, 1).lastSuccess);
        }
    }

    @Test public void historyIsIsolatedAndLateResponsesAreIgnored() {
        String profile = select();
        SyncStatus.record(isolated, profile, SyncStatus.Outcome.SUCCESS);
        select();
        assertEquals(0, SyncStatus.read(isolated, 0).lastSuccess);
        SyncStatus.record(isolated, profile, SyncStatus.Outcome.RETRY);
        WorkoutProfiles.selection(isolated).edit().putString("active", profile).commit();
        assertEquals(SyncStatus.Outcome.SUCCESS, SyncStatus.read(isolated, 0).outcome);
        WorkoutProfiles.guest(isolated);
        SyncStatus.record(isolated, WorkoutProfiles.current(isolated), SyncStatus.Outcome.SUCCESS);
        assertEquals(0, SyncStatus.read(isolated, 0).lastSuccess);
    }

    @Test public void currentWorkAndConflictsTakePriorityOverPreviousSuccess() {
        String profile = select();
        SyncStatus.record(isolated, profile, SyncStatus.Outcome.SUCCESS);
        assertEquals(R.string.sync_success, SyncStatus.read(isolated, 0).heading(false, false, false));
        SyncStatus pending = SyncStatus.read(isolated, 1);
        assertEquals(R.string.sync_pending, pending.heading(false, false, false));
        assertEquals(R.string.sync_waiting, pending.heading(false, true, false));
        assertEquals(R.string.sync_running, pending.heading(true, true, false));
        assertEquals(R.string.sync_conflict, pending.heading(true, false, true));
    }
}
