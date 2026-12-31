package com.example.fitnessapp.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Bundle;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;

import com.example.fitnessapp.R;

/** DialogFragment restores the draft and cursor via the input's stable view ID. */
public class PresetNameDialog extends DialogFragment {
    public static final String RESULT = "preset_name";

    public static PresetNameDialog newInstance(String existingName) {
        PresetNameDialog dialog = new PresetNameDialog();
        Bundle args = new Bundle();
        args.putString("name", existingName);
        dialog.setArguments(args);
        return dialog;
    }

    @NonNull @Override public Dialog onCreateDialog(Bundle state) {
        String name = requireArguments().getString("name");
        EditText input = new EditText(requireContext());
        input.setId(android.R.id.input);
        input.setText(name);
        input.setHint(R.string.preset_name_hint);
        input.setTextColor(getResources().getColor(R.color.text_primary, null));
        input.setHintTextColor(getResources().getColor(R.color.text_secondary, null));
        return new AlertDialog.Builder(requireContext(), android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(name == null ? R.string.preset_create : R.string.preset_rename)
                .setView(input)
                .setPositiveButton(name == null ? R.string.action_create : R.string.action_save, (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    if (value.isEmpty()) return;
                    Bundle result = new Bundle();
                    result.putString("name", value);
                    getParentFragmentManager().setFragmentResult(RESULT, result);
                })
                .setNegativeButton(R.string.action_cancel, null)
                .create();
    }
}
