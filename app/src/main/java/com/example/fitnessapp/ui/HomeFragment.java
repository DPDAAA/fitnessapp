package com.example.fitnessapp.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.example.fitnessapp.R;
import com.example.fitnessapp.ActiveWorkoutActivity;
import android.widget.LinearLayout;
import com.example.fitnessapp.SessionDetailActivity;
import com.example.fitnessapp.model.Session;
import com.example.fitnessapp.model.SessionSummary;
import com.example.fitnessapp.util.TimeUtils;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import com.google.android.material.bottomnavigation.BottomNavigationView;

public class HomeFragment extends Fragment {
    
    private WorkoutQuery query;

    private static class Dashboard {
        boolean active;
        SessionSummary last;
        List<SessionSummary> week;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_home, container, false);
        query = new WorkoutQuery(requireContext(), getViewLifecycleOwner());
        Button btnStartNew = view.findViewById(R.id.btn_start_new);
        btnStartNew.setVisibility(View.GONE);
        btnStartNew.setOnClickListener(v -> {
            if (getActivity() != null) {
                BottomNavigationView nav = getActivity().findViewById(R.id.bottom_navigation);
                if(nav != null) nav.setSelectedItemId(R.id.nav_training);
            }
        });

        view.findViewById(R.id.btn_resume_workout).setOnClickListener(v -> {
            startActivity(new Intent(requireContext(), ActiveWorkoutActivity.class));
        });

        return view;
    }

    @Override public void onViewCreated(android.view.View view, android.os.Bundle state) {
        WorkoutQuery.downloaded.observe(getViewLifecycleOwner(), profile -> {
            if (isResumed() && profile.equals(com.example.fitnessapp.storage.WorkoutProfiles.current(requireContext()))) refresh();
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        View view = requireView();
        query.load(repo -> {
            Dashboard data = new Dashboard();
            data.active = repo.sessions.getActiveSession() != null;
            data.week = repo.sessions.getCompletedSessionsForTimeRange(
                    TimeUtils.getStartOfCurrentWeekMs(), System.currentTimeMillis() + 1);
            if (data.week.isEmpty()) {
                Session last = repo.sessions.getLastCompletedSession();
                if (last != null) data.last = repo.sessions.getSessionSummaryById(last.getId());
            } else {
                data.last = data.week.get(0);
            }
            return data;
        }, data -> render(view, data), () ->
                ((TextView) view.findViewById(R.id.tv_last_workout_date)).setText(R.string.home_load_error));
    }

    private void render(View view, Dashboard data) {
        view.findViewById(R.id.card_active_session).setVisibility(data.active ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.btn_start_new).setVisibility(data.active ? View.GONE : View.VISIBLE);
        SessionSummary last = data.last;
        TextView date = view.findViewById(R.id.tv_last_workout_date);
        TextView preset = view.findViewById(R.id.last_preset);
        TextView stats = view.findViewById(R.id.tv_last_workout_stats);
        View card = view.findViewById(R.id.last_card);
        preset.setVisibility(last == null ? View.GONE : View.VISIBLE);
        stats.setVisibility(last == null ? View.GONE : View.VISIBLE);
        card.setOnClickListener(last == null ? null : v -> open(last));
        card.setClickable(last != null);
        if (last == null) {
            date.setText(R.string.home_no_workout);
        } else {
            date.setText(dateOf(last, "EEEE, d. MMMM yyyy"));
            preset.setText(nameOf(last));
            stats.setText(getString(R.string.home_last_counts, count(last.getExerciseCount(), R.plurals.exercise_count),
                    count(last.getCompletedSets(), R.plurals.set_count)));
        }

        LinearLayout rows = view.findViewById(R.id.week_rows);
        rows.removeAllViews();
        TextView title = addRow(rows);
        title.setText(data.week.isEmpty() ? getString(R.string.home_week_empty)
                : getString(R.string.home_since_monday, count(data.week.size(), R.plurals.workout_count)));
        title.setTextColor(requireContext().getColor(R.color.text_secondary));
        for (SessionSummary session : data.week) {
            TextView row = addRow(rows);
            row.setText(getString(R.string.home_row, dateOf(session, "EE, dd.MM."), nameOf(session)));
            row.setOnClickListener(v -> open(session));
        }
    }

    private TextView addRow(LinearLayout rows) {
        TextView row = (TextView) getLayoutInflater().inflate(R.layout.item_home_workout, rows, false);
        rows.addView(row);
        return row;
    }

    private String count(int n, @androidx.annotation.PluralsRes int resource) {
        return getResources().getQuantityString(resource, n, n);
    }

    private String nameOf(SessionSummary session) {
        String name = session.getPresetName();
        return name == null || name.trim().isEmpty() ? "Ohne Preset" : name;
    }

    private String dateOf(SessionSummary session, String pattern) {
        long start = TimeUtils.parseTimeMs(session.getStartTime());
        return start <= 0 ? "Datum unbekannt" :
                new SimpleDateFormat(pattern, Locale.GERMANY).format(new Date(start));
    }

    private void open(SessionSummary session) {
        startActivity(new Intent(requireContext(), SessionDetailActivity.class)
                .putExtra("SESSION_ID", session.getSessionId()));
    }
}
