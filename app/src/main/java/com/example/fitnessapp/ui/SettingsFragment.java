package com.example.fitnessapp.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.net.Uri;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import android.widget.TextView;
import com.example.fitnessapp.BuildConfig;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutProfiles;

import com.example.fitnessapp.util.BackupManager;
import com.example.fitnessapp.util.SettingsManager;
import com.example.fitnessapp.util.TimeUtils;
import com.google.android.material.switchmaterial.SwitchMaterial;
import java.io.InputStream;
import java.io.OutputStream;

public class SettingsFragment extends Fragment {
    
    private SettingsManager settingsManager;
    private WorkoutQuery query;
    private ExecutorService worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog confirmation;
    private String pickerProfile;
    
    private final ActivityResultLauncher<String> createBackupLauncher = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/zip"),
            uri -> {
                if (uri != null && sameProfile()) performBackup(uri);
            }
    );

    private final ActivityResultLauncher<String[]> restoreBackupLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri != null && sameProfile()) inspectAndRestoreBackup(uri);
            }
    );
    
    private boolean sameProfile() {
        return WorkoutProfiles.current(requireContext()).equals(pickerProfile);
    }

    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("picker_profile", pickerProfile);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_settings, container, false);
        if (savedInstanceState != null) pickerProfile = savedInstanceState.getString("picker_profile");
        TextView version = view.findViewById(R.id.app_version);
        version.setText(getString(R.string.app_version, getString(R.string.brand_badge),
                BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        settingsManager = new SettingsManager(requireContext());
        query = new WorkoutQuery(requireContext(), getViewLifecycleOwner());
        worker = Executors.newSingleThreadExecutor();
        
        SwitchMaterial switchScreenOn = view.findViewById(R.id.switch_screen_on);
        
        switchScreenOn.setChecked(settingsManager.isKeepScreenOnEnabled());
        
        switchScreenOn.setOnCheckedChangeListener((btn, isChecked) -> {
            settingsManager.setKeepScreenOnEnabled(isChecked);
        });
        
        view.findViewById(R.id.btn_backup_create).setOnClickListener(v -> {
            query.load(repo -> repo.sessions.getActiveSession() != null, active -> {
                if (active) {
                    Toast.makeText(getContext(), R.string.backup_active, Toast.LENGTH_LONG).show();
                    return;
                }
                pickerProfile = WorkoutProfiles.current(requireContext());
                createBackupLauncher.launch("fitnessapp_backup.zip");
            });
        });

        view.findViewById(R.id.btn_backup_restore).setOnClickListener(v -> {
            query.load(repo -> repo.sessions.getActiveSession() != null, active -> {
                if (active) {
                    Toast.makeText(getContext(), R.string.backup_active, Toast.LENGTH_LONG).show();
                    return;
                }
                pickerProfile = WorkoutProfiles.current(requireContext());
                restoreBackupLauncher.launch(new String[]{"application/zip", "application/octet-stream"});
            });
        });
        
        return view;
    }
    
    private void setBusy(View view, boolean busy) {
        view.findViewById(R.id.btn_backup_create).setEnabled(!busy);
        view.findViewById(R.id.btn_backup_restore).setEnabled(!busy);
    }

    private void performBackup(Uri uri) {
        View view = requireView();
        Context app = requireContext().getApplicationContext();
        BackupManager manager = new BackupManager(app);
        setBusy(view, true);
        worker.execute(() -> {
            try {
                OutputStream out = app.getContentResolver().openOutputStream(uri, "wt");
                if (out == null) throw new IOException();
                report(view, manager.createBackup(out).message);
            } catch (IOException | RuntimeException e) {
                report(view, "Backup konnte nicht geschrieben werden.");
            }
        });
    }

    private void report(View view, String message) {
        main.post(() -> {
            if (getView() != view) return;
            setBusy(view, false);
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
        });
    }

    private void inspectAndRestoreBackup(Uri uri) {
        View view = requireView();
        Context app = requireContext().getApplicationContext();
        BackupManager manager = new BackupManager(app);
        setBusy(view, true);
        worker.execute(() -> {
            try {
                InputStream in = app.getContentResolver().openInputStream(uri);
                if (in == null) throw new IOException();
                BackupManager.RestoreMetadata meta = manager.inspectBackup(in);
                if (!meta.valid) {
                    report(view, meta.message);
                    return;
                }
                main.post(() -> {
                    if (getView() != view) meta.close();
                    else confirmRestore(view, manager, meta);
                });
            } catch (IOException | RuntimeException e) {
                report(view, "Backup konnte nicht gelesen werden.");
            }
        });
    }

    private void confirmRestore(View view, BackupManager manager, BackupManager.RestoreMetadata meta) {
        String msg = "Backup vom " + TimeUtils.formatDate(meta.createdAtMs) + " "
                + TimeUtils.formatTime(meta.createdAtMs) + " Uhr\n\n"
                + "Trainings: " + meta.workouts + " · Übungen: " + meta.exercises
                + " · Presets: " + meta.presets + "\n\nDas Backup ersetzt die Trainingsdaten im aktuellen Profil.";
        confirmation = new AlertDialog.Builder(requireContext(), android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.backup_restore_question)
                .setMessage(msg)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_restore, (dialog, which) -> {
                    // The worker now owns the snapshot, including cleanup after rotation.
                    confirmation.setOnDismissListener(null);
                    confirmation = null;
                    worker.execute(() -> {
                        BackupManager.BackupResult result = manager.executeRestore(meta);
                        report(view, result.message);
                        if (result.success) main.post(() -> {
                            if (getView() == view) requireActivity().recreate();
                        });
                    });
                }).create();
        confirmation.setOnDismissListener(dialog -> {
            meta.close();
            if (getView() == view) setBusy(view, false);
        });
        confirmation.show();
    }

    @Override public void onDestroyView() {
        if (confirmation != null) confirmation.dismiss();
        confirmation = null;
        worker.shutdown();

        super.onDestroyView();
    }
}
