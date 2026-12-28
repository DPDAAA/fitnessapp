package com.example.fitnessapp.model;

/** Aggregates for completed sessions within a half-open time range. */
public class PeriodStats {
    public int workouts;
    public int sets;
    public int reps;
    public int volumeSets;
    public double volume;
    public long durationMs;
    public int timedWorkouts;

    public double averageSets() { return workouts == 0 ? 0 : (double) sets / workouts; }
    public long averageDurationMs() { return timedWorkouts == 0 ? 0 : durationMs / timedWorkouts; }
}
