package com.example.fitnessapp;

import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import static org.junit.Assert.assertTrue;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.ui.SetNoteDialog;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;

@RunWith(AndroidJUnit4.class)
public class TrackingUiTest {
    @Test public void noteDraftSurvivesActivityRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                WorkoutSet set = new WorkoutSet(1, 1, 1, 10, 20.0, true);
                SetNoteDialog.newInstance(set).show(activity.getSupportFragmentManager(), "note_test");
            });
            onView(withHint(R.string.set_note_hint)).perform(replaceText("Griff angepasst"), closeSoftKeyboard());
            scenario.recreate();
            onView(withHint(R.string.set_note_hint)).check(matches(withText("Griff angepasst")));
            onView(withText(android.R.string.cancel)).perform(click());
        }
    }

    @Test public void statisticsScreenCanBeRecreated() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.nav_stats)).perform(click());
            onView(withId(R.id.stats_period)).check(matches(isDisplayed()));
            scenario.recreate();
            onView(withId(R.id.stats_period)).check(matches(isDisplayed()));
        }
    }

    @Test public void metricCardsHaveRoomForValuesInsideScrollView() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                // Measure the populated layout without writing workouts to the app database.
                View screen = activity.getLayoutInflater().inflate(R.layout.fragment_stats_overview, null);
                screen.findViewById(R.id.stats_metrics).setVisibility(View.VISIBLE);
                int[] ids = {R.id.stats_workouts, R.id.stats_duration, R.id.stats_sets, R.id.stats_reps};
                for (int id : ids) {
                    TextView value = screen.findViewById(id).findViewById(R.id.metric_value);
                    value.setText("54 min");
                }
                int width = (int) (360 * activity.getResources().getDisplayMetrics().density);
                screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(width * 2, View.MeasureSpec.EXACTLY));
                for (int id : ids) {
                    View card = screen.findViewById(id);
                    TextView value = card.findViewById(R.id.metric_value);
                    assertTrue(card.getMeasuredHeight() >= value.getLineHeight());
                }
            });
        }
    }
}
