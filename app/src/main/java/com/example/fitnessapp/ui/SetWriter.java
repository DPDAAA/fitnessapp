package com.example.fitnessapp.ui;

import com.example.fitnessapp.model.WorkoutSet;

/** One writer per input row, including while its first INSERT is still pending. */
public final class SetWriter {
    private final WorkoutQuery query;
    private long rowId; // Accessed only on the serial database worker after construction.

    public SetWriter(WorkoutQuery query, long id) {
        this.query = query;
        rowId = id;
    }

    public void save(WorkoutSet set, Runnable afterSave, Runnable failed) {
        WorkoutSet snapshot = new WorkoutSet(set.getSessionExerciseId(), set.getSetNumber(),
                set.getReps(), set.getWeight(), set.isCompleted());
        query.run(repo -> {
            if (rowId <= 0) {
                rowId = repo.sets.insertWorkoutSet(snapshot);
            } else {
                snapshot.setId(rowId);
                if (repo.sets.updateWorkoutSet(snapshot) != 1) return -1L;
            }
            return rowId;
        }, id -> {
            if (id <= 0) {
                failed.run();
                return;
            }
            set.setId(id);
            if (afterSave != null) afterSave.run();
        }, failed);
    }
}
