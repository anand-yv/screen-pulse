package app.pulse.screentime;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Tiny local history: one row per (day, package). Day is an int like 20261222. */
final class Store extends SQLiteOpenHelper {

    Store(Context c) {
        super(c.getApplicationContext(), "usage.db", null, 2);
    }

    @Override
    public void onCreate(SQLiteDatabase d) {
        d.execSQL(CREATE);
    }

    /**
     * WITHOUT ROWID stores each row once, inside the primary-key index. A normal table would keep
     * the row and a second copy of (day, pkg) in an index, roughly doubling the file.
     */
    private static final String CREATE = "CREATE TABLE usage(day INTEGER NOT NULL, pkg TEXT NOT NULL, "
            + "ms INTEGER NOT NULL, PRIMARY KEY(day, pkg)) WITHOUT ROWID";

    /** Pre-release: a schema change just starts a fresh table (history is re-collected from Android). */
    @Override
    public void onUpgrade(SQLiteDatabase d, int o, int n) {
        d.execSQL("DROP TABLE IF EXISTS usage");
        onCreate(d);
    }

    /** Every package that has at least one saved row. */
    java.util.Set<String> packages() {
        java.util.Set<String> out = new java.util.HashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT DISTINCT pkg FROM usage", null)) {
            while (c.moveToNext()) out.add(c.getString(0));
        }
        return out;
    }

    boolean hasDay(int day) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM usage WHERE day=? LIMIT 1", new String[]{String.valueOf(day)})) {
            return c.moveToFirst();
        }
    }

    /** What is saved for one day: package -> milliseconds. */
    Map<String, Long> dayMap(int day) {
        Map<String, Long> m = new java.util.HashMap<>();
        try (android.database.Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg, ms FROM usage WHERE day=?", new String[]{String.valueOf(day)})) {
            while (c.moveToNext()) m.put(c.getString(0), c.getLong(1));
        }
        return m;
    }

    void replaceDay(int day, Map<String, Long> perApp) {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("usage", "day=?", new String[]{String.valueOf(day)});
            ContentValues v = new ContentValues();
            for (Map.Entry<String, Long> e : perApp.entrySet()) {
                if (e.getValue() < 1000) continue;
                v.put("day", day);
                v.put("pkg", e.getKey());
                v.put("ms", e.getValue());
                d.insert("usage", null, v);
            }
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    /** Adds or overwrites one app's total for one day, leaving every other app alone. */
    void upsert(int day, String pkg, long ms) {
        ContentValues v = new ContentValues();
        v.put("day", day);
        v.put("pkg", pkg);
        v.put("ms", ms);
        getWritableDatabase().insertWithOnConflict("usage", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    void clear() {
        SQLiteDatabase d = getWritableDatabase();
        d.delete("usage", null, null);
        d.execSQL("VACUUM"); // give the freed space back to the phone
    }

    /** First day we have any data for, or 0. */
    int firstDay() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT MIN(day) FROM usage", null)) {
            return c.moveToFirst() && !c.isNull(0) ? c.getInt(0) : 0;
        }
    }

    int dayCount() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(DISTINCT day) FROM usage", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    // The queries below take an optional package: null means "all apps".

    long total(String pkg, int a, int b) {
        try (Cursor c = q("SELECT SUM(ms) FROM usage WHERE day BETWEEN ? AND ?", pkg, a, b)) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    int daysWithData(String pkg, int a, int b) {
        try (Cursor c = q("SELECT COUNT(DISTINCT day) FROM usage WHERE day BETWEEN ? AND ?", pkg, a, b)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    Map<Integer, Long> dayTotals(String pkg, int a, int b) {
        Map<Integer, Long> m = new HashMap<>();
        try (Cursor c = q("SELECT day, SUM(ms) FROM usage WHERE day BETWEEN ? AND ?", pkg, a, b, "GROUP BY day")) {
            while (c.moveToNext()) m.put(c.getInt(0), c.getLong(1));
        }
        return m;
    }

    /** Returns {day, ms} of the single biggest day, or null. */
    long[] busiestDay(String pkg, int a, int b) {
        try (Cursor c = q("SELECT day, SUM(ms) s FROM usage WHERE day BETWEEN ? AND ?", pkg, a, b,
                "GROUP BY day ORDER BY s DESC LIMIT 1")) {
            return c.moveToFirst() ? new long[]{c.getLong(0), c.getLong(1)} : null;
        }
    }

    /** Returns [pkg, ms] pairs, biggest first. */
    List<Object[]> apps(int a, int b, int limit) {
        List<Object[]> out = new ArrayList<>();
        try (Cursor c = q("SELECT pkg, SUM(ms) s FROM usage WHERE day BETWEEN ? AND ?", null, a, b,
                "GROUP BY pkg ORDER BY s DESC LIMIT " + limit)) {
            while (c.moveToNext()) out.add(new Object[]{c.getString(0), c.getLong(1)});
        }
        return out;
    }

    private Cursor q(String sql, String pkg, int a, int b) {
        return q(sql, pkg, a, b, "");
    }

    private Cursor q(String sql, String pkg, int a, int b, String tail) {
        if (pkg == null) {
            return getReadableDatabase().rawQuery(sql + " " + tail,
                    new String[]{String.valueOf(a), String.valueOf(b)});
        }
        return getReadableDatabase().rawQuery(sql + " AND pkg=? " + tail,
                new String[]{String.valueOf(a), String.valueOf(b), pkg});
    }
}
