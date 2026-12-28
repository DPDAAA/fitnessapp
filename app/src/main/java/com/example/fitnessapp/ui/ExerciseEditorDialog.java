package com.example.fitnessapp.ui;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import com.example.fitnessapp.R;
import com.example.fitnessapp.model.Exercise;
import com.example.fitnessapp.storage.WorkoutRepository;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Shared editor for catalog exercises; session snapshots remain unchanged. */
public class ExerciseEditorDialog extends DialogFragment {
    public static final String RESULT_KEY = "exercise_saved";

    public static ExerciseEditorDialog newInstance(long id, String name, String muscle) {
        ExerciseEditorDialog dialog = new ExerciseEditorDialog();
        Bundle args = new Bundle();
        args.putLong("id", id);
        args.putString("name", name);
        args.putString("muscle", muscle);
        dialog.setArguments(args);
        return dialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Bundle args = requireArguments();
        long id = args.getLong("id");
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_create_exercise, null);
        ((TextView) view.findViewById(R.id.tv_editor_title)).setText(
                id == 0 ? R.string.exercise_create : R.string.exercise_edit);
        view.findViewById(R.id.tv_edit_scope).setVisibility(id == 0 ? View.GONE : View.VISIBLE);
        EditText name = view.findViewById(R.id.edit_name);
        name.setText(args.getString("name"));
        Spinner muscle = view.findViewById(R.id.spinner_muscle);
        List<String> groups = new ArrayList<>(Arrays.asList(getResources().getStringArray(R.array.muscle_groups)));
        String current = args.getString("muscle", "");
        // Preserve legacy/custom values until the user explicitly changes the category.
        if (!current.isEmpty() && !groups.contains(current)) groups.add(current);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(), R.layout.spinner_item_muscle, groups);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item_muscle);
        muscle.setAdapter(adapter);
        if (groups.contains(current)) muscle.setSelection(groups.indexOf(current));
        view.findViewById(R.id.btn_cancel).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.btn_save).setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) {
                name.setError(getString(R.string.exercise_name_required));
                return;
            }
            WorkoutRepository repo = new WorkoutRepository(requireContext());
            try {
                Exercise exercise = new Exercise(id, value, muscle.getSelectedItem().toString());
                long savedId = id == 0 ? repo.insertExercise(exercise) : id;
                boolean saved = id == 0 ? savedId != -1 : repo.updateExercise(exercise) == 1;
                if (!saved) {
                    Toast.makeText(requireContext(), R.string.exercise_save_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                Bundle result = new Bundle();
                result.putLong("id", savedId);
                result.putString("muscle", exercise.getMuscleGroup());
                getParentFragmentManager().setFragmentResult(RESULT_KEY, result);
                dismiss();
            } catch (android.database.SQLException e) {
                Toast.makeText(requireContext(), R.string.exercise_save_failed, Toast.LENGTH_LONG).show();
            } finally {
                repo.close();
            }
        });
        return new AlertDialog.Builder(requireContext()).setView(view).create();
    }
}
