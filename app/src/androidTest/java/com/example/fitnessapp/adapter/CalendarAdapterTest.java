package com.example.fitnessapp.adapter;

import android.view.View;
import android.widget.FrameLayout;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.example.fitnessapp.MainActivity;
import com.example.fitnessapp.model.CalendarDay;
import com.example.fitnessapp.model.SessionSummary;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CalendarAdapterTest {
    @Test public void recycledCellClearsPreviousTrainingLabelAndClickTarget() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                SessionSummary first = new SessionSummary(1, "1000", null, 1, 1, 10, "Push");
                SessionSummary second = new SessionSummary(2, "2000", null, 1, 1, 10, "Pull");
                CalendarDay once = new CalendarDay(4, true, Collections.singletonList(first));
                CalendarDay twice = new CalendarDay(5, true, Arrays.asList(first, second));
                CalendarDay empty = new CalendarDay(6, true, Collections.emptyList());
                CalendarDay[] selected = new CalendarDay[1];
                CalendarAdapter adapter = new CalendarAdapter(Arrays.asList(once, twice, empty), day -> selected[0] = day);
                CalendarAdapter.ViewHolder holder = adapter.onCreateViewHolder(new FrameLayout(activity), 0);
                View cell = holder.itemView;
                adapter.onBindViewHolder(holder, 0);
                assertEquals("4. · 1 Training", cell.getContentDescription().toString());
                adapter.onBindViewHolder(holder, 1);
                assertEquals("5. · 2 Trainings", cell.getContentDescription().toString());
                assertTrue(cell.performClick());
                assertSame(twice, selected[0]);
                adapter.onBindViewHolder(holder, 2);
                assertNull(cell.getContentDescription());
                assertFalse(cell.isClickable());
                assertFalse(cell.performClick());
                adapter.updateData(Collections.singletonList(new CalendarDay(0, false, Collections.emptyList())));
                adapter.onBindViewHolder(holder, 0);
                assertEquals("", holder.tvDayNumber.getText().toString());
                assertFalse(cell.isClickable());
            });
        }
    }
}
