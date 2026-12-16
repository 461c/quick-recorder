package io.github.quickrecorder;

import static org.junit.Assert.*;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Instant;
import java.util.UUID;

/** Exercises real SQLite and Android's real JSON implementation, not mocked storage. */
@RunWith(AndroidJUnit4.class)
public class RecorderStoreTest {
    private RecorderStore store;
    private Context context;
    private String database;

    @Before
    public void setup() {
        context = ApplicationProvider.getApplicationContext();
        database = "test-" + UUID.randomUUID() + ".db";
        store = new RecorderStore(context, database);
    }

    @After
    public void teardown() {
        store.close();
        context.deleteDatabase(database);
    }

    @Test
    public void weeklyCountsRespectRecorderAndLocalDay() throws Exception {
        String a = recorder(), b = recorder();
        store.record(a, "app");
        store.record(b, "tile");
        java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        java.time.LocalDate now = java.time.LocalDate.now(zone);
        assertArrayEquals(new long[] {0, 0, 0, 0, 0, 0, 2}, store.dailyCounts(null, now, zone));
        assertArrayEquals(
                new long[] {1, 0, 0, 0, 0, 0, 0}, store.dailyCounts(a, now.plusDays(6), zone));
        assertArrayEquals(new long[7], store.dailyCounts(null, now.plusDays(7), zone));
    }

    private String recorder() {
        return store.saveRecorder(null, "喝水 💧", "补水\n记录");
    }

    @Test
    public void groupedHomeStatisticsIncludeEmptyRecordersAndStayIndependent() {
        String a = recorder(), b = recorder(), empty = recorder();
        store.record(a, "app");
        store.record(a, "tile");
        store.record(b, "app");
        var stats = store.statsByRecorder();
        assertEquals(3, stats.size());
        assertEquals(new RecorderStore.Stats(2, 2, 2), stats.get(a));
        assertEquals(new RecorderStore.Stats(1, 1, 1), stats.get(b));
        assertEquals(new RecorderStore.Stats(0, 0, 0), stats.get(empty));
        store.deleteRecorder(a);
        assertFalse(store.statsByRecorder().containsKey(a));
    }

    @Test
    public void eachClickPersistsTimestampAndDeletionUpdatesCounts() {
        String id = recorder();
        long before = System.currentTimeMillis();
        RecorderStore.Entry a = store.record(id, "app"), b = store.record(id, "tile");
        assertNotEquals(a.id(), b.id());
        assertTrue(a.time() >= before);
        assertTrue(b.time() <= System.currentTimeMillis());
        assertEquals(2, store.stats(id).today());
        assertEquals(2, store.stats(id).week());
        assertEquals(2, store.stats(id).total());
        store.deleteEntry(a.id());
        assertEquals(1, store.stats(id).total());
        assertEquals("tile", store.entries(id, 50, 0).get(0).source());
    }

    @Test
    public void differentRecordersAndTileBindingsAreIndependent() {
        String a = recorder(), b = store.saveRecorder(null, "灵感", "");
        store.bind(1, a);
        store.bind(2, b);
        store.bind(3, a);
        store.record(store.bound(2).id(), "tile");
        assertEquals(0, store.stats(a).total());
        assertEquals(1, store.stats(b).total());
        store.deleteRecorder(a);
        assertNull(store.bound(1));
        assertNull(store.bound(3));
        assertEquals(b, store.bound(2).id());
    }

    @Test
    public void deletingRecorderCascadesOnlyItsEntries() {
        String a = recorder(), b = recorder();
        store.record(a, "app");
        store.record(b, "app");
        store.deleteRecorder(a);
        assertEquals(0, store.entries(a, 10, 0).size());
        assertEquals(1, store.stats(null).total());
    }

