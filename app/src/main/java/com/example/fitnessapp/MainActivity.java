package com.example.fitnessapp;

import android.os.Bundle;
import android.content.SharedPreferences;
import com.example.fitnessapp.storage.WorkoutProfiles;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import com.example.fitnessapp.ui.HomeFragment;
import com.example.fitnessapp.ui.TrainingFragment;
import com.example.fitnessapp.ui.StatsFragment;
import com.example.fitnessapp.ui.SettingsFragment;
import com.example.fitnessapp.util.WorkoutNotification;
import com.example.fitnessapp.ui.WorkoutQuery;
import com.google.android.material.bottomnavigation.BottomNavigationView;

public class MainActivity extends AppCompatActivity {
    private WorkoutQuery query;
    private String profile;
    private final SharedPreferences.OnSharedPreferenceChangeListener profileListener = (prefs, key) -> {
        if (!isFinishing() && !isDestroyed() && !profile.equals(WorkoutProfiles.current(this))) {
            WorkoutNotification.update(this, null);
            recreate();
        }
    };

    @Override protected void onDestroy() {
        WorkoutProfiles.selection(this).unregisterOnSharedPreferenceChangeListener(profileListener);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        com.example.fitnessapp.auth.WorkoutSync.schedule(this);
        query.load(repo -> repo.sessions.getActiveSession(), session -> WorkoutNotification.update(this, session));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(R.style.Theme_Fitnessapp);
        profile = WorkoutProfiles.current(this);
        WorkoutProfiles.selection(this).registerOnSharedPreferenceChangeListener(profileListener);
        super.onCreate(savedInstanceState);
        query = new WorkoutQuery(this, this);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_layout), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        BottomNavigationView bottomNav = findViewById(R.id.bottom_navigation);
        bottomNav.setOnItemReselectedListener(item -> {
            if (item.getItemId() == R.id.nav_stats) {
                getSupportFragmentManager().popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
            }
        });
        bottomNav.setOnItemSelectedListener(item -> {
            Fragment selectedFragment = null;
            int itemId = item.getItemId();
            if (itemId == R.id.nav_home) {
                selectedFragment = new HomeFragment();
            } else if (itemId == R.id.nav_training) {
                selectedFragment = new TrainingFragment();
            } else if (itemId == R.id.nav_stats) {
                selectedFragment = new StatsFragment();
            } else if (itemId == R.id.nav_settings) {
                selectedFragment = new SettingsFragment();
            }
            if (selectedFragment != null) {
                FragmentManager manager = getSupportFragmentManager();
                // Detail screens belong to the statistics tab only.
                manager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
                manager.beginTransaction().replace(R.id.fragment_container, selectedFragment).commit();
            }
            return true;
        });

        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction().replace(R.id.fragment_container, new HomeFragment()).commit();
        }
    }
}
