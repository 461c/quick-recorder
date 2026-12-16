package io.github.quickrecorder;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One SQLite database shared by the activity and all tile services, in one process. */
public final class RecorderStore extends SQLiteOpenHelper {
    public record Recorder(String id, String name, String purpose) {}

    public record Entry(String id, String recorderId, long time, String note, String source) {}

    public record Stats(long today, long week, long total) {}

    private static RecorderStore instance;

    public static synchronized RecorderStore get(Context context) {
        if (instance == null)
            instance = new RecorderStore(context.getApplicationContext(), "recorders.db");
        return instance;
    }

    private final Context context;

    RecorderStore(Context context, String name) {
        super(context, name, null, 1);
        this.context = context.getApplicationContext();
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE recorders(id TEXT PRIMARY KEY, name TEXT NOT NULL, purpose TEXT NOT"
                    + " NULL)");
        db.execSQL(
                "CREATE TABLE entries(id TEXT PRIMARY KEY, recorder_id TEXT NOT NULL REFERENCES"
                    + " recorders(id) ON DELETE CASCADE, time INTEGER NOT NULL, note TEXT NOT NULL,"
                    + " source TEXT NOT NULL)");
        db.execSQL("CREATE INDEX entries_recorder_time ON entries(recorder_id,time DESC)");
        db.execSQL(
                "CREATE TABLE tiles(slot INTEGER PRIMARY KEY, recorder_id TEXT REFERENCES"
                    + " recorders(id) ON DELETE SET NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported database upgrade");
    }

    public List<Recorder> recorders() {
        List<Recorder> list = new ArrayList<>();
        try (Cursor c =
                getReadableDatabase()
                        .rawQuery("SELECT id,name,purpose FROM recorders ORDER BY rowid", null)) {
            while (c.moveToNext())
                list.add(new Recorder(c.getString(0), c.getString(1), c.getString(2)));
        }
        return list;
    }

    public Recorder recorder(String id) {
        if (id == null) return null;
        try (Cursor c =
                getReadableDatabase()
                        .rawQuery(
                                "SELECT id,name,purpose FROM recorders WHERE id=?",
                                new String[] {id})) {
            return c.moveToFirst()
                    ? new Recorder(c.getString(0), c.getString(1), c.getString(2))
                    : null;
        }
    }

    public String saveRecorder(String id, String name, String purpose) {
        name = name.trim();
        purpose = purpose.trim();
        if (name.isEmpty() || name.length() > 80 || purpose.length() > 500)
            throw new IllegalArgumentException(context.getString(R.string.invalid_name));
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("purpose", purpose);
        if (id == null) {
            id = UUID.randomUUID().toString();
            v.put("id", id);
            getWritableDatabase().insertOrThrow("recorders", null, v);
        } else getWritableDatabase().update("recorders", v, "id=?", new String[] {id});
        return id;
    }

    public void deleteRecorder(String id) {
        getWritableDatabase().delete("recorders", "id=?", new String[] {id});
    }

    public Entry record(String recorderId, String source) {
        if (recorder(recorderId) == null)
            throw new IllegalArgumentException(context.getString(R.string.bind_first));
        Entry e =
                new Entry(
                        UUID.randomUUID().toString(),
                        recorderId,
                        System.currentTimeMillis(),
                        "",
                        source);
        insert(getWritableDatabase(), e);
        return e;
    }

    private static void insert(SQLiteDatabase db, Entry e) {
        ContentValues v = new ContentValues();
        v.put("id", e.id());
        v.put("recorder_id", e.recorderId());
        v.put("time", e.time());
        v.put("note", e.note());
        v.put("source", e.source());
        db.insertOrThrow("entries", null, v);
    }

    public void note(String id, String note) {
        if (note.length() > 20000)
            throw new IllegalArgumentException(context.getString(R.string.note_limit));
        ContentValues v = new ContentValues();
        v.put("note", note);
        getWritableDatabase().update("entries", v, "id=?", new String[] {id});
    }

    public void deleteEntry(String id) {
        getWritableDatabase().delete("entries", "id=?", new String[] {id});
    }

