package com.example.fitnessapp.model;

public class MuscleGroupStat {
    private String muscleGroup;
    private int workouts;
    private int sets;
    private double volume;
    private double setPercentage;

    public MuscleGroupStat(String muscleGroup, int workouts, int sets, double volume) {
        this.muscleGroup = muscleGroup;
        this.workouts = workouts;
        this.sets = sets;
        this.volume = volume;
    }

    public String getMuscleGroup() { return muscleGroup; }
    public int getWorkouts() { return workouts; }
    public int getSets() { return sets; }
    public double getVolume() { return volume; }
    public double getSetPercentage() { return setPercentage; }
    public void setSetPercentage(double setPercentage) { this.setPercentage = setPercentage; }
}