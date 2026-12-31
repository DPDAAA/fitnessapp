package com.example.fitnessapp.storage;

import com.example.fitnessapp.model.SessionExercise;
import com.example.fitnessapp.model.WorkoutSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Loaded on the database worker, then owned by the UI. Binding never queries SQLite. */
public final class WorkoutRows {
    public final List<SessionExercise> exercises;
    public final Map<Long, List<WorkoutSet>> sets = new HashMap<>();
    public final Map<Long, List<WorkoutSet>> previous = new HashMap<>();

    public WorkoutRows(WorkoutRepository repo, long sessionId, boolean includeHistory) {
        exercises = repo.sessions.getExercisesForSession(sessionId);
        for (SessionExercise exercise : exercises) {
            sets.put(exercise.getId(), repo.sets.getSetsForSessionExercise(exercise.getId()));
            if (includeHistory) {
                previous.put(exercise.getId(),
                        repo.sets.getPreviousSetsForExercise(exercise.getExerciseId(), exercise.getName()));
            }
        }
    }
}
