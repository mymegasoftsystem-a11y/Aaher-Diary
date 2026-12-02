package com.megasoft.aaherdiary;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** Saves all entries on the phone in a local SQLite database. */
final class DbHelper extends SQLiteOpenHelper {

    DbHelper(Context context) {
        super(context, "ledger.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE entries ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "name TEXT NOT NULL,"
                + "city TEXT,"
                + "amount REAL NOT NULL,"
                + "checked INTEGER NOT NULL DEFAULT 0,"
                + "created INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // nothing yet
    }

    long insert(String name, String city, double amount) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("city", city);
        v.put("amount", amount);
        v.put("checked", 0);
        v.put("created", System.currentTimeMillis());
        return getWritableDatabase().insert("entries", null, v);
    }

    void update(long id, String name, String city, double amount) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("city", city);
        v.put("amount", amount);
        getWritableDatabase().update("entries", v, "id=?", new String[]{String.valueOf(id)});
    }

    void setChecked(long id, boolean checked) {
        ContentValues v = new ContentValues();
        v.put("checked", checked ? 1 : 0);
        getWritableDatabase().update("entries", v, "id=?", new String[]{String.valueOf(id)});
    }

    void delete(long id) {
        getWritableDatabase().delete("entries", "id=?", new String[]{String.valueOf(id)});
    }

    List<Entry> all() {
        List<Entry> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, city, amount, checked, created FROM entries ORDER BY id DESC", null)) {
            while (c.moveToNext()) {
                Entry e = new Entry();
                e.id = c.getLong(0);
                e.name = c.getString(1);
                e.city = c.isNull(2) ? "" : c.getString(2);
                e.amount = c.getDouble(3);
                e.checked = c.getInt(4) == 1;
                e.created = c.getLong(5);
                out.add(e);
            }
        }
        return out;
    }
}
