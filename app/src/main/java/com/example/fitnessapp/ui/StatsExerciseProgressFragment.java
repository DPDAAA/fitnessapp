package com.example.fitnessapp.ui;

import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.fitnessapp.R;
import com.example.fitnessapp.adapter.ExerciseProgressAdapter;
import com.example.fitnessapp.model.ExerciseProgressEntry;

import com.example.fitnessapp.util.SettingsManager;
import com.example.fitnessapp.util.TimeUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class StatsExerciseProgressFragment extends Fragment {

    private WorkoutQuery query;
    
    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_stats_exercise_progress, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        
        query = new WorkoutQuery(requireContext(), getViewLifecycleOwner());
        
        Bundle args = getArguments();
        if (args == null) return;
        
        String exName = args.getString("EXERCISE_NAME");
        Long exId = args.containsKey("EXERCISE_ID") ? args.getLong("EXERCISE_ID") : null;
        
        TextView tvTitle = view.findViewById(R.id.tv_exercise_title);
        tvTitle.setText(exName);
        
        query.load(repo -> repo.statistics.getExerciseProgress(exId, exName), entries -> {
            SettingsManager settingsManager = new SettingsManager(requireContext());
        
            RecyclerView recycler = view.findViewById(R.id.recycler_progress_entries);
            recycler.setLayoutManager(new LinearLayoutManager(getContext()));
            recycler.setAdapter(new ExerciseProgressAdapter(entries, settingsManager));
        
            TextView summary = view.findViewById(R.id.stats_exercise_summary);
            if (entries.isEmpty()) summary.setText(R.string.exercise_empty);
            else {
                ExerciseProgressEntry latest = entries.get(0);
                double record = 0;
                for (ExerciseProgressEntry entry : entries) record = Math.max(record, entry.getMaxWeight());
                int count = entries.size();
                String text = getString(R.string.progress_recorded,
                        getResources().getQuantityString(R.plurals.workout_count, count, count), describe(latest, settingsManager));
                if (count > 1) text = getString(R.string.progress_previous, text, describe(entries.get(1), settingsManager));
                if (record > 0) text = getString(R.string.progress_record, text, settingsManager.formatWeightDisplay(record));
                summary.setText(text);
            }
            setupChart(view, entries, settingsManager);
        });
    }
    
    private String describe(ExerciseProgressEntry entry, SettingsManager settings) {
        com.example.fitnessapp.model.WorkoutSet best = entry.getHeaviestSet();
        String weight = best == null ? getString(R.string.progress_missing)
                : settings.formatWeightDisplay(best.getWeight()) + " × " + best.getReps();
        int count = entry.getCompletedSets().size();
        return getString(R.string.progress_description, weight,
                getResources().getQuantityString(R.plurals.set_count, count, count), entry.getTotalReps());
    }

    private void setupChart(View view, List<ExerciseProgressEntry> entries, SettingsManager settingsManager) {
        LinearLayout chartContainer = view.findViewById(R.id.chart_container);
        LinearLayout chartLabelsContainer = view.findViewById(R.id.chart_labels_container);
        TextView tvChartEmpty = view.findViewById(R.id.tv_chart_empty);
        
        if (entries.isEmpty()) {
            chartContainer.setVisibility(View.GONE);
            chartLabelsContainer.setVisibility(View.GONE);
            tvChartEmpty.setVisibility(View.VISIBLE);
            return;
        }
        
        List<ExerciseProgressEntry> chartEntries = new ArrayList<>();
        int count = Math.min(entries.size(), 10);
        for (int i = 0; i < count; i++) {
            chartEntries.add(entries.get(i));
        }
        Collections.reverse(chartEntries);
        
        double maxWeight = 0;
        for (ExerciseProgressEntry e : chartEntries) {
            if (e.getMaxWeight() > maxWeight) maxWeight = e.getMaxWeight();
        }
        
        if (maxWeight == 0) {
            chartContainer.setVisibility(View.GONE);
            chartLabelsContainer.setVisibility(View.GONE);
            tvChartEmpty.setVisibility(View.VISIBLE);
            return;
        }
        
        chartContainer.setVisibility(View.VISIBLE);
        chartLabelsContainer.setVisibility(View.VISIBLE);
        tvChartEmpty.setVisibility(View.GONE);
        
        chartContainer.setWeightSum(chartEntries.size());
        chartLabelsContainer.setWeightSum(chartEntries.size());
        
        for (ExerciseProgressEntry e : chartEntries) {
            LinearLayout.LayoutParams wrapParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            
            LinearLayout column = new LinearLayout(requireContext());
            column.setOrientation(LinearLayout.VERTICAL);
            column.setWeightSum(1f);
            column.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            column.setLayoutParams(wrapParams);
            
            View bar = new View(requireContext());
            bar.setBackgroundColor(getResources().getColor(R.color.dark_red, null));
            int heightPercent = (int) ((e.getMaxWeight() / maxWeight) * 100);
            if (heightPercent < 1 && e.getMaxWeight() > 0) heightPercent = 1;
            
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                (int) (getResources().getDisplayMetrics().density * 24),
                0, 
                heightPercent / 100f
            );
            bar.setLayoutParams(barParams);
            
            column.setOnClickListener(v -> {
                Toast.makeText(requireContext(), getString(R.string.progress_max, TimeUtils.formatDate(e.getStartTimeMs()), settingsManager.formatWeightDisplay(e.getMaxWeight())), Toast.LENGTH_SHORT).show();
            });
            
            column.addView(bar);
            chartContainer.addView(column);
            
            TextView label = new TextView(requireContext());
            label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            label.setText(TimeUtils.formatDate(e.getStartTimeMs()).substring(0, 5));
            label.setTextSize(10f);
            label.setTextColor(getResources().getColor(R.color.text_secondary, null));
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            chartLabelsContainer.addView(label);
        }
    }
}
