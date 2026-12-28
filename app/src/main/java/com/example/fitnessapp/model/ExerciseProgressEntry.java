package com.example.fitnessapp.model;

import java.util.List;

public class ExerciseProgressEntry {
    private long sessionId;
    private long startTimeMs;
    private double avgWeight;
    private List<WorkoutSet> completedSets;

    public ExerciseProgressEntry(long sessionId, long startTimeMs, double avgWeight, List<WorkoutSet> completedSets) {
        this.sessionId = sessionId;
        this.startTimeMs = startTimeMs;
        this.avgWeight = avgWeight;
        this.completedSets = completedSets;
    }

    public WorkoutSet getHeaviestSet() {
        WorkoutSet best = null;
        for (WorkoutSet set : completedSets) {
            if (set.getWeight() == null || set.getWeight() < 0 || set.getReps() == null || set.getReps() <= 0) continue;
            if (best == null || set.getWeight() > best.getWeight()
                    || (set.getWeight().equals(best.getWeight()) && set.getReps() > best.getReps())) best = set;
        }
        return best;
    }
    public double getMaxWeight() { WorkoutSet best = getHeaviestSet(); return best == null ? 0 : best.getWeight(); }
    public int getTotalReps() {
        int total = 0;
        for (WorkoutSet set : completedSets) if (set.getReps() != null && set.getReps() > 0) total += set.getReps();
        return total;
    }
    public double getVolume() {
        double total = 0;
        for (WorkoutSet set : completedSets) if (set.getWeight() != null && set.getWeight() >= 0
                && set.getReps() != null && set.getReps() > 0) total += set.getWeight() * set.getReps();
        return total;
    }

    public long getSessionId() { return sessionId; }
    public long getStartTimeMs() { return startTimeMs; }
    public double getAvgWeight() { return avgWeight; }
    public List<WorkoutSet> getCompletedSets() { return completedSets; }
}