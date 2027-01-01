package com.example.fitnessapp.auth;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutProfiles;

public final class AccountFragment extends Fragment {
    private AccountViewModel account;
    private final ActivityResultLauncher<Intent> browser = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> account.result(result.getData()));

    public AccountFragment() {
        super(R.layout.fragment_account);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        account = new ViewModelProvider(requireActivity()).get(AccountViewModel.class);
        TextView status = view.findViewById(R.id.account_status);
        TextView syncHint = view.findViewById(R.id.account_sync_hint);
        Button action = view.findViewById(R.id.account_action);
        Button forget = view.findViewById(R.id.account_forget);
        WorkoutSync.blocked.observe(getViewLifecycleOwner(), profile -> {
            if (account.status.getValue() == R.string.account_connected) syncHint.setText(syncMessage());
        });
        account.status.observe(getViewLifecycleOwner(), message -> {
            boolean connected = message == R.string.account_connected;
            boolean choice = message == R.string.account_choice;
            boolean retry = message == R.string.account_offline || message == R.string.account_profile_error;
            status.setText((connected || choice) && account.username != null
                    ? getString(choice ? R.string.account_choice_for : R.string.account_connected_as, account.username)
                    : getString(message));
            syncHint.setText(choice ? R.string.account_move_hint : syncMessage());
            syncHint.setVisibility(connected || choice ? View.VISIBLE : View.GONE);
            forget.setVisibility(retry || choice ? View.VISIBLE : View.GONE);
            forget.setText(choice ? R.string.account_separate : R.string.account_logout);
            forget.setOnClickListener(v -> {
                if (choice) account.choose(WorkoutProfiles.Choice.KEEP_SEPARATE);
                else account.logout();
            });
            action.setEnabled(message != R.string.account_busy && message != R.string.account_browser);
            action.setText(choice ? R.string.account_move : connected ? R.string.account_logout
                    : retry ? R.string.account_retry : R.string.account_login);
            action.setOnClickListener(v -> {
                if (choice) account.choose(WorkoutProfiles.Choice.MOVE);
                else if (connected) account.logout();
                else if (retry) account.restore();
                else {
                    try {
                        browser.launch(account.login());
                    } catch (ActivityNotFoundException e) {
                        account.status.setValue(R.string.account_no_browser);
                    }
                }
            });
        });
    }

    private int syncMessage() {
        return WorkoutProfiles.current(requireContext()).equals(WorkoutSync.blocked.getValue())
                ? R.string.account_sync_blocked : R.string.account_sync_hint;
    }

    @Override public void onResume() {
        super.onResume();
        account.refreshIfNeeded();
    }
}
