package com.example.fitnessapp;

import com.example.fitnessapp.model.ExerciseProgressEntry;
import com.example.fitnessapp.model.WorkoutSet;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExerciseProgressEntryTest {
    @Test public void highestWeightKeepsMatchingRepsAndIgnoresIncompleteSets() {
        ExerciseProgressEntry entry = new ExerciseProgressEntry(1, 1000, 0, Arrays.asList(
                new WorkoutSet(1, 1, 6, 50.0, true),
                new WorkoutSet(1, 2, 8, 50.0, true),
                new WorkoutSet(1, 3, null, 100.0, true),
                new WorkoutSet(1, 4, 12, null, true),
                new WorkoutSet(1, 5, 10, 0.0, true)));
        assertEquals(50, entry.getMaxWeight(), 0.001);
        assertEquals(Integer.valueOf(8), entry.getHeaviestSet().getReps());
        assertEquals(36, entry.getTotalReps());
        assertEquals(700, entry.getVolume(), 0.001);
    }
}
