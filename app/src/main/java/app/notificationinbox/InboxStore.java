package app.notificationinbox;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class InboxStore extends SQLiteOpenHelper {
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static InboxStore instance;
    private static final CopyOnWriteArrayList<Runnable> observers = new CopyOnWriteArrayList<>();

    static synchronized InboxStore get(Context context) {
        if (instance == null) instance = new InboxStore(context.getApplicationContext());
        return instance;
    }

    private InboxStore(Context context) {
        super(context, "inbox.db", null, 1);
    }

    static void observe(Runnable listener) { observers.add(listener); }
    static void unobserve(Runnable listener) { observers.remove(listener); }
    private static void changed() { observers.forEach(Runnable::run); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("""
            CREATE TABLE entries (
                id INTEGER PRIMARY KEY,
                source TEXT NOT NULL,
                label TEXT NOT NULL,
                notification_key TEXT NOT NULL,
                posted INTEGER NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                UNIQUE(notification_key, posted, title, body)
            )
            """);
        db.execSQL("CREATE INDEX entries_by_source ON entries(source, posted DESC, id DESC)");
        db.execSQL("CREATE TABLE cleared (source TEXT PRIMARY KEY NOT NULL, through INTEGER NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Missing archive migration");
    }

    void save(List<Entry> entries) {
        if (entries.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        boolean inserted = false;
        db.beginTransaction();
        try {
            long clearedGlobally = clearedThrough(db, "");
            for (Entry entry : entries) {
                if (entry.posted() <= Math.max(clearedGlobally, clearedThrough(db, entry.source()))) continue;
                ContentValues values = new ContentValues();
                values.put("source", entry.source());
                values.put("label", entry.label());
                values.put("notification_key", entry.key());
                values.put("posted", entry.posted());
                values.put("title", entry.title());
                values.put("body", entry.body());
                inserted |= db.insertWithOnConflict("entries", null, values,
                        SQLiteDatabase.CONFLICT_IGNORE) != -1;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        if (inserted) changed();
    }

    List<ThreadSummary> threads() {
        List<ThreadSummary> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery("""
                SELECT e.source, e.label, e.posted, e.title, e.body, grouped.total
                  FROM (SELECT source, COUNT(*) AS total FROM entries GROUP BY source) grouped
                  JOIN entries e ON e.id = (
                    SELECT id FROM entries WHERE source = grouped.source
                    ORDER BY posted DESC, id DESC LIMIT 1
                  )
                  ORDER BY e.posted DESC, e.id DESC
                """, null)) {
            while (cursor.moveToNext()) {
                result.add(new ThreadSummary(cursor.getString(0), cursor.getString(1), cursor.getLong(2),
                        cursor.getString(3), cursor.getString(4), cursor.getInt(5)));
            }
        }
        return result;
    }

    List<Message> messages(String source, int limit) {
        List<Message> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query("entries",
                new String[]{"id", "posted", "title", "body"}, "source = ?", new String[]{source},
                null, null, "posted DESC, id DESC", Integer.toString(limit))) {
            while (cursor.moveToNext()) {
                result.add(new Message(cursor.getLong(0), cursor.getLong(1),
                        cursor.getString(2), cursor.getString(3)));
            }
        }
        Collections.reverse(result);
        return result;
    }

    void clear(String source) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("entries", source == null ? null : "source = ?",
                    source == null ? null : new String[]{source});
            if (source == null) db.delete("cleared", null, null);
            ContentValues values = new ContentValues();
            values.put("source", source == null ? "" : source);
            values.put("through", System.currentTimeMillis());
            db.insertWithOnConflict("cleared", null, values, SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        changed();
    }

    private long clearedThrough(SQLiteDatabase db, String source) {
        try (Cursor cursor = db.query("cleared", new String[]{"through"}, "source = ?",
                new String[]{source}, null, null, null)) {
            return cursor.moveToFirst() ? cursor.getLong(0) : 0;
        }
    }

    record Entry(String source, String label, String key, long posted, String title, String body) {}
    record ThreadSummary(String source, String label, long posted, String title, String body, int count) {}
    record Message(long id, long posted, String title, String body) {}
}
