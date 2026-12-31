package com.example.fitnessapp;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.fitnessapp.adapter.PresetExerciseAdapter;
import com.example.fitnessapp.model.PresetExercise;
import com.example.fitnessapp.ui.ExerciseEditorDialog;
import com.example.fitnessapp.ui.WorkoutQuery;

import java.util.List;

public class PresetDetailActivity extends AppCompatActivity {

    private WorkoutQuery query;
    private long presetId;
    private TextView tvName;
    private RecyclerView recycler;
    private PresetExerciseAdapter adapter;
    
    private final ActivityResultLauncher<Intent> selectExerciseLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    long exerciseId = result.getData().getLongExtra("EXERCISE_ID", -1);
                    if (exerciseId != -1) {
                        query.run(repo -> repo.appendPresetExercise(presetId, exerciseId), id -> {
                            if (id > 0) loadExercises();
                            else query.showError();
                        });
                    }
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_preset_detail);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        presetId = getIntent().getLongExtra("PRESET_ID", -1);
        if (presetId == -1) {
            finish();
            return;
        }

        query = new WorkoutQuery(this, this);
        tvName = findViewById(R.id.tv_preset_name);
        recycler = findViewById(R.id.recycler_preset_exercises);
        recycler.setLayoutManager(new LinearLayoutManager(this));

        getSupportFragmentManager().setFragmentResultListener(ExerciseEditorDialog.RESULT_KEY, this,
                (key, result) -> loadExercises());
        loadPresetInfo();
        loadExercises();

        findViewById(R.id.btn_edit_name).setOnClickListener(v -> showEditNameDialog());
        
        findViewById(R.id.btn_delete_preset).setOnClickListener(v -> {
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Preset löschen")
                    .setMessage("Möchtest du dieses Preset wirklich löschen? Historische Trainings bleiben erhalten.")
                    .setPositiveButton("Löschen", (d, w) -> {
                        query.run(repo -> repo.deletePreset(presetId), deleted -> {
                            if (deleted) finish();
                            else query.showError();
                        });
                    })
                    .setNegativeButton("Abbrechen", null)
                    .show();
        });

        findViewById(R.id.fab_add_exercise).setOnClickListener(v -> {
            Intent intent = new Intent(this, SelectExerciseActivity.class);
            selectExerciseLauncher.launch(intent);
        });

        findViewById(R.id.btn_start_workout).setOnClickListener(v -> {
            v.setEnabled(false);
            query.run(repo -> repo.startSession(presetId, String.valueOf(System.currentTimeMillis())), id -> {
                v.setEnabled(true);
                if (id <= 0) {
                    Toast.makeText(this, "Start fehlgeschlagen. Läuft bereits ein Training?", Toast.LENGTH_SHORT).show();
                    return;
                }
                startActivity(new Intent(this, ActiveWorkoutActivity.class));
                finish();
            }, () -> { v.setEnabled(true); query.showError(); });
        });
        
        setupDragAndDrop();
    }

    private void loadPresetInfo() {
        query.run(repo -> repo.getPresetById(presetId), preset -> {
            if (preset != null) {
                tvName.setText(preset.getName());
            }
        });
    }

    private void loadExercises() {
        query.load(repo -> repo.getExercisesForPreset(presetId), exercises -> {
            adapter = new PresetExerciseAdapter(exercises, new PresetExerciseAdapter.OnItemInteractionListener() {
                @Override
                public void onEditClick(PresetExercise pe) {
                    ExerciseEditorDialog.newInstance(pe.getExerciseId(), pe.getName(), pe.getMuscleGroup())
                            .show(getSupportFragmentManager(), "exercise_editor");
                }

                @Override
                public void onDeleteClick(PresetExercise pe, int position) {
                    query.run(repo -> repo.deletePresetExercise(pe.getId()), deleted -> {
                        if (deleted) loadExercises();
                        else query.showError();
                    });
                }
            });
            recycler.setAdapter(adapter);
        });
    }
    
    private void setupDragAndDrop() {
        ItemTouchHelper.SimpleCallback callback = new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                int from = viewHolder.getAdapterPosition();
                int to = target.getAdapterPosition();
                adapter.swap(from, to);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) { }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                List<PresetExercise> order = new java.util.ArrayList<>();
                for (PresetExercise ex : adapter.getExercises()) {
                    order.add(new PresetExercise(ex.getId(), presetId, ex.getExerciseId(), -1, ex.getName(), ex.getMuscleGroup()));
                }
                query.run(repo -> repo.savePresetOrder(presetId, order), saved -> {
                    if (!saved) {
                        query.showError();
                        loadExercises();
                    }
                }, () -> { query.showError(); loadExercises(); });
            }
        };
        new ItemTouchHelper(callback).attachToRecyclerView(recycler);
    }

    private void showEditNameDialog() {
        EditText input = new EditText(this);
        input.setText(tvName.getText());
        input.setTextColor(getResources().getColor(R.color.text_primary, null));
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Preset umbenennen")
                .setView(input)
                .setPositiveButton("Speichern", (dialog, which) -> {
                    String newName = input.getText().toString().trim();
                    if (!newName.isEmpty()) {
                        query.run(repo -> {
                            repo.updatePresetName(presetId, newName);
                            return repo.getPresetById(presetId);
                        }, preset -> {
                            if (preset != null) tvName.setText(preset.getName());
                        });
                    }
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }
}
