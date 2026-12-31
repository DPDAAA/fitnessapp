package com.example.fitnessapp.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.fitnessapp.R;
import com.example.fitnessapp.ActiveWorkoutActivity;
import com.example.fitnessapp.PresetDetailActivity;
import com.example.fitnessapp.adapter.PresetAdapter;
import com.example.fitnessapp.model.WorkoutPreset;

public class TrainingFragment extends Fragment {

    private WorkoutQuery query;
    private RecyclerView recycler;
    private PresetAdapter adapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_training, container, false);
        query = new WorkoutQuery(requireContext(), getViewLifecycleOwner());

        view.findViewById(R.id.btn_free_workout).setOnClickListener(v -> {
            v.setEnabled(false);
            query.run(repo -> repo.sessions.startSession(null, String.valueOf(System.currentTimeMillis())), id -> {
                v.setEnabled(true);
                if (id > 0) startActivity(new Intent(requireContext(), ActiveWorkoutActivity.class));
                else Toast.makeText(requireContext(), "Start fehlgeschlagen. Läuft bereits ein Training?", Toast.LENGTH_SHORT).show();
            }, () -> { v.setEnabled(true); query.showError(); });
        });

        recycler = view.findViewById(R.id.recycler_presets);
        recycler.setLayoutManager(new LinearLayoutManager(getContext()));

        getChildFragmentManager().setFragmentResultListener(PresetNameDialog.RESULT, getViewLifecycleOwner(),
                (key, result) -> {
                    String name = result.getString("name");
                    query.run(repo -> repo.presets.insertPreset(new WorkoutPreset(name, String.valueOf(System.currentTimeMillis()))), id -> {
                        if (id <= 0) { query.showError(); return; }
                        Intent intent = new Intent(requireContext(), PresetDetailActivity.class);
                        intent.putExtra("PRESET_ID", id);
                        startActivity(intent);
                    });
                });
        view.findViewById(R.id.fab_add_preset).setOnClickListener(v ->
                PresetNameDialog.newInstance(null).show(getChildFragmentManager(), PresetNameDialog.RESULT));

        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        loadPresets();
    }

    private void loadPresets() {
        query.load(repo -> repo.presets.getAllPresets(), presets -> {
            adapter = new PresetAdapter(presets, preset -> {
                Intent intent = new Intent(requireContext(), PresetDetailActivity.class);
                intent.putExtra("PRESET_ID", preset.getId());
                startActivity(intent);
            });
            recycler.setAdapter(adapter);
        });
    }
}
