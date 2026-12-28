package com.example.fitnessapp;

import android.app.AlertDialog;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;
import android.view.View;
import com.example.fitnessapp.model.WorkoutPreset;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.view.WindowManager;

import com.example.fitnessapp.adapter.ActiveExerciseAdapter;
import com.example.fitnessapp.model.Session;
import com.example.fitnessapp.model.SessionExercise;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.util.SettingsManager;
import com.example.fitnessapp.ui.SetNoteDialog;
import com.example.fitnessapp.util.WorkoutNotification;

import java.util.List;

public class ActiveWorkoutActivity extends AppCompatActivity {

    private WorkoutRepository repo;
    private Session session;
    private RecyclerView recycler;
    private ActiveExerciseAdapter adapter;
    private TextView tvDuration;

    private SettingsManager settingsManager;

    private final ActivityResultLauncher<String> notificationPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                WorkoutNotification.refresh(this);
                if (!granted) Toast.makeText(this, R.string.workout_notification_denied, Toast.LENGTH_LONG).show();
            });

    private Handler timerHandler = new Handler(Looper.getMainLooper());

    // Duration Timer (Top)
    private Runnable durationRunnable = new Runnable() {
        @Override
        public void run() {
            if (session != null) {
                long start = Long.parseLong(session.getStartTime());
                long diff = System.currentTimeMillis() - start;
                int hours = (int) (diff / (1000 * 60 * 60));
                int mins = (int) ((diff / (1000 * 60)) % 60);
                int secs = (int) ((diff / 1000) % 60);
                tvDuration.setText(String.format("%02d:%02d:%02d", hours, mins, secs));
            }
            timerHandler.postDelayed(this, 1000);
        }
    };

    private final ActivityResultLauncher<Intent> selectExerciseLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    long exerciseId = result.getData().getLongExtra("EXERCISE_ID", -1);
                    if (exerciseId != -1) {
                        // Normally we would query the Exercise to get name/muscle, 
                        // but since we only get ID here, let's fetch it.
                        com.example.fitnessapp.model.Exercise ex = null;
                        for(com.example.fitnessapp.model.Exercise e : repo.getAllExercises()) {
                            if (e.getId() == exerciseId) { ex = e; break; }
                        }
                        if (ex != null) {
                            int order = adapter != null ? adapter.getItemCount() : 0;
                            SessionExercise se = new SessionExercise(0, session.getId(), exerciseId, ex.getName(), ex.getMuscleGroup(), order);
                            if (repo.insertSessionExercise(se) > 0) {
                                loadExercises();
                                recycler.scrollToPosition(order);
                            }
                        }
                    }
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_active_workout);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            findViewById(R.id.btn_add_exercise).setVisibility(
                    insets.isVisible(WindowInsetsCompat.Type.ime()) ? View.GONE : View.VISIBLE);
            return insets;
        });

        repo = new WorkoutRepository(this);
        session = repo.getActiveSession();

        if (session == null) {
            WorkoutNotification.update(this, null);
            Toast.makeText(this, "Keine aktive Session gefunden", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        
        settingsManager = new SettingsManager(this);

        if (settingsManager.isKeepScreenOnEnabled()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        WorkoutPreset preset = session.getPresetId() == null ? null : repo.getPresetById(session.getPresetId());
        TextView title = findViewById(R.id.workout_name);
        title.setText(preset == null ? getString(R.string.active_free) : preset.getName());
        tvDuration = findViewById(R.id.tv_workout_duration);
        recycler = findViewById(R.id.recycler_active_exercises);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        
        getSupportFragmentManager().setFragmentResultListener(SetNoteDialog.RESULT_KEY, this,
                (key, result) -> adapter.refreshExercise(result.getLong("exercise_id")));
        loadExercises();
        setupDragAndDrop();
        requestNotificationPermission();

        findViewById(R.id.btn_add_exercise).setOnClickListener(v -> {
            Intent intent = new Intent(this, SelectExerciseActivity.class);
            selectExerciseLauncher.launch(intent);
        });

        findViewById(R.id.btn_finish_workout).setOnClickListener(v -> {
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Training beenden?")
                .setPositiveButton("Beenden", (d, w) -> {
            if (repo.completeSession(session.getId(), String.valueOf(System.currentTimeMillis())) == 1) {
                WorkoutNotification.update(this, null);
                finish();
            } else {
                Toast.makeText(this, R.string.workout_finish_failed, Toast.LENGTH_LONG).show();
            }
        })
                .setNegativeButton("Abbrechen", null)
                .show();
        });
        
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finish(); // Just close activity, leave session active
            }
        });
    }

    private void loadExercises() {
        List<SessionExercise> list = repo.getExercisesForSession(session.getId());
        adapter = new ActiveExerciseAdapter(list, repo, this::updateProgress, set ->
                SetNoteDialog.newInstance(set).show(getSupportFragmentManager(), "set_note"));
        recycler.setAdapter(adapter);
        updateProgress();
    }

    private void updateProgress() {
        int count = repo.countCompletedSets(session.getId());
        TextView progress = findViewById(R.id.workout_progress);
        progress.setText(getResources().getQuantityString(R.plurals.active_sets, count, count));
        findViewById(R.id.workout_empty).setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) return;
        // Ask once in context; reopening a workout must not repeatedly prompt after a refusal.
        android.content.SharedPreferences prefs = getSharedPreferences("notification_permission", MODE_PRIVATE);
        if (!prefs.getBoolean("requested", false)) {
            prefs.edit().putBoolean("requested", true).apply();
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    private void setupDragAndDrop() {
        ItemTouchHelper.SimpleCallback callback = new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                adapter.swap(viewHolder.getAdapterPosition(), target.getAdapterPosition());
                return true;
            }
            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) { }
            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                List<SessionExercise> list = adapter.getExercises();
                for (int i = 0; i < list.size(); i++) {
                    SessionExercise se = list.get(i);
                    if (se.getOrderIndex() != i) {
                        se.setOrderIndex(i);
                        repo.updateSessionExerciseOrder(se.getId(), i);
                    }
                }
            }
        };
        new ItemTouchHelper(callback).attachToRecyclerView(recycler);
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        session = repo.getActiveSession();
        WorkoutNotification.update(this, session);
        if (session == null) {
            finish();
            return;
        }
        timerHandler.post(durationRunnable);
    }

    @Override
    protected void onPause() {
        super.onPause();
        timerHandler.removeCallbacks(durationRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (repo != null) repo.close();
    }
}
