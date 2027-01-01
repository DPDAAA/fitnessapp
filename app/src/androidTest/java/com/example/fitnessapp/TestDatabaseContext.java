package com.example.fitnessapp;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.util.UUID;

/** Instrumentation runs as the app UID, so isolate fixtures in unique cache files. */
public final class TestDatabaseContext extends ContextWrapper {
    private final String prefix = "tracking-test-" + UUID.randomUUID() + "-";
    public TestDatabaseContext(Context context) { super(context); }
    @Override public Context getApplicationContext() { return this; }
    @Override public SharedPreferences getSharedPreferences(String name, int mode) {
        return super.getSharedPreferences(prefix + name, mode);
    }
    @Override public File getDatabasePath(String name) { return new File(getCacheDir(), prefix + name); }
    @Override public boolean deleteDatabase(String name) { return SQLiteDatabase.deleteDatabase(getDatabasePath(name)); }
    @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode, SQLiteDatabase.CursorFactory factory) {
        return openOrCreateDatabase(name, mode, factory, null);
    }
    @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode, SQLiteDatabase.CursorFactory factory,
                                                         DatabaseErrorHandler errorHandler) {
        return SQLiteDatabase.openDatabase(getDatabasePath(name).getPath(), factory,
                SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler);
    }
}
