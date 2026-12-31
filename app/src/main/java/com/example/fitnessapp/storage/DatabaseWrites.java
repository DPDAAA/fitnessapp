package com.example.fitnessapp.storage;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;
import android.util.SparseLongArray;

import java.util.function.LongSupplier;

/** Shared transaction and ordering operations for a single open workout database. */
final class DatabaseWrites {
    private final SQLiteDatabase db;

    DatabaseWrites(SQLiteDatabase db) {
        this.db = db;
    }

    /** A positive row ID or affected row count commits the entire operation. */
    long run(LongSupplier operation) {
        try {
            db.beginTransaction();
            try {
                long result = operation.getAsLong();
                if (result > 0) db.setTransactionSuccessful();
                return result;
            } finally {
                db.endTransaction();
            }
        } catch (SQLException failure) {
            Log.e("DatabaseWrites", "Database transaction failed", failure);
            return -1;
        }
    }

    // Called inside the same transaction as the insert/delete. IDs break ties in older backups.
    int normalizeOrder(String table, String parent, long parentId) {
        String[] args = {String.valueOf(parentId)};
        SparseLongArray changed = new SparseLongArray();
        int count = 0;
        try (Cursor rows = db.query(table, new String[]{"id", "order_index"}, parent + "=?",
                args, null, null, "order_index, id")) {
            while (rows.moveToNext()) {
                if (rows.getLong(1) != count) changed.append(count, rows.getLong(0));
                count++;
            }
        }
        ContentValues values = new ContentValues();
        for (int i = 0; i < changed.size(); i++) {
            values.put("order_index", changed.keyAt(i));
            if (db.update(table, values, "id=?", new String[]{String.valueOf(changed.valueAt(i))}) != 1) {
                throw new SQLException("Could not normalize exercise order");
            }
        }
        return count;
    }

    boolean removeExerciseRow(String table, String parent, long id) {
        return run(() -> {
            String[] args = {String.valueOf(id)};
            long parentId;
            try (Cursor row = db.query(table, new String[]{parent}, "id=?", args, null, null, null)) {
                if (!row.moveToFirst()) return -1;
                parentId = row.getLong(0);
            }
            if (db.delete(table, "id=?", args) != 1) return -1;
            normalizeOrder(table, parent, parentId);
            return 1;
        }) == 1;
    }
}
