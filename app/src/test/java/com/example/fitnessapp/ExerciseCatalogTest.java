package com.example.fitnessapp;

import com.example.fitnessapp.model.Exercise;
import com.example.fitnessapp.util.ExerciseCatalog;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExerciseCatalogTest {
    @Test public void groupsAndSearchPreserveExerciseIdsAndCustomLabels() {
        List<Exercise> source = Arrays.asList(new Exercise(1, "Rudern", "Rücken"),
                new Exercise(2, "Fliegende", " brust "), new Exercise(3, "Bankdrücken", "Brust"),
                new Exercise(4, "Laufen", "Cardio"), new Exercise(5, "Alt", "Unknown"));
        List<Exercise> rows = ExerciseCatalog.grouped(source, new String[]{"Brust", "Rücken", "Sonstige"}, "Sonstige");
        assertEquals(3, rows.get(0).getId());
        assertEquals("Brust", rows.get(1).getMuscleGroup());
        assertEquals("Rücken", rows.get(2).getMuscleGroup());
        assertEquals("Sonstige", rows.get(3).getMuscleGroup());
        assertEquals("Cardio", rows.get(4).getMuscleGroup());
        assertEquals(" brust ", source.get(1).getMuscleGroup());
        assertEquals(2, ExerciseCatalog.search(rows, " BRUST ").size());
        assertEquals(1, ExerciseCatalog.search(rows, "ruder").get(0).getId());
        assertTrue(ExerciseCatalog.search(rows, "xyz").isEmpty());
    }
}
