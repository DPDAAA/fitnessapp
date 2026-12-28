package com.example.fitnessapp.util;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import com.example.fitnessapp.ActiveWorkoutActivity;
import com.example.fitnessapp.R;
import com.example.fitnessapp.model.Session;
import com.example.fitnessapp.storage.WorkoutRepository;

/** Displays the persisted session state without keeping an Activity or service alive. */
public final class WorkoutNotification {
    private static final String CHANNEL_ID = "active_workout";
    private static final int NOTIFICATION_ID = 1001;

    private WorkoutNotification() { }

    public static void refresh(Context context) {
        WorkoutRepository repo = new WorkoutRepository(context);
        try {
            update(context, repo.getActiveSession());
        } finally {
            repo.close();
        }
    }

    public static void update(Context context, Session session) {
        NotificationManagerCompat manager = NotificationManagerCompat.from(context);
        if (session == null) {
            manager.cancel(NOTIFICATION_ID);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    context.getString(R.string.workout_notification_channel), NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(context.getString(R.string.workout_notification_channel_description));
            channel.setSound(null, null);
            channel.enableVibration(false);
            manager.createNotificationChannel(channel);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;

        Intent intent = new Intent(context, ActiveWorkoutActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openWorkout = PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_workout_notification)
                .setContentTitle(context.getString(R.string.workout_notification_title))
                .setContentText(context.getString(R.string.workout_notification_text))
                .setContentIntent(openWorkout)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setSilent(true);
        // Android updates the elapsed-time display itself, even while the app is in the background.
        long start = TimeUtils.parseTimeMs(session.getStartTime());
        if (start > 0) builder.setWhen(start).setShowWhen(true).setUsesChronometer(true);
        manager.notify(NOTIFICATION_ID, builder.build());
    }
}
