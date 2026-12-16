package io.github.quickrecorder;

import static org.junit.Assert.*;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class MaterialUiTest {
    @Test
    public void materialHomeButtonActuallyPersistsAClick() {
        RecorderStore store = RecorderStore.get(ApplicationProvider.getApplicationContext());
        String name = "UI smoke " + System.nanoTime();
        String id = store.saveRecorder(null, name, "MD3 test");
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(
                    activity -> {
                        View root = activity.findViewById(android.R.id.content);
                        TextView title = findText(root, name);
                        assertNotNull(title);
                        View parent = title;
                        while (!(parent instanceof MaterialCardView))
                            parent = (View) parent.getParent();
                        assertTrue(parent instanceof MaterialCardView);
                        View button =
                                findDescription(
                                        parent, activity.getString(R.string.log_prefix) + name);
                        assertTrue(button instanceof MaterialButton);
                        assertTrue(button.performClick());
                        assertEquals(1, store.stats(id).total());
                    });
        } finally {
            store.deleteRecorder(id);
        }
    }

    private static View findDescription(View view, String label) {
        if (label.contentEquals(
                view.getContentDescription() == null ? "" : view.getContentDescription()))
            return view;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDescription(group.getChildAt(i), label);
                if (found != null) return found;
            }
        return null;
    }

    private static TextView findText(View view, String text) {
        if (view instanceof TextView t && text.contentEquals(t.getText())) return t;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        return null;
    }
}
