package com.example.fitnessapp.util;

import com.example.fitnessapp.model.Exercise;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public final class ExerciseCatalog {
    private ExerciseCatalog() {}

    public static List<Exercise> grouped(List<Exercise> source, String[] groups, String other) {
        // Canonicalize only the displayed category. Legacy data and preset order stay intact.
        Map<String, String> labels = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<String> order = new ArrayList<>();
        for (String group : groups) {
            labels.put(group, group);
            order.add(group);
        }
        List<Exercise> sorted = new ArrayList<>();
        for (Exercise exercise : source) {
            String group = exercise.getMuscleGroup();
            group = group == null ? "" : group.trim();
            if (group.isEmpty() || group.equalsIgnoreCase("Unknown")) group = other;
            if (!labels.containsKey(group)) {
                labels.put(group, group);
                order.add(group);
            }
            sorted.add(new Exercise(exercise.getId(), exercise.getName(), labels.get(group)));
        }
        Collator german = Collator.getInstance(Locale.GERMAN);
        sorted.sort(Comparator.comparingInt((Exercise e) -> order.indexOf(e.getMuscleGroup()))
                .thenComparing(Exercise::getName, german));
        return sorted;
    }

    public static List<Exercise> search(List<Exercise> grouped, String text) {
        String term = text.trim().toLowerCase(Locale.GERMAN);
        List<Exercise> matches = new ArrayList<>();
        for (Exercise exercise : grouped) {
            if (exercise.getName().toLowerCase(Locale.GERMAN).contains(term)
                    || exercise.getMuscleGroup().toLowerCase(Locale.GERMAN).contains(term)) {
                matches.add(exercise);
            }
        }
        return matches;
    }
}
