package com.example.fitnessapp.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.fitnessapp.R;
import com.example.fitnessapp.model.WeeklyVolume;
import com.example.fitnessapp.util.SettingsManager;
import com.example.fitnessapp.util.TimeUtils;

import java.util.List;

public class StatsVolumeFragment extends Fragment {

    private WorkoutQuery query;

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        query = new WorkoutQuery();
        return inflater.inflate(R.layout.fragment_stats_volume, container, false);
    }

    @Override public void onResume() {
        super.onResume();
        LinearLayout rows = requireView().findViewById(R.id.volume_weeks);
        TextView status = requireView().findViewById(R.id.volume_status);
        long[] starts = TimeUtils.getLast7WeeksStartMs();
        query.load(requireContext(), repo -> repo.getWeeklyVolumesAdvanced(starts, TimeUtils.getLast7WeeksLabels(starts)),
                weeks -> {
                    status.setVisibility(View.GONE);
                    render(rows, weeks);
                }, () -> {
                    status.setText(R.string.stats_error);
                    status.setVisibility(View.VISIBLE);
                });
    }

    private void render(LinearLayout rows, List<WeeklyVolume> weeks) {
        rows.removeAllViews();
        double max = 0;
        for (WeeklyVolume week : weeks) max = Math.max(max, week.getVolume());
        for (int i = weeks.size() - 1; i >= 0; i--) {
            WeeklyVolume week = weeks.get(i);
            View row = getLayoutInflater().inflate(R.layout.item_stats_weekly, rows, false);
            TextView label = row.findViewById(R.id.tv_week_label);
            TextView value = row.findViewById(R.id.tv_week_volume);
            TextView details = row.findViewById(R.id.tv_week_details);
            ProgressBar bar = row.findViewById(R.id.week_bar);
            label.setText(week.getWeekLabel() + (i == weeks.size() - 1 ? " · laufend" : ""));
            value.setText(week.getVolumeSets() == 0 ? "–" : SettingsManager.formatVolume(week.getVolume()));
            bar.setProgress(max == 0 ? 0 : (int) Math.round(100 * week.getVolume() / max));
            int n = week.getWorkouts();
            details.setText(n == 0 ? "Kein Training" : n + (n == 1 ? " Training" : " Trainings")
                    + " · Sätze gewertet  " + week.getVolumeSets() + "/" + week.getSets());
            rows.addView(row);
        }
    }

    @Override public void onDestroyView() {
        query.close();
        super.onDestroyView();
    }
}
