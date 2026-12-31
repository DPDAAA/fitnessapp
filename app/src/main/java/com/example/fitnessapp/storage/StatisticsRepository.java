package com.example.fitnessapp.storage;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.fitnessapp.model.*;
import com.example.fitnessapp.util.TimeUtils;

import java.util.ArrayList;
import java.util.List;

/** Read-only aggregates and progress derived from recorded workouts. */
public final class StatisticsRepository {
    private final SQLiteDatabase db;
    private final SetRepository setRepository;

    StatisticsRepository(SQLiteDatabase db, SetRepository setRepository) {
        this.db = db;
        this.setRepository = setRepository;
    }

    public PeriodStats getPeriodStats(long startMs, long endMs) {
        PeriodStats result = new PeriodStats();
        String[] bounds = {String.valueOf(startMs), String.valueOf(endMs)};
        // Aggregate sessions separately so joining their sets cannot multiply durations.
        // NULL excludes implausible durations from both SUM and COUNT, keeping the workout.
        try (Cursor c = db.rawQuery("SELECT COUNT(*), SUM(valid_ms), COUNT(valid_ms) FROM (" +
                "SELECT CASE WHEN elapsed BETWEEN 1 AND 9000000 THEN elapsed END AS valid_ms FROM (" +
                "SELECT CAST(end_time AS INTEGER) - CAST(start_time AS INTEGER) AS elapsed " +
                "FROM workout_session WHERE status=1 AND CAST(start_time AS INTEGER)>=? AND CAST(start_time AS INTEGER)<?))", bounds)) {
            if (c.moveToFirst()) {
                result.workouts = c.getInt(0);
                result.durationMs = c.getLong(1);
                result.timedWorkouts = c.getInt(2);
            }
        }
        try (Cursor c = db.rawQuery("SELECT COUNT(*), SUM(CASE WHEN es.reps>0 THEN es.reps ELSE 0 END), " +
                "SUM(CASE WHEN es.weight>=0 AND es.reps>0 THEN es.weight*es.reps ELSE 0 END), " +
                "SUM(CASE WHEN es.weight>=0 AND es.reps>0 THEN 1 ELSE 0 END) " +
                "FROM exercise_set es JOIN session_exercise se ON se.id=es.session_exercise_id " +
                "JOIN workout_session s ON s.id=se.session_id WHERE s.status=1 AND es.is_completed=1 " +
                "AND CAST(s.start_time AS INTEGER)>=? AND CAST(s.start_time AS INTEGER)<?", bounds)) {
            if (c.moveToFirst()) {
                result.sets = c.getInt(0);
                result.reps = c.getInt(1);
                result.volume = c.getDouble(2);
                result.volumeSets = c.getInt(3);
            }
        }
        return result;
    }

    public StatsOverview getAdvancedStatsOverview(long startOf7DaysMs, long startOfCurrentWeekMs) {
        PeriodStats all = getPeriodStats(0, Long.MAX_VALUE);
        PeriodStats recent = getPeriodStats(startOf7DaysMs, Long.MAX_VALUE);
        PeriodStats week = getPeriodStats(startOfCurrentWeekMs, Long.MAX_VALUE);
        return new StatsOverview(all.workouts, recent.workouts, all.volume,
                all.workouts == 0 ? 0 : all.volume / all.workouts, week.volume,
                all.averageSets(), all.averageDurationMs());
    }

