package com.example.fitnessapp.auth;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutProfiles;
import com.example.fitnessapp.storage.WorkoutConflict;
import com.example.fitnessapp.ui.WorkoutQuery;

import org.json.JSONException;

public final class AccountFragment extends Fragment {
    private AccountViewModel account;
    private androidx.appcompat.app.AlertDialog comparison;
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
        WorkoutSync.blocked.observe(getViewLifecycleOwner(), profile -> renderSync(view));
        WorkoutSync.conflict.observe(getViewLifecycleOwner(), conflict -> renderSync(view));
        account.status.observe(getViewLifecycleOwner(), message -> {
            boolean connected = message == R.string.account_connected;
            boolean choice = message == R.string.account_choice;
            boolean retry = message == R.string.account_offline || message == R.string.account_profile_error;
            status.setText((connected || choice) && account.username != null
                    ? getString(choice ? R.string.account_choice_for : R.string.account_connected_as, account.username)
                    : getString(message));
            if (choice) syncHint.setText(R.string.account_move_hint);
            renderSync(view);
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

    private void renderSync(View view) {
        boolean connected = account.status.getValue() == R.string.account_connected;
        WorkoutConflict item = WorkoutSync.conflict.getValue();
        boolean available = connected && item != null && item.active(requireContext());
        Button compare = view.findViewById(R.id.account_compare);
        compare.setVisibility(available ? View.VISIBLE : View.GONE);
        if (!available && comparison != null) comparison.dismiss();
        if (!connected) return;
        boolean blocked = WorkoutProfiles.current(requireContext()).equals(WorkoutSync.blocked.getValue());
        TextView hint = view.findViewById(R.id.account_sync_hint);
        hint.setText(available ? R.string.conflict_hint : blocked ? R.string.account_sync_blocked : R.string.account_sync_hint);
        Button logout = view.findViewById(R.id.account_action);
        logout.setBackgroundTintList(android.content.res.ColorStateList.valueOf(requireContext().getColor(
                available ? R.color.black_surface_light : R.color.dark_red)));
        compare.setOnClickListener(v -> {
            try {
                comparison = ConflictDialog.show(requireContext(), item, side -> resolve(item, side));
            } catch (JSONException e) {
                Toast.makeText(requireContext(), R.string.account_sync_blocked, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void resolve(WorkoutConflict item, WorkoutConflict.Choice side) {
        android.content.Context app = requireContext().getApplicationContext();
        WorkoutQuery.changeProfile(() -> {
            try {
                boolean applied = item.resolve(app, side);
                if (!item.active(app)) return;
                if (applied) WorkoutQuery.downloaded.postValue(WorkoutProfiles.current(app));
                WorkoutSync.conflict.postValue(null);
                WorkoutSync.schedule(app);
                showResult(item, applied ? R.string.conflict_saved : R.string.conflict_stale);
            } catch (JSONException | RuntimeException e) {
                showResult(item, R.string.account_sync_blocked);
            }
        });
    }

    private void showResult(WorkoutConflict item, int message) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            if (isAdded() && item.active(requireContext())) {
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override public void onDestroyView() {
        if (comparison != null) comparison.dismiss();
        comparison = null;
        super.onDestroyView();
    }

    @Override public void onResume() {
        super.onResume();
        account.refreshIfNeeded();
    }
}
