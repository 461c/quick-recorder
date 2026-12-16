package io.github.quickrecorder;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** These are real rendered app screens. Sample content is confined to tests. */
@RunWith(AndroidJUnit4.class)
public class UiScreenshotTest {
    @Test
    public void captureLightDarkTimelineAndSettings() throws Exception {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        List<String> ids = new ArrayList<>();
        String[] names = {"喝水", "散步", "灵感"}, purposes = {"让好习惯自然发生", "离开屏幕，走一走", "收集转瞬即逝的想法"};
        try {
            for (int i = 0; i < 3; i++) {
                String id = store.saveRecorder(null, names[i], purposes[i]);
                ids.add(id);
                for (int j = 0; j < 3 - i; j++) {
                    RecorderStore.Entry e = store.record(id, j % 2 == 0 ? "app" : "tile");
                    if (j == 0)
                        store.note(
                                e.id(),
                                i == 0 ? "一杯温水，开始新的一天。" : i == 1 ? "午后，在小区里走了两圈。" : "给今天留一点空白。");
                }
            }
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
            try (ActivityScenario<MainActivity> scenario =
                    ActivityScenario.launch(MainActivity.class)) {
                onView(withId(R.id.nav_recorders)).check(matches(isDisplayed()));
                capture(scenario, "01-home-light");
                scenario.onActivity(a -> a.findViewById(R.id.nav_timeline).performClick());
                onView(withText(R.string.recent)).check(matches(isDisplayed()));
                capture(scenario, "02-timeline");
                scenario.onActivity(a -> a.findViewById(R.id.nav_settings).performClick());
                onView(withText(R.string.appearance)).check(matches(isDisplayed()));
                capture(scenario, "03-settings");
            }
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
            try (ActivityScenario<MainActivity> scenario =
                    ActivityScenario.launch(MainActivity.class)) {
                onView(withId(R.id.nav_recorders)).check(matches(isDisplayed()));
                capture(scenario, "04-home-dark");
            }
        } finally {
            for (String id : ids) store.deleteRecorder(id);
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        }
    }

    static void capture(ActivityScenario<MainActivity> scenario, String name) throws Exception {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        File defaultDir =
                new File(
                        ApplicationProvider.getApplicationContext().getExternalFilesDir(null),
                        "screenshots");
        File dir =
                new File(
                        System.getProperty(
                                "quickrecorder.screenshotDir", defaultDir.getAbsolutePath()));
        if (!dir.exists() && !dir.mkdirs())
            throw new java.io.IOException("Cannot create screenshot directory");
        Bitmap[] bitmap = new Bitmap[1];
        if ("Dalvik".equals(System.getProperty("java.vm.name")))
            bitmap[0] =
                    InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        if (bitmap[0] == null)
            scenario.onActivity(
                    activity -> {
                        View view = activity.getWindow().getDecorView();
                        bitmap[0] =
                                Bitmap.createBitmap(
                                        view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
                        view.draw(new Canvas(bitmap[0]));
                    });
        try (FileOutputStream output = new FileOutputStream(new File(dir, name + ".png"))) {
            if (!bitmap[0].compress(Bitmap.CompressFormat.PNG, 100, output))
                throw new java.io.IOException("PNG encoding failed");
        }
        bitmap[0].recycle();
    }
}
