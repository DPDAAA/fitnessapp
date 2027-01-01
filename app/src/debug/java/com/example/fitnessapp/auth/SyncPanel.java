package com.example.fitnessapp.auth;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.lifecycle.LifecycleOwner;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.example.fitnessapp.R;
import com.example.fitnessapp.storage.WorkoutConflict;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutProfiles;
import com.example.fitnessapp.ui.WorkoutQuery;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class SyncPanel {
    private final Context app;
    private final View panel;
    private final Button now;
    private final AccountViewModel account;
    private final WorkoutQuery query;
    private boolean running;
    private boolean queued;
    private long offlineSince;

    SyncPanel(View root, LifecycleOwner owner, AccountViewModel account) {
        this.account = account;
        panel = root.findViewById(R.id.sync_panel);
        now = root.findViewById(R.id.sync_now);
        app = root.getContext().getApplicationContext();
        query = new WorkoutQuery(app, owner);
        WorkManager.getInstance(app).getWorkInfosByTagLiveData(WorkoutSync.class.getName())
                .observe(owner, this::onWorkChanged);
        account.status.observe(owner, state -> {
            if (state == R.string.account_offline) offlineSince = System.currentTimeMillis();
            refresh();
        });
        WorkoutSync.conflict.observe(owner, ignored -> refresh());
    }

    private void onWorkChanged(List<WorkInfo> jobs) {
        running = false;
        queued = false;
        for (WorkInfo job : jobs) {
            if (job.getState() == WorkInfo.State.RUNNING) running = true;
            if (job.getTags().contains(WorkoutSync.IMMEDIATE) && job.getState() == WorkInfo.State.ENQUEUED
                    && job.getRunAttemptCount() == 0) queued = true;
        }
        refresh();
    }

    private void refresh() {
        int state = account.status.getValue();
        boolean visible = (state == R.string.account_connected || state == R.string.account_offline)
                && !WorkoutDbHelper.DATABASE_NAME.equals(WorkoutProfiles.current(app));
        if (!visible) {
            panel.setVisibility(View.GONE);
            return;
        }
        if (running || queued) now.setEnabled(false);
        query.load(repo -> SyncStatus.read(app, repo.sync.readyCount()), this::render);
    }

    private void render(SyncStatus status) {
        int state = account.status.getValue();
        boolean connected = state == R.string.account_connected;
        if ((!connected && state != R.string.account_offline) || !status.profile.equals(WorkoutProfiles.current(app))) return;
        if (!connected && status.lastSuccess > offlineSince && status.outcome == SyncStatus.Outcome.SUCCESS) {
            // A background retry reached the server while the account screen was offline.
            account.restore();
            return;
        }
        WorkoutConflict item = WorkoutSync.conflict.getValue();
        boolean conflict = connected && item != null && item.active(app);
        panel.setVisibility(View.VISIBLE);
        TextView title = panel.findViewById(R.id.sync_state);
        TextView detail = panel.findViewById(R.id.sync_detail);
        int heading = connected ? status.heading(running, queued, conflict) : R.string.sync_retry;
        title.setText(heading);
        StringBuilder text = new StringBuilder();
        if (heading == R.string.sync_retry) text.append(app.getString(R.string.sync_retry_detail)).append('\n');
        if (heading == R.string.sync_attention) text.append(app.getString(R.string.account_sync_blocked)).append('\n');
        if (status.pending > 0) {
            text.append(app.getResources().getQuantityString(R.plurals.sync_changes, (int) status.pending, status.pending))
                    .append('\n');
        }
        text.append(status.lastSuccess == 0 ? app.getString(R.string.sync_never)
                : app.getString(R.string.sync_last, new SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale.GERMANY)
                        .format(new Date(status.lastSuccess))));
        detail.setText(text);
        now.setVisibility(connected && !conflict ? View.VISIBLE : View.GONE);
        now.setEnabled(!running && !queued);
        boolean signIn = heading == R.string.sync_sign_in;
        now.setText(signIn ? R.string.account_retry : R.string.sync_now);
        now.setOnClickListener(v -> {
            now.setEnabled(false);
            if (signIn) account.restore();
            else WorkoutSync.syncNow(app);
        });
    }
}
