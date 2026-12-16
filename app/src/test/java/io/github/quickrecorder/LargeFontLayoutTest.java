package io.github.quickrecorder;

import static org.junit.Assert.*;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
@Config(qualifiers = "w320dp-h700dp-mdpi")
public class LargeFontLayoutTest {
    @Test
    public void longNamesKeepAFullSizeRecordTargetAt160PercentFont() throws Exception {
        RuntimeEnvironment.setFontScale(1.6f);
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "工作间隙喝水与休息";
        String id = store.saveRecorder(null, name, "每次离开屏幕时，记下一次。");
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(
                    a -> {
                        View root = a.findViewById(android.R.id.content),
                                button = find(root, a.getString(R.string.log_prefix) + name);
                        assertNotNull(button);
                        Rect target = new Rect();
                        assertTrue(button.getGlobalVisibleRect(target));
                        float density = a.getResources().getDisplayMetrics().density;
                        assertTrue(target.width() >= 48 * density);
                        assertTrue(target.height() >= 48 * density);
                        View title = findTitle(root, name);
                        Rect label = new Rect();
                        assertTrue(title.getGlobalVisibleRect(label));
                        assertTrue(label.right <= target.left);
                    });
            UiScreenshotTest.capture(scenario, "05-large-font");
        } finally {
            store.deleteRecorder(id);
            RuntimeEnvironment.setFontScale(1f);
        }
    }

    private static View find(View v, String description) {
        if (description.contentEquals(
                v.getContentDescription() == null ? "" : v.getContentDescription())) return v;
        if (v instanceof ViewGroup g)
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = find(g.getChildAt(i), description);
                if (found != null) return found;
            }
        return null;
    }

    private static View findTitle(View v, String name) {
        if (v instanceof TextView t && name.contentEquals(t.getText())) return v;
        if (v instanceof ViewGroup g)
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findTitle(g.getChildAt(i), name);
                if (found != null) return found;
            }
        return null;
    }
}
