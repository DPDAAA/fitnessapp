package com.example.fitnessapp.auth;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutConflict;
import com.example.fitnessapp.storage.WorkoutConflict.Choice;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.function.Consumer;

final class ConflictDialog {
    private ConflictDialog() {}

    static AlertDialog show(Context context, WorkoutConflict item, Consumer<Choice> apply) throws JSONException {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_workout_conflict, null);
        RadioGroup options = view.findViewById(R.id.conflict_options);
        JSONObject device = item.snapshot(Choice.DEVICE);
        JSONObject server = item.snapshot(Choice.SERVER);
        describe(view.findViewById(R.id.conflict_device), R.string.conflict_device, device);
        describe(view.findViewById(R.id.conflict_server), R.string.conflict_server, server);
        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.conflict_title)
                .setView(view)
                .setNegativeButton(R.string.conflict_later, null)
                .setPositiveButton(R.string.conflict_apply, (d, which) -> apply.accept(
                        options.getCheckedRadioButtonId() == R.id.conflict_device ? Choice.DEVICE : Choice.SERVER))
                .show();
        Button confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        confirm.setEnabled(false);
        options.setOnCheckedChangeListener((group, id) -> {
            boolean deleted = (id == R.id.conflict_device ? device : server) == null;
            confirm.setText(deleted ? R.string.conflict_delete : R.string.conflict_apply);
            confirm.setEnabled(true);
        });
        return dialog;
    }

    private static void describe(TextView view, int title, JSONObject workout) throws JSONException {
        Context context = view.getContext();
        SpannableStringBuilder text = new SpannableStringBuilder(context.getString(title));
        text.setSpan(new StyleSpan(Typeface.BOLD), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(context.getColor(R.color.brand_accent)),
                0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (workout == null) {
            view.setText(text.append("\n").append(context.getString(R.string.conflict_deleted)));
            return;
        }
        SimpleDateFormat time = new SimpleDateFormat("dd.MM.yyyy · HH:mm:ss", Locale.GERMANY);
        text.append("\n").append(workout.isNull("presetName") ? context.getString(R.string.conflict_free)
                : workout.getString("presetName"));
        text.append("\n").append(time.format(new Date(workout.getLong("startedAtMs"))));
        text.append(" – ").append(new SimpleDateFormat("HH:mm:ss", Locale.GERMANY)
                .format(new Date(workout.getLong("endedAtMs"))));
        JSONArray exercises = workout.getJSONArray("exercises");
        for (int i = 0; i < exercises.length(); i++) {
            JSONObject exercise = exercises.getJSONObject(i);
            text.append("\n\n").append(exercise.getString("name")).append(" · ").append(exercise.getString("muscleGroup"));
            JSONArray sets = exercise.getJSONArray("sets");
            for (int k = 0; k < sets.length(); k++) {
                JSONObject set = sets.getJSONObject(k);
                text.append(set.getBoolean("completed") ? "\n✓ " : "\n○ ");
                text.append(context.getString(R.string.conflict_set, set.isNull("reps") ? "–" : set.getString("reps"),
                        set.isNull("weightKg") ? "–" : set.getString("weightKg").replace('.', ',')));
                if (!set.isNull("note") && !set.getString("note").isEmpty()) text.append(" · ").append(set.getString("note"));
            }
        }
        view.setText(text);
    }
}