    public List<Entry> entries(String recorderId, int limit, int offset) {
        List<Entry> list = new ArrayList<>();
        try (Cursor c =
                getReadableDatabase()
                        .rawQuery(
                                "SELECT id,recorder_id,time,note,source FROM entries WHERE"
                                    + " recorder_id=? ORDER BY time DESC,id DESC LIMIT ? OFFSET ?",
                                new String[] {recorderId, "" + limit, "" + offset})) {
            while (c.moveToNext()) list.add(entry(c));
        }
        return list;
    }

    private static Entry entry(Cursor c) {
        return new Entry(
                c.getString(0), c.getString(1), c.getLong(2), c.getString(3), c.getString(4));
    }

    public Entry entry(String id) {
        try (Cursor c =
                getReadableDatabase()
                        .rawQuery(
                                "SELECT id,recorder_id,time,note,source FROM entries WHERE id=?",
                                new String[] {id})) {
            return c.moveToFirst() ? entry(c) : null;
        }
    }

    public List<Entry> timeline(int limit) {
        List<Entry> list = new ArrayList<>();
        try (Cursor c =
                getReadableDatabase()
                        .rawQuery(
                                "SELECT id,recorder_id,time,note,source FROM entries ORDER BY time"
                                    + " DESC,id DESC LIMIT ?",
                                new String[] {"" + limit})) {
            while (c.moveToNext()) list.add(entry(c));
        }
        return list;
    }

    /** Seven local calendar days, oldest first. Midnight boundaries also handle DST. */
    long[] dailyCounts(String recorderId, LocalDate today, ZoneId zone) {
        long[] counts = new long[7];
        StringBuilder sql = new StringBuilder("SELECT ");
        long start = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli();
        long from = start;
        for (int i = 0; i < 7; i++) {
            long until = today.plusDays(i - 5).atStartOfDay(zone).toInstant().toEpochMilli();
            if (i > 0) sql.append(", ");
            sql.append("COUNT(CASE WHEN time>=")
                    .append(from)
                    .append(" AND time<")
                    .append(until)
                    .append(" THEN 1 END)");
            from = until;
        }
        sql.append(" FROM entries WHERE time>=? AND time<?");
        if (recorderId != null) sql.append(" AND recorder_id=?");
        String[] args =
                recorderId == null
                        ? new String[] {"" + start, "" + from}
                        : new String[] {"" + start, "" + from, recorderId};
        try (Cursor cursor = getReadableDatabase().rawQuery(sql.toString(), args)) {
            cursor.moveToFirst();
            for (int i = 0; i < 7; i++) counts[i] = cursor.getLong(i);
        }
        return counts;
    }

    public Stats stats(String recorderId) {
        LocalDate day = LocalDate.now();
        ZoneId zone = ZoneId.systemDefault();
        long today = day.atStartOfDay(zone).toInstant().toEpochMilli();
        long week = day.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli();
        long tomorrow = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        String where = recorderId == null ? "" : " WHERE recorder_id=?";
        String[] args = recorderId == null ? new String[] {} : new String[] {recorderId};
        try (Cursor c =
                getReadableDatabase()
                        .rawQuery(
                                "SELECT COALESCE(SUM(CASE WHEN time>="
                                        + today
                                        + " AND time<"
                                        + tomorrow
                                        + " THEN 1 ELSE 0 END),0), COALESCE(SUM(CASE WHEN time>="
                                        + week
                                        + " AND time<"
                                        + tomorrow
                                        + " THEN 1 ELSE 0 END),0), COUNT(*) FROM entries"
                                        + where,
                                args)) {
            c.moveToFirst();
            return new Stats(c.getLong(0), c.getLong(1), c.getLong(2));
        }
    }

