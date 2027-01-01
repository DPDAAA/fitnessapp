package com.example.fitnessapp.util;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;
import com.example.fitnessapp.storage.BackupDatabase;
import com.example.fitnessapp.storage.WorkoutDbHelper;
import com.example.fitnessapp.storage.WorkoutProfiles;
import org.json.JSONObject;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class BackupManager {
    private static final String TAG = "BackupManager";
    private static final String DB_FILE_NAME = "database.db";
    private static final String METADATA_FILE_NAME = "metadata.json";
    private static final int BACKUP_FORMAT_VERSION = 1;
    private static final long MAX_DATABASE_BYTES = 512L * 1024 * 1024;
    private static final int MAX_METADATA_BYTES = 64 * 1024;
    private final Context context;
    private final String profile;

    public BackupManager(Context context) {
        this.context = context;
        this.profile = WorkoutProfiles.current(context);
    }

    public static class BackupResult {
        public final boolean success;
        public final String message;
        public BackupResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }

    public BackupResult createBackup(OutputStream destination) {
        File snapshot = null;
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(destination))) {
            snapshot = File.createTempFile("workout-export-", ".db", context.getCacheDir());
            BackupDatabase.exportSnapshot(context, snapshot, profile);
            JSONObject stats = new JSONObject();
            try (SQLiteDatabase db = BackupDatabase.openSnapshot(snapshot)) {
                stats.put("workouts", DatabaseUtils.queryNumEntries(db, "workout_session"));
                stats.put("exercises", DatabaseUtils.queryNumEntries(db, "exercise"));
                stats.put("presets", DatabaseUtils.queryNumEntries(db, "workout_preset"));
            }
            zip.putNextEntry(new ZipEntry(DB_FILE_NAME));
            String checksum = checksum(snapshot, zip);
            zip.closeEntry();
            JSONObject meta = new JSONObject();
            meta.put("format_version", BACKUP_FORMAT_VERSION);
            meta.put("db_version", WorkoutDbHelper.DATABASE_VERSION);
            meta.put("created_at_ms", System.currentTimeMillis());
            meta.put("db_sha256", checksum);
            meta.put("stats", stats);
            meta.put("preferences", new JSONObject(context.getSharedPreferences("workout_settings",
                    Context.MODE_PRIVATE).getAll()));
            zip.putNextEntry(new ZipEntry(METADATA_FILE_NAME));
            zip.write(meta.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            return new BackupResult(true, "Backup erfolgreich erstellt.");
        } catch (Exception e) {
            Log.e(TAG, "Backup failed", e);
            return new BackupResult(false, "Backup konnte nicht erstellt werden.");
        } finally {
            if (snapshot != null) SQLiteDatabase.deleteDatabase(snapshot);
        }
    }

    public static final class RestoreMetadata implements AutoCloseable {
        public boolean valid;
        public String message;
        public int workouts, exercises, presets;
        public long createdAtMs;
        private File snapshot;
        private int version;
        private String checksum;
        private Boolean keepScreenOn;

        @Override public synchronized void close() {
            valid = false;
            if (snapshot != null) SQLiteDatabase.deleteDatabase(snapshot);
            snapshot = null;
        }
    }

    public RestoreMetadata inspectBackup(InputStream source) {
        RestoreMetadata preview = new RestoreMetadata();
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(source))) {
            JSONObject meta = null;
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (METADATA_FILE_NAME.equals(entry.getName()) && meta == null) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    copy(zip, bytes, MAX_METADATA_BYTES);
                    meta = new JSONObject(bytes.toString("UTF-8"));
                } else if (DB_FILE_NAME.equals(entry.getName()) && preview.snapshot == null) {
                    preview.snapshot = File.createTempFile("workout-import-", ".db", context.getCacheDir());
                    try (OutputStream out = new FileOutputStream(preview.snapshot)) {
                        copy(zip, out, MAX_DATABASE_BYTES);
                    }
                } else {
                    throw new IOException("Unerwarteter oder doppelter Backup-Eintrag.");
                }
                zip.closeEntry();
            }
            if (preview.snapshot == null || meta == null || meta.getInt("format_version") != BACKUP_FORMAT_VERSION) {
                throw new IOException("Fehlende Dateien oder inkompatibles Backup-Format.");
            }
            preview.checksum = meta.getString("db_sha256");
            preview.version = meta.getInt("db_version");
            preview.createdAtMs = meta.getLong("created_at_ms");
            JSONObject prefs = meta.optJSONObject("preferences");
            if (prefs != null) preview.keepScreenOn = prefs.optBoolean("keep_screen_on", false);
            try (SQLiteDatabase db = verifiedSnapshot(preview)) {
                preview.workouts = (int) DatabaseUtils.queryNumEntries(db, "workout_session");
                preview.exercises = (int) DatabaseUtils.queryNumEntries(db, "exercise");
                preview.presets = (int) DatabaseUtils.queryNumEntries(db, "workout_preset");
            }
            preview.valid = true;
        } catch (Exception e) {
            Log.e(TAG, "Backup inspection failed", e);
            preview.close();
            preview.message = "Backup ist beschädigt, unvollständig oder nicht kompatibel.";
        }
        return preview;
    }

    private SQLiteDatabase verifiedSnapshot(RestoreMetadata preview) throws Exception {
        if (!preview.checksum.equals(checksum(preview.snapshot, null))) {
            throw new IOException("Prüfsumme fehlerhaft.");
        }
        SQLiteDatabase db = BackupDatabase.openSnapshot(preview.snapshot);
        try {
            BackupDatabase.validate(db, preview.version);
            return db;
        } catch (Exception e) {
            db.close();
            throw e;
        }
    }

    public BackupResult executeRestore(RestoreMetadata preview) {
        synchronized (preview) {
            if (!preview.valid) return new BackupResult(false, "Bitte das Backup erneut auswählen.");
            try (SQLiteDatabase db = verifiedSnapshot(preview)) {
                BackupDatabase.restore(context, db, profile);
            } catch (Exception e) {
                Log.e(TAG, "Restore failed", e);
                return new BackupResult(false, "Wiederherstellung abgebrochen. Bitte Backup und laufendes Training prüfen.");
            } finally {
                preview.close();
            }
            if (preview.keepScreenOn != null) {
                new SettingsManager(context).setKeepScreenOnEnabled(preview.keepScreenOn);
            }
            return new BackupResult(true, "Wiederherstellung erfolgreich.");
        }
    }

    private static String checksum(File file, OutputStream out) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new java.security.DigestInputStream(new FileInputStream(file), digest)) {
            copy(input, out, MAX_DATABASE_BYTES);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    private static void copy(InputStream input, OutputStream output, long remaining) throws IOException {
        byte[] buffer = new byte[8192];
        int length;
        while ((length = input.read(buffer)) != -1) {
            remaining -= length;
            if (remaining < 0) throw new IOException("Backup zu groß.");
            if (output != null) output.write(buffer, 0, length);
        }
    }
}