    public List<WeeklyVolume> getWeeklyVolumesAdvanced(long[] weekStartMs, String[] weekLabels) {
        List<WeeklyVolume> weeklyVolumes = new ArrayList<>();
        for (String label : weekLabels) {
            weeklyVolumes.add(new WeeklyVolume(label, 0, 0, 0));
        }

        String query = "SELECT CAST(s.start_time AS INTEGER) as start_ms, " +
                "SUM(CASE WHEN es.is_completed = 1 AND es.weight >= 0 AND es.reps > 0 THEN (es.weight * es.reps) ELSE 0 END) as session_volume, " +
                "SUM(CASE WHEN es.is_completed = 1 AND es.weight >= 0 AND es.reps > 0 THEN 1 ELSE 0 END) AS volume_sets, " +
                "SUM(CASE WHEN es.is_completed = 1 THEN 1 ELSE 0 END) as session_sets " +
                "FROM workout_session s " +
                "LEFT JOIN session_exercise se ON s.id = se.session_id " +
                "LEFT JOIN exercise_set es ON se.id = es.session_exercise_id " +
                "WHERE s.status = " + Session.STATUS_COMPLETED + " " +
                "AND CAST(s.start_time AS INTEGER)>=? GROUP BY s.id";

        try (Cursor cursor = db.rawQuery(query, new String[]{String.valueOf(weekStartMs[0])})) {
            while (cursor.moveToNext()) {
                long startMs = cursor.getLong(cursor.getColumnIndexOrThrow("start_ms"));
                double volume = cursor.getDouble(cursor.getColumnIndexOrThrow("session_volume"));
                int sets = cursor.getInt(cursor.getColumnIndexOrThrow("session_sets"));

                for (int i = 0; i < weekStartMs.length; i++) {
                    long weekStart = weekStartMs[i];
                    long weekEnd = (i == weekStartMs.length - 1) ? System.currentTimeMillis() : weekStartMs[i + 1];
                    if (startMs >= weekStart && startMs < weekEnd) {
                        WeeklyVolume wv = weeklyVolumes.get(i);
                        wv.addVolume(volume);
                        wv.addWorkout();
                        wv.addSets(sets);
                        wv.addVolumeSets(cursor.getInt(cursor.getColumnIndexOrThrow("volume_sets")));
                        break;
                    }
                }
            }
        }
        return weeklyVolumes;
    }

    public List<MuscleGroupStat> getMuscleGroupStats() {
        return getMuscleGroupStats(0, Long.MAX_VALUE);
    }

    public List<MuscleGroupStat> getMuscleGroupStats(long startMs, long endMs) {
        List<MuscleGroupStat> list = new ArrayList<>();
        String query = "SELECT se.muscle_group, " +
                       "COUNT(DISTINCT s.id) as workouts, " +
                       "SUM(CASE WHEN es.is_completed = 1 THEN 1 ELSE 0 END) as sets, " +
                       "SUM(CASE WHEN es.is_completed = 1 AND es.weight >= 0 AND es.reps > 0 THEN es.weight * es.reps ELSE 0 END) as volume " +
                       "FROM workout_session s " +
                       "JOIN session_exercise se ON s.id = se.session_id " +
                       "LEFT JOIN exercise_set es ON se.id = es.session_exercise_id " +
                       "WHERE s.status = " + Session.STATUS_COMPLETED + " " +
                       "AND es.is_completed = 1 AND CAST(s.start_time AS INTEGER)>=? AND CAST(s.start_time AS INTEGER)<? " +
                       "GROUP BY se.muscle_group " +
                       "ORDER BY sets DESC, se.muscle_group ASC";
        Cursor c = db.rawQuery(query, new String[]{String.valueOf(startMs), String.valueOf(endMs)});
        double totalSets = 0;
        while(c.moveToNext()) {
            String mg = c.getString(0);
            if(mg == null || mg.isEmpty()) mg = "Unbekannt";
            MuscleGroupStat stat = new MuscleGroupStat(mg, c.getInt(1), c.getInt(2), c.getDouble(3));
            totalSets += stat.getSets();
            list.add(stat);
        }
        c.close();

        for (MuscleGroupStat stat : list) {
            if (totalSets > 0) {
                stat.setSetPercentage((stat.getSets() / totalSets) * 100);
            } else {
                stat.setSetPercentage(0);
            }
        }
        return list;
    }

    public List<TrainedExercise> getTrainedExercisesAdvanced() {
        List<TrainedExercise> list = new ArrayList<>();
        String q = "SELECT se.exercise_id, COALESCE(e.name,se.name) FROM session_exercise se " +
                   "JOIN workout_session s ON se.session_id=s.id LEFT JOIN exercise e ON e.id=se.exercise_id " +
                   "WHERE s.status=1 AND EXISTS (SELECT 1 FROM exercise_set es WHERE es.session_exercise_id=se.id AND es.is_completed=1) " +
                   "GROUP BY se.exercise_id, COALESCE(e.name,se.name) ORDER BY COALESCE(e.name,se.name) COLLATE NOCASE ASC";
        Cursor c = db.rawQuery(q, null);
        while(c.moveToNext()) {
            Long id = c.isNull(0) ? null : c.getLong(0);
            list.add(new TrainedExercise(id, c.getString(1)));
        }
        c.close();
        return list;
    }

