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
import com.example.fitnessapp.model.Exercise;
import com.example.fitnessapp.storage.WorkoutRows;
import com.example.fitnessapp.ui.WorkoutQuery;
import com.example.fitnessapp.model.SessionExercise;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.util.SettingsManager;
import com.example.fitnessapp.util.TimeUtils;
import com.example.fitnessapp.ui.SetNoteDialog;
import com.example.fitnessapp.util.WorkoutNotification;

import java.util.List;

public class ActiveWorkoutActivity extends AppCompatActivity {

    private WorkoutQuery query;
    private Session session;
    private long sessionId;
    private Bundle pendingInput;
    private RecyclerView recycler;
    private ActiveExerciseAdapter adapter;
    private TextView tvDuration;

    private SettingsManager settingsManager;

    private final ActivityResultLauncher<String> notificationPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (session != null) WorkoutNotification.update(this, session);
                if (!granted) Toast.makeText(this, R.string.workout_notification_denied, Toast.LENGTH_LONG).show();
            });

    private Handler timerHandler = new Handler(Looper.getMainLooper());

    // Duration Timer (Top)
    private Runnable durationRunnable = new Runnable() {
        @Override
        public void run() {
            if (session != null) {
                long start = TimeUtils.parseTimeMs(session.getStartTime());
                long diff = start > 0 ? Math.max(0, System.currentTimeMillis() - start) : 0;
                int hours = (int) (diff / (1000 * 60 * 60));
                int mins = (int) ((diff / (1000 * 60)) % 60);
                int secs = (int) ((diff / 1000) % 60);
                tvDuration.setText(String.format(java.util.Locale.getDefault(), "%02d:%02d:%02d", hours, mins, secs));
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
                        long requestedSession = sessionId;
                        setBusy(true);
                        query.run(repo -> {
                            Session current = repo.sessions.getActiveSession();
                            if (current == null || current.getId() != requestedSession) return -1L;
                            for (Exercise ex : repo.exercises.getAllExercises()) {
                                if (ex.getId() == exerciseId) {
                                    return repo.sessions.appendSessionExercise(current.getId(), exerciseId,
                                            ex.getName(), ex.getMuscleGroup());
                                }
                            }
                            return -1L;
                        }, id -> {
                            if (id > 0) loadExercises(true);
                            else reloadAfterError();
                        }, this::reloadAfterError);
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

        query = new WorkoutQuery(this, this);
        if (savedInstanceState != null) {
            sessionId = savedInstanceState.getLong("active_session");
            pendingInput = savedInstanceState.getBundle("set_input");
        }

        settingsManager = new SettingsManager(this);

        if (settingsManager.isKeepScreenOnEnabled()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        tvDuration = findViewById(R.id.tv_workout_duration);
        recycler = findViewById(R.id.recycler_active_exercises);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        
        getSupportFragmentManager().setFragmentResultListener(SetNoteDialog.RESULT_KEY, this,
                (key, result) -> {
                    if (adapter != null) adapter.updateNote(result.getLong("exercise_id"),
                            result.getLong("set_id"), result.getString("note"));
                });
        setupDragAndDrop();
        loadExercises(false);

        findViewById(R.id.btn_add_exercise).setOnClickListener(v -> {
            Intent intent = new Intent(this, SelectExerciseActivity.class);
            selectExerciseLauncher.launch(intent);
        });

        findViewById(R.id.btn_finish_workout).setOnClickListener(v -> {
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.workout_finish_question)
                .setPositiveButton(R.string.active_finish, (d, w) -> {
                    long sessionId = session.getId();
                    String end = String.valueOf(System.currentTimeMillis());
                    setBusy(true);
                    query.run(repo -> repo.sessions.completeSession(sessionId, end), updated -> {
                        if (updated == 1) {
                            WorkoutNotification.update(this, null);
                            finish();
                        } else {
                            setBusy(false);
                            Toast.makeText(this, R.string.workout_finish_failed, Toast.LENGTH_LONG).show();
                        }
                    }, () -> { setBusy(false); query.showError(); });
                })

                .setNegativeButton(R.string.action_cancel, null)
                .show();
        });
        
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finish(); // Just close activity, leave session active
            }
        });
    }

    private static final class ActiveData {
        final Session session;
        final WorkoutPreset preset;
        final WorkoutRows rows;

        ActiveData(WorkoutRepository repo, Session current) {
            session = current;
            preset = current.getPresetId() == null ? null : repo.presets.getPresetById(current.getPresetId());
            rows = new WorkoutRows(repo, current.getId(), true);
        }
    }

    private void setBusy(boolean busy) {
        findViewById(R.id.btn_finish_workout).setEnabled(!busy);
        findViewById(R.id.btn_add_exercise).setEnabled(!busy);
        recycler.setVisibility(busy ? View.INVISIBLE : View.VISIBLE);
    }

    private void reloadAfterError() {
        query.showError();
        loadExercises(false);
    }

    private void loadExercises(boolean scrollToEnd) {
        setBusy(true);
        query.load(repo -> {
            Session current = repo.sessions.getActiveSession();
            return current == null ? null : new ActiveData(repo, current);
        }, data -> {
            if (data == null) {
                WorkoutNotification.update(this, null);
                finish();
                return;
            }
            if (sessionId != 0 && sessionId != data.session.getId()) {
                finish();
                return;
            }
            session = data.session;
            sessionId = session.getId();
            WorkoutNotification.update(this, session);
            TextView title = findViewById(R.id.workout_name);
            title.setText(data.preset == null ? getString(R.string.active_free) : data.preset.getName());
            adapter = new ActiveExerciseAdapter(data.rows, query, this::updateProgress, () -> {
                Toast.makeText(this, R.string.active_error, Toast.LENGTH_SHORT).show();
                loadExercises(false);
            }, set -> {
                if (!getSupportFragmentManager().isStateSaved()) {
                    SetNoteDialog.newInstance(set).show(getSupportFragmentManager(), "set_note");
                }
            });
            adapter.restoreInput(pendingInput);
            pendingInput = null;
            recycler.setAdapter(adapter);
            setBusy(false);
            updateProgress();
            if (scrollToEnd && adapter.getItemCount() > 0) recycler.scrollToPosition(adapter.getItemCount() - 1);
            requestNotificationPermission();
        }, () -> { query.showError(); finish(); });
    }

    private void updateProgress() {
        int count = adapter.completedCount();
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
                if (adapter == null || session == null) return;
                long sessionId = session.getId();
                List<SessionExercise> order = new java.util.ArrayList<>();
                for (SessionExercise ex : adapter.getExercises()) {
                    order.add(new SessionExercise(ex.getId(), sessionId, ex.getExerciseId(),
                            ex.getName(), ex.getMuscleGroup(), -1));
                }
                query.run(repo -> repo.sessions.saveSessionOrder(sessionId, order), saved -> {
                    if (!saved) reloadAfterError();
                }, ActiveWorkoutActivity.this::reloadAfterError);
            }
        };
        new ItemTouchHelper(callback).attachToRecyclerView(recycler);
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        if (session != null) {
            query.run(repo -> repo.sessions.getActiveSession(), current -> {
                if (current == null || current.getId() != session.getId()) finish();
            });
        }

        timerHandler.post(durationRunnable);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("active_session", sessionId);
        out.putBundle("set_input", adapter == null ? pendingInput : adapter.saveInput(getCurrentFocus()));
    }

    @Override
    protected void onPause() {
        super.onPause();
        timerHandler.removeCallbacks(durationRunnable);
    }

}
