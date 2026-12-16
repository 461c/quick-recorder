package io.github.quickrecorder;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class BackupCodec {
    private BackupCodec() {}

    public static void validate(Context context, JSONObject root) throws JSONException {
        if (!"quick-recorder".equals(root.getString("format"))
                || !(root.get("version") instanceof Integer)
                || root.getInt("version") != 1)
            throw new IllegalArgumentException(context.getString(R.string.bad_format));
        JSONArray rs = root.getJSONArray("recorders"), es = root.getJSONArray("entries");
        if (rs.length() > 1000 || es.length() > 50000)
            throw new IllegalArgumentException(context.getString(R.string.import_limit));
        Set<String> recorders = new HashSet<>(), entries = new HashSet<>();
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.getJSONObject(i);
            String id = uuid(context, r, "id");
            if (!recorders.add(id))
                throw new IllegalArgumentException(context.getString(R.string.duplicate_counter));
            String name = string(context, r, "name", 80);
            if (name.trim().isEmpty())
                throw new IllegalArgumentException(context.getString(R.string.empty_name));
            string(context, r, "purpose", 500);
        }
        for (int i = 0; i < es.length(); i++) {
            JSONObject e = es.getJSONObject(i);
            String id = uuid(context, e, "id");
            if (!entries.add(id))
                throw new IllegalArgumentException(context.getString(R.string.duplicate_entry));
            if (!recorders.contains(uuid(context, e, "recorderId")))
                throw new IllegalArgumentException(context.getString(R.string.missing_counter));
            long time = Instant.parse(string(context, e, "occurredAt", 64)).toEpochMilli();
            if (time < 0 || time > 253402300799999L)
                throw new IllegalArgumentException(context.getString(R.string.invalid_time));
            string(context, e, "note", 20000);
            String source = string(context, e, "source", 10);
            if (!source.equals("app") && !source.equals("tile"))
                throw new IllegalArgumentException(context.getString(R.string.invalid_source));
        }
    }

    private static String string(Context context, JSONObject o, String key, int max)
            throws JSONException {
        Object value = o.get(key);
        if (!(value instanceof String s) || s.length() > max)
            throw new IllegalArgumentException(context.getString(R.string.invalid_field) + key);
        return (String) value;
    }

    private static String uuid(Context context, JSONObject o, String key) throws JSONException {
        String id = string(context, o, key, 36);
        if (!UUID.fromString(id).toString().equals(id))
            throw new IllegalArgumentException(context.getString(R.string.invalid_id));
        return id;
    }

    public static String markdown(Context context, JSONObject root) throws JSONException {
        StringBuilder out =
                new StringBuilder(context.getString(R.string.report_title))
                        .append(root.getString("exportedAt"))
                        .append(context.getString(R.string.report_zone))
                        .append(root.getString("timezone"))
                        .append("\n\n");
        DateTimeFormatter fmt =
                DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss XXX")
                        .withZone(ZoneId.of(root.getString("timezone")));
        JSONArray rs = root.getJSONArray("recorders"), es = root.getJSONArray("entries");
        for (int i = 0; i < rs.length(); i++) {
            JSONObject r = rs.getJSONObject(i);
            int count = 0;
            StringBuilder rows = new StringBuilder();
            for (int j = es.length() - 1; j >= 0; j--) {
                JSONObject e = es.getJSONObject(j);
                if (!e.getString("recorderId").equals(r.getString("id"))) continue;
                count++;
                rows.append("| ")
                        .append(fmt.format(Instant.parse(e.getString("occurredAt"))))
                        .append(" | ")
                        .append(
                                e.getString("source").equals("tile")
                                        ? context.getString(R.string.quick_settings)
                                        : context.getString(R.string.app_source))
                        .append(" | ")
                        .append(escape(e.getString("note")))
                        .append(" |\n");
            }
            out.append("## ")
                    .append(escape(r.getString("name")))
                    .append(context.getString(R.string.report_purpose))
                    .append(escape(r.getString("purpose")))
                    .append(context.getString(R.string.report_total))
                    .append(count)
                    .append(context.getString(R.string.report_table))
                    .append(rows)
                    .append("\n");
        }
        return out.append(context.getString(R.string.report_hint)).toString();
    }

    private static String escape(String s) {
        // Encode original characters once; never re-escape generated numeric entities.
        String normalized = s.replace("\r\n", "\n").replace("\r", "\n");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '\n' -> out.append("<br>");
                case '\\', '|', '*', '_', '`', '#', '[', ']' ->
                        out.append("&#").append((int) c).append(';');
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