    public List<ExerciseProgressEntry> getExerciseProgressAdvanced(Long exerciseId, String exerciseName) {
        List<ExerciseProgressEntry> entries = new ArrayList<>();

        String where = (exerciseId != null) ?
            "(se.exercise_id = ? OR (se.exercise_id IS NULL AND se.name = ?))" :
            "se.exercise_id IS NULL AND se.name = ?";

        String[] args = (exerciseId != null) ?
            new String[]{String.valueOf(exerciseId), exerciseName} :
            new String[]{exerciseName};

        String query = "SELECT s.id, s.start_time, se.id as se_id " +
                       "FROM " + WorkoutDbHelper.TABLE_SESSION + " s " +
                       "JOIN " + WorkoutDbHelper.TABLE_SESSION_EX + " se ON s.id = se.session_id " +
                       "WHERE s.status = " + Session.STATUS_COMPLETED + " AND " + where + " " +
                       "ORDER BY CAST(s.start_time AS INTEGER) DESC";

        Cursor c = db.rawQuery(query, args);
        while(c.moveToNext()) {
            long sessionId = c.getLong(0);
            long startTimeMs = TimeUtils.parseTimeMs(c.getString(1));
            long seId = c.getLong(2);

            List<WorkoutSet> sets = setRepository.getSetsForSessionExercise(seId);
            List<WorkoutSet> completedSets = new ArrayList<>();
            double totalWeight = 0;
            int validWeightCount = 0;

            for(WorkoutSet ws : sets) {
                if(ws.isCompleted()) {
                    completedSets.add(ws);
                    if(ws.getWeight() != null) {
                        totalWeight += ws.getWeight();
                        validWeightCount++;
                    }
                }
            }

            if(!completedSets.isEmpty()) {
                double avgWeight = validWeightCount > 0 ? totalWeight / validWeightCount : 0;
                entries.add(new ExerciseProgressEntry(sessionId, startTimeMs, avgWeight, completedSets));
            }
        }
        c.close();
        java.util.LinkedHashMap<Long, ExerciseProgressEntry> bySession = new java.util.LinkedHashMap<>();
        for (ExerciseProgressEntry entry : entries) {
            ExerciseProgressEntry existing = bySession.get(entry.getSessionId());
            if (existing == null) bySession.put(entry.getSessionId(), entry);
            else existing.getCompletedSets().addAll(entry.getCompletedSets());
        }
        return new ArrayList<>(bySession.values());
    }

    public List<String> getTrainedExerciseNames() {
        List<String> names = new ArrayList<>();
        String query = "SELECT DISTINCT se.name FROM " + WorkoutDbHelper.TABLE_SESSION_EX + " se " +
                       "JOIN " + WorkoutDbHelper.TABLE_SESSION + " s ON se.session_id = s.id " +
                       "WHERE s.status = " + Session.STATUS_COMPLETED + " " +
                       "ORDER BY se.name COLLATE NOCASE ASC";
        Cursor c = db.rawQuery(query, null);
        while(c.moveToNext()) {
            names.add(c.getString(0));
        }
        c.close();
        return names;
    }

    public List<ExerciseProgressEntry> getExerciseProgress(String exerciseName) {
        List<ExerciseProgressEntry> entries = new ArrayList<>();

        String query = "SELECT s.id, s.start_time, se.id as se_id " +
                       "FROM " + WorkoutDbHelper.TABLE_SESSION + " s " +
                       "JOIN " + WorkoutDbHelper.TABLE_SESSION_EX + " se ON s.id = se.session_id " +
                       "WHERE s.status = " + Session.STATUS_COMPLETED + " AND se.name = ? " +
                       "ORDER BY CAST(s.start_time AS INTEGER) DESC";

        Cursor c = db.rawQuery(query, new String[]{exerciseName});
        while(c.moveToNext()) {
            long sessionId = c.getLong(0);
            long startTimeMs = TimeUtils.parseTimeMs(c.getString(1));
            long seId = c.getLong(2);

            List<WorkoutSet> sets = setRepository.getSetsForSessionExercise(seId);
            List<WorkoutSet> completedSets = new ArrayList<>();
            double totalWeight = 0;
            int validWeightCount = 0;

            for(WorkoutSet ws : sets) {
                if(ws.isCompleted()) {
                    completedSets.add(ws);
                    if(ws.getWeight() != null) {
                        totalWeight += ws.getWeight();
                        validWeightCount++;
                    }
                }
            }

            if(!completedSets.isEmpty()) {
                double avgWeight = validWeightCount > 0 ? totalWeight / validWeightCount : 0;
                entries.add(new ExerciseProgressEntry(sessionId, startTimeMs, avgWeight, completedSets));
            }
        }
        c.close();
        return entries;
    }
}
