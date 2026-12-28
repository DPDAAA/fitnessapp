package com.example.fitnessapp;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.TextView;
import com.example.fitnessapp.util.ExerciseCatalog;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.fitnessapp.adapter.ExerciseListAdapter;
import com.example.fitnessapp.model.Exercise;
import com.example.fitnessapp.storage.WorkoutRepository;
import java.util.List;
import android.view.View;
import com.example.fitnessapp.ui.ExerciseEditorDialog;

public class SelectExerciseActivity extends AppCompatActivity {

    private WorkoutRepository repo;
    private RecyclerView recycler;
    private EditText search;
    private List<Exercise> exercises;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_select_exercise);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        repo = new WorkoutRepository(this);
        recycler = findViewById(R.id.recycler_exercises);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        
        search = findViewById(R.id.exercise_search);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { showFilteredExercises(); }
        });
        getSupportFragmentManager().setFragmentResultListener(ExerciseEditorDialog.RESULT_KEY, this, (key, result) -> {
            search.setText("");
            loadExercises();
            long savedId = result.getLong("id", -1);
            for (int i = 0; i < exercises.size(); i++) {
                if (exercises.get(i).getId() == savedId) {
                    recycler.scrollToPosition(i);
                    break;
                }
            }
        });
        loadExercises();
        findViewById(R.id.fab_create_exercise).setOnClickListener(v ->
                ExerciseEditorDialog.newInstance(0, "", "").show(getSupportFragmentManager(), "exercise_editor"));
    }

    private void loadExercises() {
        exercises = ExerciseCatalog.grouped(repo.getAllExercises(),
                getResources().getStringArray(R.array.muscle_groups), getString(R.string.exercise_other));
        showFilteredExercises();
    }

    private void showFilteredExercises() {
        List<Exercise> visible = ExerciseCatalog.search(exercises, search.getText().toString());
        TextView empty = findViewById(R.id.tv_empty_exercises);
        empty.setText(exercises.isEmpty() ? R.string.exercise_catalog_empty : R.string.exercise_no_match);
        empty.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
        ExerciseListAdapter adapter = new ExerciseListAdapter(visible, exercise -> {
            Intent result = new Intent();
            result.putExtra("EXERCISE_ID", exercise.getId());
            setResult(RESULT_OK, result);
            finish();
        });
        recycler.setAdapter(adapter);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (repo != null) repo.close();
    }
}