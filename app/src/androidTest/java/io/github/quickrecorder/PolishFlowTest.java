package io.github.quickrecorder;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;

import static io.github.quickrecorder.RecordFlowTest.tap;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.*;

import android.view.View;
import android.widget.ScrollView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class PolishFlowTest {
    @Test
    public void recordingAndReturningToHomeKeepTheScrolledRecorderVisible() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        List<String> ids = new ArrayList<>();
        String name = "Last recorder " + System.nanoTime();
        try {
            for (int i = 0; i < 12; i++)
                ids.add(
                        store.saveRecorder(
                                null, i == 11 ? name : "Recorder " + i, "Scroll regression"));
            try (ActivityScenario<MainActivity> scenario =
                    ActivityScenario.launch(MainActivity.class)) {
                onView(
                                withContentDescription(
                                        androidx.test.platform.app.InstrumentationRegistry
                                                        .getInstrumentation()
                                                        .getTargetContext()
                                                        .getString(R.string.log_prefix)
                                                + name))
                        .perform(scrollTo());
                int[] before = {0};
                scenario.onActivity(
                        a ->
                                before[0] =
                                        findScroll(a.findViewById(android.R.id.content))
                                                .getScrollY());
                assertTrue(before[0] > 0);
                onView(
                                withContentDescription(
                                        androidx.test.platform.app.InstrumentationRegistry
                                                        .getInstrumentation()
                                                        .getTargetContext()
                                                        .getString(R.string.log_prefix)
                                                + name))
                        .perform(tap());
                onView(
                                withContentDescription(
                                        androidx.test.platform.app.InstrumentationRegistry
                                                        .getInstrumentation()
                                                        .getTargetContext()
                                                        .getString(R.string.log_prefix)
                                                + name))
                        .check(matches(isDisplayed()));
                assertEquals(1, store.stats(ids.get(11)).total());
                scenario.onActivity(
                        a ->
                                assertEquals(
                                        before[0],
                                        findScroll(a.findViewById(android.R.id.content))
                                                .getScrollY()));
                onView(
                                withContentDescription(
                                        androidx.test.platform.app.InstrumentationRegistry
                                                        .getInstrumentation()
                                                        .getTargetContext()
                                                        .getString(R.string.view_prefix)
                                                + name))
                        .perform(scrollTo(), tap());
                onView(withContentDescription(R.string.back)).perform(tap());
                onView(
                                withContentDescription(
                                        androidx.test.platform.app.InstrumentationRegistry
                                                        .getInstrumentation()
                                                        .getTargetContext()
                                                        .getString(R.string.log_prefix)
                                                + name))
                        .check(matches(isDisplayed()));
                onView(withId(R.id.nav_settings)).perform(tap());
                onView(withId(R.id.nav_recorders)).perform(tap());
                onView(
                                withContentDescription(
                                        androidx.test.platform.app.InstrumentationRegistry
                                                        .getInstrumentation()
                                                        .getTargetContext()
                                                        .getString(R.string.log_prefix)
                                                + name))
                        .check(matches(isDisplayed()));
            }
        } finally {
            for (String id : ids) store.deleteRecorder(id);
        }
    }

    @Test
    public void newRecorderDraftSurvivesRotationWithoutSavingItPrematurely() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "Draft " + System.nanoTime();
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            onView(allOf(withContentDescription(R.string.add_counter), isDisplayed()))
                    .perform(tap());
            onView(withId(R.id.recorder_name))
                    .inRoot(isDialog())
                    .perform(replaceText(name), closeSoftKeyboard());
            onView(withId(R.id.recorder_purpose))
                    .inRoot(isDialog())
                    .perform(replaceText("尚未保存的用途"), closeSoftKeyboard());
            assertFalse(store.recorders().stream().anyMatch(r -> r.name().equals(name)));
            scenario.recreate();
            onView(withId(R.id.recorder_name)).inRoot(isDialog()).check(matches(withText(name)));
            onView(withId(R.id.recorder_purpose))
                    .inRoot(isDialog())
                    .check(matches(withText("尚未保存的用途")));
            onView(withText(R.string.save)).inRoot(isDialog()).perform(scrollTo(), tap());
            assertTrue(
                    store.recorders().stream()
                            .anyMatch(r -> r.name().equals(name) && r.purpose().equals("尚未保存的用途")));
        } finally {
            for (var r : store.recorders()) if (r.name().equals(name)) store.deleteRecorder(r.id());
        }
    }

    @Test
    public void longNoteStaysCompactInTimelineAndOpensInFull() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "Long note " + System.nanoTime();
        String id = store.saveRecorder(null, name, "");
        var e = store.record(id, "app");
        String note = "很长的备注，保留每一行。\n".repeat(100);
        store.note(e.id(), note);
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            onView(
                            withContentDescription(
                                    androidx.test.platform.app.InstrumentationRegistry
                                                    .getInstrumentation()
                                                    .getTargetContext()
                                                    .getString(R.string.view_prefix)
                                            + name))
                    .perform(scrollTo(), tap());
            onView(withTagValue(is("entry:" + e.id()))).perform(scrollTo());
            scenario.onActivity(
                    a -> {
                        View root = a.findViewById(android.R.id.content);
                        View card = root.findViewWithTag("entry:" + e.id());
                        assertTrue(card.getHeight() < root.getHeight() / 2);
                    });
            onView(withTagValue(is("entry:" + e.id()))).perform(tap());
            onView(withId(R.id.entry_note)).inRoot(isDialog()).check(matches(withText(note)));
            onView(withText(R.string.later)).inRoot(isDialog()).perform(scrollTo(), tap());
            assertEquals(note, store.entry(e.id()).note());
        } finally {
            store.deleteRecorder(id);
        }
    }

    @Test
    public void deleteCounterFromDetailCanBeCancelledAndDoesNotDeleteOtherCounters() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "Delete counter " + System.nanoTime(),
                id = store.saveRecorder(null, name, "");
        String keep = store.saveRecorder(null, "Keep " + System.nanoTime(), "");
        store.record(id, "app");
        store.record(keep, "app");
        store.bind(1, id);
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            onView(
                            withContentDescription(
                                    androidx.test.platform.app.InstrumentationRegistry
                                                    .getInstrumentation()
                                                    .getTargetContext()
                                                    .getString(R.string.view_prefix)
                                            + name))
                    .perform(scrollTo(), tap());
            onView(withContentDescription(R.string.delete_counter)).perform(tap());
            onView(withText(R.string.cancel)).inRoot(isDialog()).perform(tap());
            assertNotNull(store.recorder(id));
            assertEquals(1, store.stats(id).total());
            assertEquals(id, store.bound(1).id());
            onView(withContentDescription(R.string.delete_counter)).perform(tap());
            onView(withText(R.string.delete_all)).inRoot(isDialog()).perform(tap());
            assertNull(store.recorder(id));
            assertTrue(store.entries(id, 10, 0).isEmpty());
            assertNull(store.bound(1));
            assertNotNull(store.recorder(keep));
            assertEquals(1, store.stats(keep).total());
            onView(withId(R.id.nav_recorders)).check(matches(isDisplayed()));
        } finally {
            store.deleteRecorder(id);
            store.deleteRecorder(keep);
        }
    }

    private static ScrollView findScroll(View view) {
        if (view instanceof ScrollView s) return s;
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                ScrollView found = findScroll(group.getChildAt(i));
                if (found != null) return found;
            }
        return null;
    }
}
