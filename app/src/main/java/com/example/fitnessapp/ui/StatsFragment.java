package com.example.fitnessapp.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.example.fitnessapp.R;
import com.example.fitnessapp.model.PeriodStats;
import com.example.fitnessapp.util.SettingsManager;
import com.example.fitnessapp.util.TimeUtils;
import java.util.Locale;

public class StatsFragment extends Fragment {
    private int selectedPeriod = 1;
    private WorkoutQuery query;

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        View view = inflater.inflate(R.layout.fragment_stats_overview, container, false);
        query = new WorkoutQuery();
        if (state != null) selectedPeriod = state.getInt("period", 1);
        Spinner period = view.findViewById(R.id.stats_period);
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(requireContext(), R.array.stats_periods, R.layout.spinner_item_muscle);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item_muscle);
        period.setAdapter(adapter);
        period.setSelection(selectedPeriod);
        period.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View row, int position, long id) {
                if (position == selectedPeriod) return;
                selectedPeriod = position;
                loadStats(view);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        view.findViewById(R.id.btn_nav_volume).setOnClickListener(v -> navigateTo(new StatsVolumeFragment()));
        view.findViewById(R.id.btn_nav_muscles).setOnClickListener(v -> navigateTo(new StatsMuscleFragment()));
        view.findViewById(R.id.btn_nav_progress).setOnClickListener(v -> navigateTo(new StatsProgressSelectionFragment()));
        view.findViewById(R.id.btn_nav_history).setOnClickListener(v -> navigateTo(new StatsHistoryFragment()));
        return view;
    }

    @Override public void onResume() {
        super.onResume();
        if (getView() != null) loadStats(getView());
    }

    private void loadStats(View view) {
        final int days = new int[]{7, 28, 90, 0}[selectedPeriod];
        // Rolling windows have equal durations, including the previous comparison period.
        final long end = System.currentTimeMillis();
        final long span = days * 86400000L;
        final long start = days == 0 ? 0 : end - span;
        TextView status = view.findViewById(R.id.stats_summary);
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.stats_loading);
        view.findViewById(R.id.stats_metrics).setVisibility(View.GONE);
        query.load(requireContext(), repo -> new PeriodStats[]{
                repo.getPeriodStats(start, end),
                days == 0 ? null : repo.getPeriodStats(start - span, start)
        }, result -> render(view, result[0], result[1], days), () -> status.setText(R.string.stats_error));
    }

    private void render(View view, PeriodStats current, PeriodStats previous, int days) {
        TextView status = view.findViewById(R.id.stats_summary);
        if (current.workouts == 0) {
            status.setText(R.string.stats_empty);
            return;
        }
        status.setVisibility(View.GONE);
        view.findViewById(R.id.stats_metrics).setVisibility(View.VISIBLE);
        metric(view, R.id.stats_workouts, "Trainings", String.valueOf(current.workouts),
                days == 0 ? "Insgesamt" : average(current.workouts * 7.0 / days, "Woche"));
        long duration = current.averageDurationMs();
        String time = duration > 0 && duration < 60000 ? "< 1 min" : TimeUtils.formatDurationMs(duration);
        metric(view, R.id.stats_duration, "Ø Dauer", time,
                current.timedWorkouts + "/" + current.workouts + " · bis 150 min");
        metric(view, R.id.stats_sets, "Sätze", String.valueOf(current.sets),
                average(current.averageSets(), "Training"));
        metric(view, R.id.stats_reps, "Wiederholungen", String.valueOf(current.reps),
                average((double) current.reps / current.workouts, "Training"));
        metric(view, R.id.stats_volume, "Trainingsvolumen",
                current.volumeSets == 0 ? "–" : SettingsManager.formatVolume(current.volume),
                "Sätze mit Gewicht und Wiederholungen · " + current.volumeSets + "/" + current.sets);

        TextView comparison = view.findViewById(R.id.stats_comparison);
        comparison.setVisibility(previous == null || previous.workouts == 0 ? View.GONE : View.VISIBLE);
        if (previous != null && previous.workouts > 0) {
            String text = String.format(Locale.GERMANY, "Gegenüber den %d Tagen davor\n%+d Trainings · %+d Sätze",
                    days, current.workouts - previous.workouts, current.sets - previous.sets);
            if (previous.volume > 0 && current.volumeSets > 0) {
                text += String.format(Locale.GERMANY, " · %+.1f %% Volumen", (current.volume / previous.volume - 1) * 100);
            }
            comparison.setText(text);
        }
    }

    private String average(double value, String unit) {
        return String.format(Locale.GERMANY, "Ø %.1f pro %s", value, unit);
    }

    private void metric(View view, int id, String label, String value, String detail) {
        View card = view.findViewById(id);
        ((TextView) card.findViewById(R.id.metric_label)).setText(label);
        ((TextView) card.findViewById(R.id.metric_value)).setText(value);
        ((TextView) card.findViewById(R.id.metric_detail)).setText(detail);
    }

    private void navigateTo(Fragment fragment) {
        getParentFragmentManager().beginTransaction().replace(R.id.fragment_container, fragment).addToBackStack(null).commit();
    }
    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("period", selectedPeriod);
    }
    @Override public void onDestroyView() {
        query.close();
        super.onDestroyView();
    }
}
