package com.example.fitnessapp;

import com.example.fitnessapp.model.PeriodStats;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PeriodStatsTest {
    @Test public void emptyPeriodHasZeroAverages() {
        PeriodStats stats = new PeriodStats();
        assertEquals(0, stats.averageDurationMs());
        assertEquals(0, stats.averageSets(), 0.001);
    }

    @Test public void workoutsWithoutPlausibleDurationStillCountForSets() {
        PeriodStats stats = new PeriodStats();
        stats.workouts = 3;
        stats.sets = 10;
        stats.timedWorkouts = 2;
        stats.durationMs = 5400000;
        assertEquals(2700000, stats.averageDurationMs());
        assertEquals(10.0 / 3, stats.averageSets(), 0.001);
    }
}