    @Test
    public void roundTripPreservesUnicodeMultilineAndTime() throws Exception {
        String id = recorder();
        RecorderStore.Entry e = store.record(id, "tile");
        String note = "中文 📝\n第二行 | <script> & \\\"";
        store.note(e.id(), note);
        JSONObject backup = store.backup();
        store.deleteRecorder(id);
        int[] imported = store.importBackup(new JSONObject(backup.toString(2)));
        assertArrayEquals(new int[] {1, 1}, imported);
        RecorderStore.Entry restored = store.entries(id, 10, 0).get(0);
        assertEquals(e.time(), restored.time());
        assertEquals(e.id(), restored.id());
        assertEquals(note, restored.note());
        assertEquals("喝水 💧", store.recorder(id).name());
        assertEquals("tile", restored.source());
    }

    @Test
    public void repeatedImportDoesNotDoubleCountOrOverwriteLocalNotes() throws Exception {
        String id = recorder();
        RecorderStore.Entry e = store.record(id, "app");
        JSONObject backup = store.backup();
        store.note(e.id(), "本机更新");
        assertArrayEquals(new int[] {0, 0}, store.importBackup(backup));
        assertEquals(1, store.stats(id).total());
        assertEquals("本机更新", store.entries(id, 10, 0).get(0).note());
    }

    @Test
    public void malformedReferenceRejectsWholeImport() throws Exception {
        String id = recorder();
        store.record(id, "app");
        JSONObject backup = store.backup();
        store.deleteRecorder(id);
        backup.getJSONArray("entries")
                .getJSONObject(0)
                .put("recorderId", UUID.randomUUID().toString());
        try {
            store.importBackup(backup);
            fail("Expected validation failure");
        } catch (IllegalArgumentException expected) {
        }
        assertTrue(store.recorders().isEmpty());
        assertEquals(0, store.stats(null).total());
    }

    @Test
    public void databaseConflictRollsBackEarlierRows() throws Exception {
        String a = recorder(), b = recorder();
        RecorderStore.Entry event = store.record(a, "app");
        JSONObject backup = store.backup();
        String newId = UUID.randomUUID().toString();
        backup.getJSONArray("recorders")
                .put(
                        new JSONObject()
                                .put("id", newId)
                                .put("name", "must roll back")
                                .put("purpose", ""));
        backup.getJSONArray("entries").getJSONObject(0).put("recorderId", b);
        try {
            store.importBackup(backup);
            fail("Expected ID conflict");
        } catch (IllegalArgumentException expected) {
        }
        assertNull(store.recorder(newId));
        assertEquals(event.id(), store.entries(a, 10, 0).get(0).id());
    }

    @Test
    public void markdownEscapesUserContent() throws Exception {
        String id = recorder();
        RecorderStore.Entry e = store.record(id, "app");
        store.note(e.id(), "a|b\n<script> & **x**");
        String md = BackupCodec.markdown(context, store.backup());
        assertTrue(md.contains(context.getString(R.string.report_total) + "1"));
        assertTrue(md.contains("a&#124;b<br>&lt;script&gt; &amp; &#42;&#42;x&#42;&#42;"));
        assertFalse(md.contains("<script>"));
    }

    @Test
    public void unknownVersionAndDuplicateIdsAreRejected() throws Exception {
        String id = recorder();
        store.record(id, "app");
        JSONObject backup = store.backup();
        backup.put("version", 2);
        try {
            store.importBackup(backup);
            fail();
        } catch (IllegalArgumentException expected) {
        }
        backup.put("version", 1);
        JSONArray entries = backup.getJSONArray("entries");
        entries.put(entries.getJSONObject(0));
        try {
            store.importBackup(backup);
            fail();
        } catch (IllegalArgumentException expected) {
        }
        assertEquals(1, store.stats(id).total());
    }

    @Test
    public void oldEntriesCountOnlyInTotal() throws Exception {
        String id = recorder();
        store.record(id, "app");
        JSONObject backup = store.backup();
        store.deleteRecorder(id);
        backup.getJSONArray("entries")
                .getJSONObject(0)
                .put("occurredAt", Instant.parse("2020-01-01T00:00:00Z").toString());
        store.importBackup(backup);
        assertEquals(0, store.stats(id).today());
        assertEquals(0, store.stats(id).week());
        assertEquals(1, store.stats(id).total());
    }
}
