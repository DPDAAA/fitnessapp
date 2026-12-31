package com.example.fitnessapp;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.fitnessapp.adapter.ActiveExerciseAdapter;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutRepository;
import com.example.fitnessapp.storage.WorkoutRows;
import com.example.fitnessapp.ui.WorkoutQuery;
import android.widget.TextView;
import android.widget.EditText;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.Lifecycle;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import androidx.test.core.app.ActivityScenario;
import static org.junit.Assert.assertTrue;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.ui.SetNoteDialog;
import com.example.fitnessapp.ui.ExerciseEditorDialog;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;

@RunWith(AndroidJUnit4.class)
public class TrackingUiTest {
    @Test public void exerciseEditorRestoresNameAndMuscle() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                ExerciseEditorDialog editor = ExerciseEditorDialog.newInstance(0, "", "");
                editor.showNow(activity.getSupportFragmentManager(), "exercise_test");
                EditText name = editor.requireDialog().findViewById(R.id.edit_name);
                android.widget.Spinner muscle = editor.requireDialog().findViewById(R.id.spinner_muscle);
                name.setText("Kabelzug");
                muscle.setSelection(1);
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                DialogFragment editor = (DialogFragment) activity.getSupportFragmentManager()
                        .findFragmentByTag("exercise_test");
                EditText name = editor.requireDialog().findViewById(R.id.edit_name);
                android.widget.Spinner muscle = editor.requireDialog().findViewById(R.id.spinner_muscle);
                assertEquals("Kabelzug", name.getText().toString());
                assertEquals(1, muscle.getSelectedItemPosition());
            });
        }
    }

    @Test public void noteDraftSurvivesActivityRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                WorkoutSet set = new WorkoutSet(1, 1, 1, 10, 20.0, true);
                SetNoteDialog.newInstance(set).showNow(activity.getSupportFragmentManager(), "note_test");
            });
            onView(withHint(R.string.set_note_hint)).inRoot(isDialog())
                    .perform(replaceText("Griff angepasst"), closeSoftKeyboard());
            scenario.recreate();
            onView(withHint(R.string.set_note_hint)).inRoot(isDialog()).check(matches(withText("Griff angepasst")));
            onView(withText(android.R.string.cancel)).inRoot(isDialog()).perform(click());
        }
    }

    @Test public void presetDraftSurvivesBackgroundAndRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.nav_training)).perform(click());
            onView(withId(R.id.fab_add_preset)).perform(click());
            scenario.onActivity(activity -> presetInput(activity).setText("Oberkörper"));
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.recreate();
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(activity -> assertEquals("Oberkörper", presetInput(activity).getText().toString()));
        }
    }

    private EditText presetInput(MainActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager().findFragmentById(R.id.fragment_container)
                .getChildFragmentManager();
        DialogFragment dialog = (DialogFragment) manager.findFragmentByTag("preset_name");
        assertNotNull(dialog);
        return dialog.requireDialog().findViewById(android.R.id.input);
    }

    @Test public void historyRestoresMonthAndDoesNotLeakIntoOtherTabs() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.nav_stats)).perform(click());
            scenario.onActivity(activity -> activity.findViewById(R.id.btn_nav_history).performClick());
            onView(withId(R.id.btn_prev_month)).perform(click());
            String[] month = new String[1];
            scenario.onActivity(activity -> month[0] = ((TextView) activity.findViewById(R.id.tv_month_year)).getText().toString());
            scenario.recreate();
            onView(withId(R.id.tv_month_year)).check(matches(withText(month[0])));
            onView(withId(R.id.nav_training)).perform(click());
            scenario.onActivity(activity -> assertEquals(0, activity.getSupportFragmentManager().getBackStackEntryCount()));
        }
    }

    @Test public void decimalDraftReturnsToItsExerciseAfterRebinding() {
        Context context = new TestDatabaseContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
        try (WorkoutRepository repo = new WorkoutRepository(context);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            long session = repo.sessions.startSession(null, "1000");
            long first = repo.sessions.appendSessionExercise(session, null, "Press", "Chest");
            long second = repo.sessions.appendSessionExercise(session, null, "Row", "Back");
            repo.sets.insertWorkoutSet(new WorkoutSet(first, 1, 10, 25.0, false));
            repo.sets.insertWorkoutSet(new WorkoutSet(second, 1, 10, 80.0, false));
            WorkoutRows original = new WorkoutRows(repo, session, true);
            WorkoutRows restored = new WorkoutRows(repo, session, true);
            Bundle[] saved = new Bundle[1];
            scenario.onActivity(activity -> {
                RecyclerView list = showRows(activity, context, original, null);
                EditText weight = weightAt(list, 1);
                weight.requestFocus();
                weight.setText("80,");
                weight.setSelection(3);
                saved[0] = ((ActiveExerciseAdapter) list.getAdapter()).saveInput(weight);
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                RecyclerView list = showRows(activity, context, restored, saved[0]);
                assertEquals("25", weightAt(list, 0).getText().toString());
                assertEquals("80,", weightAt(list, 1).getText().toString());
            });
        } finally {
            context.deleteDatabase(WorkoutDbHelper.DATABASE_NAME);
        }
    }

    private RecyclerView showRows(MainActivity activity, Context context, WorkoutRows rows, Bundle draft) {
        RecyclerView list = new RecyclerView(activity);
        list.setLayoutManager(new LinearLayoutManager(activity));
        ActiveExerciseAdapter adapter = new ActiveExerciseAdapter(rows, new WorkoutQuery(context, activity),
                () -> {}, () -> {}, ignored -> {});
        adapter.restoreInput(draft);
        list.setAdapter(adapter);
        activity.addContentView(list, new FrameLayout.LayoutParams(-1, -1));
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 4000);
        return list;
    }

    private EditText weightAt(RecyclerView list, int position) {
        return list.findViewHolderForAdapterPosition(position).itemView.findViewById(R.id.edit_weight);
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
