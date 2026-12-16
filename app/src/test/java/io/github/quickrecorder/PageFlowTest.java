package io.github.quickrecorder;

import static org.junit.Assert.*;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@RunWith(AndroidJUnit4.class)
@Config(qualifiers = "b+zh+Hans-w390dp-h844dp-mdpi")
public class PageFlowTest {
    private static View labelled(View view, String label) {
        if (view.getContentDescription() != null
                && view.getContentDescription().toString().startsWith(label)) return view;
        if (view instanceof ViewGroup parent) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View match = labelled(parent.getChildAt(i), label);
                if (match != null) return match;
            }
        }
        return null;
    }

    private void tap(ActivityScenario<MainActivity> scenario, String label) {
        scenario.onActivity(
                a -> {
                    View view = labelled(a.findViewById(android.R.id.content), label);
                    assertNotNull(label, view);
                    assertTrue(view.performClick());
                });
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
    }

    @Test
    public void emptyHomeOffersOneCreationAction() throws Exception {
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> assertNotNull(a.findViewById(R.id.create_recorder)));
            UiScreenshotTest.capture(scenario, "13-empty");
        }
    }

    @Test
    public void settingsChildrenKeepTheDockAndRestoreTheirParent() throws Exception {
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> a.findViewById(R.id.nav_settings).performClick());
            tap(scenario, "数据与备份");
            UiScreenshotTest.capture(scenario, "08-backup");
            scenario.recreate();
            scenario.onActivity(
                    a -> {
                        assertTrue(a.findViewById(R.id.nav_settings).isSelected());
                        assertNotNull(labelled(a.findViewById(android.R.id.content), "返回"));
                        a.getOnBackPressedDispatcher().onBackPressed();
                    });
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
            tap(scenario, "控制中心");
            UiScreenshotTest.capture(scenario, "09-tiles");
            tap(scenario, "返回");
            scenario.onActivity(
                    a -> {
                        assertNull(labelled(a.findViewById(android.R.id.content), "返回"));
                        assertTrue(a.findViewById(R.id.nav_settings).isSelected());
                    });
        }
    }

    @Test
    public void openRecorderLogAndReturn() throws Exception {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        List<String> ids = new ArrayList<>();
        try {
            for (String name : new String[] {"喝水", "散步", "灵感"}) {
                String id =
                        store.saveRecorder(
                                null,
                                name,
                                switch (name) {
                                    case "喝水" -> "每天八杯水";
                                    case "散步" -> "去公园走走";
                                    default -> "收集一闪而过的想法";
                                });
                ids.add(id);
                int[] days = {4, 6, 3, 5, 7, 4, 3};
                for (int day = 0; day < 7; day++)
                    for (int i = 0; i < days[day] / ids.size(); i++) {
                        RecorderStore.Entry entry = store.record(id, "app");
                        long instant =
                                LocalDate.now()
                                        .minusDays(6 - day)
                                        .atTime(8 + i, 15)
                                        .atZone(ZoneId.systemDefault())
                                        .toInstant()
                                        .toEpochMilli();
                        store.getWritableDatabase()
                                .execSQL(
                                        "UPDATE entries SET time=? WHERE id=?",
                                        new Object[] {instant, entry.id()});
                        if (day == 6 && i == 2) store.note(entry.id(), "上午的第三杯水");
                    }
            }
            try (ActivityScenario<MainActivity> scenario =
                    ActivityScenario.launch(MainActivity.class)) {
                UiScreenshotTest.capture(scenario, "10-home-zh");
                tap(scenario, "查看记录：喝水");
                UiScreenshotTest.capture(scenario, "11-detail-zh");
                long before = store.stats(ids.get(0)).total();
                scenario.onActivity(
                        a -> assertTrue(a.findViewById(R.id.main_action).performClick()));
                assertEquals(before + 1, store.stats(ids.get(0)).total());
                tap(scenario, "返回");
                scenario.onActivity(a -> a.findViewById(R.id.nav_timeline).performClick());
                UiScreenshotTest.capture(scenario, "12-timeline-zh");
            }
        } finally {
            for (String id : ids) store.deleteRecorder(id);
        }
    }
}
