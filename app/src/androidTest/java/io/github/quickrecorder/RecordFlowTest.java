package io.github.quickrecorder;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.*;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class RecordFlowTest {
    static androidx.test.espresso.ViewAction tap() {
        if ("Dalvik".equals(System.getProperty("java.vm.name")))
            return androidx.test.espresso.action.ViewActions.click();
        return new androidx.test.espresso.ViewAction() {
            @Override
            public org.hamcrest.Matcher<android.view.View> getConstraints() {
                return isEnabled();
            }

            @Override
            public String getDescription() {
                return "Activate view on the JVM main thread";
            }

            @Override
            public void perform(androidx.test.espresso.UiController ui, android.view.View view) {
                if (!view.performClick()) {
                    android.view.View child = view;
                    for (android.view.ViewParent parent = view.getParent();
                            parent != null;
                            parent = parent.getParent()) {
                        if (parent instanceof android.widget.AdapterView<?> adapter) {
                            int position = adapter.getPositionForView(view);
                            adapter.performItemClick(
                                    child, position, adapter.getAdapter().getItemId(position));
                            break;
                        }
                        if (parent instanceof android.view.View v) child = v;
                    }
                }
                ui.loopMainThreadUntilIdle();
            }
        };
    }

    @Test
    public void recordThenSaveNoteReopenAndDelete() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "Flow test " + System.nanoTime();
        String id = store.saveRecorder(null, name, "Regression");
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            onView(
                            withContentDescription(
                                    androidx.test.platform.app.InstrumentationRegistry
                                                    .getInstrumentation()
                                                    .getTargetContext()
                                                    .getString(R.string.log_prefix)
                                            + name))
                    .perform(scrollTo(), tap());
            onView(withText(R.string.add_note)).perform(tap());
            onView(withId(R.id.entry_note))
                    .inRoot(isDialog())
                    .perform(replaceText("中文备注 📝\n第二行"), closeSoftKeyboard());
            onView(withText(R.string.save_note)).inRoot(isDialog()).perform(scrollTo(), tap());
            assertEquals(1, store.stats(id).total());
            assertEquals("中文备注 📝\n第二行", store.entries(id, 10, 0).get(0).note());
            scenario.recreate();
            onView(
                            withContentDescription(
                                    androidx.test.platform.app.InstrumentationRegistry
                                                    .getInstrumentation()
                                                    .getTargetContext()
                                                    .getString(R.string.view_prefix)
                                            + name))
                    .perform(scrollTo(), tap());
            String entryId = store.entries(id, 10, 0).get(0).id();
            onView(withTagValue(is("entry:" + entryId))).perform(scrollTo(), tap());
            onView(withId(R.id.entry_note))
                    .inRoot(isDialog())
                    .perform(replaceText("已修改"), closeSoftKeyboard());
            onView(withText(R.string.save_note)).inRoot(isDialog()).perform(scrollTo(), tap());
            assertEquals("已修改", store.entries(id, 10, 0).get(0).note());
            onView(withTagValue(is("entry-menu:" + entryId))).perform(scrollTo(), tap());
            onView(withText(R.string.delete_entry)).perform(tap());
            onView(withText(R.string.delete)).inRoot(isDialog()).perform(tap());
            assertEquals(0, store.stats(id).total());
        } finally {
            store.deleteRecorder(id);
        }
    }

    @Test
    public void createRecorderUsingRealEditor() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "Created " + System.nanoTime();
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            onView(allOf(withContentDescription(R.string.add_counter), isDisplayed()))
                    .perform(tap());
            onView(withId(R.id.recorder_name))
                    .inRoot(isDialog())
                    .perform(replaceText(name), closeSoftKeyboard());
            onView(withId(R.id.recorder_purpose))
                    .inRoot(isDialog())
                    .perform(replaceText("新建用途"), closeSoftKeyboard());
            onView(withText(R.string.save)).inRoot(isDialog()).perform(scrollTo(), tap());
            assertTrue(
                    store.recorders().stream()
                            .anyMatch(r -> r.name().equals(name) && r.purpose().equals("新建用途")));
            onView(
                            withContentDescription(
                                    androidx.test.platform.app.InstrumentationRegistry
                                                    .getInstrumentation()
                                                    .getTargetContext()
                                                    .getString(R.string.log_prefix)
                                            + name))
                    .perform(scrollTo(), tap());
        } finally {
            for (RecorderStore.Recorder r : store.recorders())
                if (r.name().equals(name)) store.deleteRecorder(r.id());
        }
    }

    @Test
    public void unsavedNoteSurvivesActivityRecreation() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "Rotate " + System.nanoTime();
        String id = store.saveRecorder(null, name, "");
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            onView(
                            withContentDescription(
                                    androidx.test.platform.app.InstrumentationRegistry
                                                    .getInstrumentation()
                                                    .getTargetContext()
                                                    .getString(R.string.log_prefix)
                                            + name))
                    .perform(scrollTo(), tap());
            onView(withText(R.string.add_note)).perform(tap());
            onView(withId(R.id.entry_note))
                    .inRoot(isDialog())
                    .perform(replaceText("旋转前的草稿"), closeSoftKeyboard());
            scenario.recreate();
            onView(withId(R.id.entry_note)).inRoot(isDialog()).check(matches(withText("旋转前的草稿")));
            onView(withText(R.string.save_note)).inRoot(isDialog()).perform(scrollTo(), tap());
            assertEquals(1, store.stats(id).total());
            assertEquals("旋转前的草稿", store.entries(id, 10, 0).get(0).note());
        } finally {
            store.deleteRecorder(id);
        }
    }

    @Test
    public void clickingSeveralTimesCountsEachClickWithoutOpeningEditor() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "Rapid " + System.nanoTime();
        String id = store.saveRecorder(null, name, "");
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            for (int i = 0; i < 3; i++)
                onView(
                                withContentDescription(
                                        androidx.test.platform.app.InstrumentationRegistry
                                                        .getInstrumentation()
                                                        .getTargetContext()
                                                        .getString(R.string.log_prefix)
                                                + name))
                        .perform(scrollTo(), tap());
            assertEquals(3, store.stats(id).total());
            onView(withId(R.id.nav_timeline)).perform(tap());
            onView(withId(R.id.nav_settings)).perform(tap());
            onView(withText(R.string.backup)).perform(scrollTo()).check(matches(isDisplayed()));
        } finally {
            store.deleteRecorder(id);
        }
    }
}
