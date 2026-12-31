package com.example.fitnessapp;

import android.os.Bundle;
import android.widget.TextView;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.fitnessapp.adapter.SessionDetailExerciseAdapter;
import com.example.fitnessapp.storage.WorkoutRows;
import com.example.fitnessapp.model.SessionSummary;
import com.example.fitnessapp.ui.WorkoutQuery;
import com.example.fitnessapp.util.SettingsManager;
import com.example.fitnessapp.util.TimeUtils;

public class SessionDetailActivity extends AppCompatActivity {

    private WorkoutQuery query;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_session_detail);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        long sessionId = getIntent().getLongExtra("SESSION_ID", -1);
        if (sessionId == -1) {
            finish();
            return;
        }

        query = new WorkoutQuery(this, this);

        query.load(repo -> new android.util.Pair<>(repo.sessions.getSessionSummaryById(sessionId),
                new WorkoutRows(repo, sessionId, false)), data -> {
            SessionSummary summary = data.first;
            if (summary == null) {
                finish();
                return;
            }

            TextView tvDate = findViewById(R.id.tv_detail_date);
            TextView tvTime = findViewById(R.id.tv_detail_time);
            TextView tvDuration = findViewById(R.id.tv_detail_duration);
            TextView tvStats = findViewById(R.id.tv_detail_stats);

            long startMs = TimeUtils.parseTimeMs(summary.getStartTime());
            long endMs = TimeUtils.parseTimeMs(summary.getEndTime());

            tvDate.setText(TimeUtils.formatDate(startMs));

            String timeStr = TimeUtils.formatTime(startMs);
            if (endMs > 0) {
                timeStr += " - " + TimeUtils.formatTime(endMs);
            }
            tvTime.setText(timeStr);
            tvDuration.setText(TimeUtils.formatDuration(startMs, endMs));

            SettingsManager settingsManager = new SettingsManager(this);

            int exercises = summary.getExerciseCount();
            int sets = summary.getCompletedSets();
            tvStats.setText(getString(R.string.session_summary,
                    getResources().getQuantityString(R.plurals.exercise_count, exercises, exercises),
                    getResources().getQuantityString(R.plurals.set_count, sets, sets),
                    SettingsManager.formatVolume(summary.getTotalVolume())));

            RecyclerView recycler = findViewById(R.id.recycler_detail_exercises);
            recycler.setLayoutManager(new LinearLayoutManager(this));

            recycler.setAdapter(new SessionDetailExerciseAdapter(data.second, settingsManager));
        });
    }
}
