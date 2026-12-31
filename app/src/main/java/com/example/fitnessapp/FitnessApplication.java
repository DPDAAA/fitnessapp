package com.example.fitnessapp;

import android.app.Application;
import androidx.appcompat.app.AppCompatDelegate;

public class FitnessApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        // EdgeToEdge derives status bar contrast from the Activity's night mode.
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
    }
}