    /** One grouped query instead of one database round-trip for every home card. */
    public Map<String, Stats> statsByRecorder() {
        LocalDate day = LocalDate.now();
        ZoneId zone = ZoneId.systemDefault();
        long today = day.atStartOfDay(zone).toInstant().toEpochMilli();
        long week = day.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli();
        long tomorrow = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        Map<String, Stats> result = new HashMap<>();
        String sql =
                "SELECT r.id, SUM(CASE WHEN e.time>=? AND e.time<? THEN 1 ELSE 0 END), SUM(CASE"
                    + " WHEN e.time>=? AND e.time<? THEN 1 ELSE 0 END), COUNT(e.id) FROM recorders"
                    + " r LEFT JOIN entries e ON e.recorder_id=r.id GROUP BY r.id";
        try (Cursor c =
                getReadableDatabase()
                        .rawQuery(
                                sql,
                                new String[] {
                                    "" + today, "" + tomorrow, "" + week, "" + tomorrow
                                })) {
            while (c.moveToNext())
                result.put(c.getString(0), new Stats(c.getLong(1), c.getLong(2), c.getLong(3)));
        }
        return result;
    }

    public void bind(int slot, String id) {
        ContentValues v = new ContentValues();
        v.put("slot", slot);
        v.put("recorder_id", id);
        getWritableDatabase()
                .insertWithOnConflict("tiles", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public Recorder bound(int slot) {
        try (Cursor c =
                getReadableDatabase()
                        .rawQuery(
                                "SELECT recorder_id FROM tiles WHERE slot=?",
                                new String[] {"" + slot})) {
            return c.moveToFirst() ? recorder(c.getString(0)) : null;
        }
    }

    /** Consistent snapshot, even if a quick-settings click arrives during export. */
    public JSONObject backup() throws JSONException {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            JSONObject root = new JSONObject();
            root.put("format", "quick-recorder");
            root.put("version", 1);
            root.put("exportedAt", Instant.now().toString());
            root.put("timezone", ZoneId.systemDefault().getId());
            JSONArray rs = new JSONArray();
            for (Recorder r : recorders())
                rs.put(
                        new JSONObject()
                                .put("id", r.id())
                                .put("name", r.name())
                                .put("purpose", r.purpose()));
            JSONArray es = new JSONArray();
            try (Cursor c =
                    db.rawQuery(
                            "SELECT id,recorder_id,time,note,source FROM entries ORDER BY time,id",
                            null)) {
                while (c.moveToNext()) {
                    Entry e = entry(c);
                    es.put(
                            new JSONObject()
                                    .put("id", e.id())
                                    .put("recorderId", e.recorderId())
                                    .put("occurredAt", Instant.ofEpochMilli(e.time()).toString())
                                    .put("note", e.note())
                                    .put("source", e.source()));
                }
            }
            root.put("recorders", rs);
            root.put("entries", es);
            db.setTransactionSuccessful();
            return root;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Validate first; merge atomically; repeated imports preserve local notes and avoid duplicate
     * counts.
     */
    public int[] importBackup(JSONObject root) throws JSONException {
        BackupCodec.validate(context, root);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        int recorders = 0, entries = 0;
        try {
            JSONArray rs = root.getJSONArray("recorders"), es = root.getJSONArray("entries");
            for (int i = 0; i < rs.length(); i++) {
                JSONObject r = rs.getJSONObject(i);
                if (recorder(r.getString("id")) == null) {
                    ContentValues v = new ContentValues();
                    v.put("id", r.getString("id"));
                    v.put("name", r.getString("name"));
                    v.put("purpose", r.getString("purpose"));
                    db.insertOrThrow("recorders", null, v);
                    recorders++;
                }
            }
            for (int i = 0; i < es.length(); i++) {
                JSONObject e = es.getJSONObject(i);
                try (Cursor c =
                        db.rawQuery(
                                "SELECT recorder_id FROM entries WHERE id=?",
                                new String[] {e.getString("id")})) {
                    if (c.moveToFirst()) {
                        if (!c.getString(0).equals(e.getString("recorderId")))
                            throw new IllegalArgumentException(
                                    context.getString(R.string.id_conflict));
                        continue;
                    }
                }
                insert(
                        db,
                        new Entry(
                                e.getString("id"),
                                e.getString("recorderId"),
                                Instant.parse(e.getString("occurredAt")).toEpochMilli(),
                                e.getString("note"),
                                e.getString("source")));
                entries++;
            }
            db.setTransactionSuccessful();
            return new int[] {recorders, entries};
        } finally {
            db.endTransaction();
        }
    }
}
