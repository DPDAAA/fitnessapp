package com.example.fitnessapp.util;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

public class SettingsManager {
    private static final String PREF_NAME = "workout_settings";
    
    // Keys
    private static final String KEY_KEEP_SCREEN_ON = "keep_screen_on";

    // Defaults
    private static final boolean DEFAULT_KEEP_SCREEN_ON = false;

    private SharedPreferences prefs;

    public SettingsManager(Context context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public boolean isKeepScreenOnEnabled() {
        return prefs.getBoolean(KEY_KEEP_SCREEN_ON, DEFAULT_KEEP_SCREEN_ON);
    }

    public void setKeepScreenOnEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, enabled).apply();
    }

    public String formatWeightDisplay(double kg) {
        return formatWeightInput(kg) + " kg";
    }

    public String formatWeightInput(double kg) {
        return String.format(Locale.US, kg == Math.floor(kg) ? "%.0f" : "%.1f", kg);
    }

    public static String formatVolume(double kg) {
        java.text.NumberFormat number = java.text.NumberFormat.getInstance(Locale.GERMANY);
        number.setMaximumFractionDigits(1);
        return number.format(kg) + " kg";
    }
}
