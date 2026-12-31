package com.example.fitnessapp.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.fitnessapp.R;
import com.example.fitnessapp.SessionDetailActivity;
import com.example.fitnessapp.adapter.CalendarAdapter;
import com.example.fitnessapp.model.CalendarDay;
import com.example.fitnessapp.util.WorkoutCalendar;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

public class StatsHistoryFragment extends Fragment {
    
    private WorkoutQuery query;
    private RecyclerView recycler;
    private CalendarAdapter adapter;
    private TextView tvMonthYear;
    private Calendar currentDisplayMonth;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_stats_history, container, false);
        
        query = new WorkoutQuery(requireContext(), getViewLifecycleOwner());
        adapter = null;
        recycler = view.findViewById(R.id.recycler_calendar);
        tvMonthYear = view.findViewById(R.id.tv_month_year);
        
        // 7 columns for 7 days a week
        recycler.setLayoutManager(new GridLayoutManager(getContext(), 7));
        
        currentDisplayMonth = Calendar.getInstance();
        currentDisplayMonth.set(Calendar.DAY_OF_MONTH, 1);
        if (savedInstanceState != null) {
            currentDisplayMonth.set(Calendar.YEAR, savedInstanceState.getInt("year", currentDisplayMonth.get(Calendar.YEAR)));
            currentDisplayMonth.set(Calendar.MONTH, savedInstanceState.getInt("month", currentDisplayMonth.get(Calendar.MONTH)));
        }
        currentDisplayMonth.set(Calendar.HOUR_OF_DAY, 0);
        currentDisplayMonth.set(Calendar.MINUTE, 0);
        currentDisplayMonth.set(Calendar.SECOND, 0);
        currentDisplayMonth.set(Calendar.MILLISECOND, 0);
        
        view.findViewById(R.id.btn_prev_month).setOnClickListener(v -> {
            currentDisplayMonth.add(Calendar.MONTH, -1);
            loadCalendar();
        });
        
        view.findViewById(R.id.btn_next_month).setOnClickListener(v -> {
            currentDisplayMonth.add(Calendar.MONTH, 1);
            loadCalendar();
        });
        
        return view;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("year", currentDisplayMonth.get(Calendar.YEAR));
        out.putInt("month", currentDisplayMonth.get(Calendar.MONTH));
    }

    @Override
    public void onResume() {
        super.onResume();
        loadCalendar();
    }

    private void loadCalendar() {
        Calendar first = (Calendar) currentDisplayMonth.clone();
        tvMonthYear.setText(new SimpleDateFormat("MMMM yyyy", Locale.GERMANY).format(first.getTime()));
        Calendar next = (Calendar) first.clone();
        next.add(Calendar.MONTH, 1);
        query.load(repo -> WorkoutCalendar.month(first, repo.sessions.getCompletedSessionsForTimeRange(
                first.getTimeInMillis(), next.getTimeInMillis())), days -> {
            if (adapter == null) {
                adapter = new CalendarAdapter(days, this::onDayClicked);
                recycler.setAdapter(adapter);
            } else {
                adapter.updateData(days);
            }
        });
    }

    private void onDayClicked(CalendarDay day) {
        if (!day.isCurrentMonth() || day.getSessions().isEmpty()) return;
        
        if (day.getSessions().size() == 1) {
            openSessionDetail(day.getSessions().get(0).getSessionId());
        } else {
            // Open Dialog with multiple sessions
            MultiSessionDialog dialog = new MultiSessionDialog(requireContext(), day.getSessions(), this::openSessionDetail);
            dialog.show();
        }
    }
    
    private void openSessionDetail(long sessionId) {
        Intent intent = new Intent(getContext(), SessionDetailActivity.class);
        intent.putExtra("SESSION_ID", sessionId);
        startActivity(intent);
    }
}
