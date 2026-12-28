package com.example.fitnessapp.ui;

import android.app.Dialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import com.example.fitnessapp.R;
import com.example.fitnessapp.model.WorkoutSet;
import com.example.fitnessapp.storage.WorkoutRepository;

public class SetNoteDialog extends DialogFragment {
    public static final String RESULT_KEY = "set_note_saved";
    private EditText input;

    public static SetNoteDialog newInstance(WorkoutSet set) {
        SetNoteDialog dialog = new SetNoteDialog();
        Bundle args = new Bundle();
        args.putLong("exercise_id", set.getSessionExerciseId());
        args.putLong("set_id", set.getId());
        args.putString("note", set.getNote());
        dialog.setArguments(args);
        return dialog;
    }

    @NonNull @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(3);
        input.setHint(R.string.set_note_hint);
        input.setText(savedInstanceState == null ? requireArguments().getString("note") : savedInstanceState.getString("draft"));
        return new AlertDialog.Builder(requireContext()).setTitle(R.string.set_note_title)
                .setView(input).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.set_note_save, null).create();
    }

    @Override public void onStart() {
        super.onStart();
        ((AlertDialog) requireDialog()).getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            WorkoutRepository repo = new WorkoutRepository(requireContext());
            try {
                if (repo.updateWorkoutSetNote(requireArguments().getLong("set_id"), input.getText().toString().trim()) != 1) {
                    Toast.makeText(requireContext(), R.string.set_note_error, Toast.LENGTH_LONG).show();
                    return;
                }
                getParentFragmentManager().setFragmentResult(RESULT_KEY, requireArguments());
                dismiss();
            } catch (android.database.SQLException e) {
                Toast.makeText(requireContext(), R.string.set_note_error, Toast.LENGTH_LONG).show();
            } finally {
                repo.close();
            }
        });
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("draft", input.getText().toString());
    }
}
