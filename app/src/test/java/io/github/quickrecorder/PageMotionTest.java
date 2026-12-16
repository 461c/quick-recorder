package io.github.quickrecorder;

import static org.junit.Assert.*;

import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Shadows;

import java.time.Duration;

@RunWith(AndroidJUnit4.class)
public class PageMotionTest {
    @Test
    public void interruptForwardThenBackWithTabChange() {
        FrameLayout host = new FrameLayout(ApplicationProvider.getApplicationContext());
        PageMotion motion = new PageMotion();
        View home = new View(host.getContext()),
                detail = new View(host.getContext()),
                tab = new View(host.getContext());
        host.addView(home);
        host.layout(0, 0, 360, 720);
        home.layout(0, 0, 360, 720);
        motion.replace(host, home, detail, 32);
        detail.layout(0, 0, 360, 720);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
        motion.replace(host, detail, home, -32);
        motion.replace(host, home, tab, 0);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
        assertNull(home.getParent());
        assertNull(detail.getParent());
        assertEquals(1, host.getChildCount());
        assertSame(tab, host.getChildAt(0));
        assertEquals(1, tab.getAlpha(), 0f);
        assertEquals(0, tab.getTranslationX(), 0f);
    }
}
