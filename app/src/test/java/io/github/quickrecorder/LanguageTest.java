package io.github.quickrecorder;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.res.Configuration;
import android.os.LocaleList;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
public class LanguageTest {
    private Context localized(String languages) {
        Context context = ApplicationProvider.getApplicationContext();
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocales(LocaleList.forLanguageTags(languages));
        return context.createConfigurationContext(configuration);
    }

    @Test
    public void explicitLanguageWinsOverSystemFallback() {
        assertEquals("设置", localized("zh-Hans,en-US").getString(R.string.settings));
        assertEquals("設定", localized("zh-Hant,zh-Hans").getString(R.string.settings));
        assertEquals("Settings", localized("en,zh-Hant").getString(R.string.settings));
    }

    @Test
    @Config(qualifiers = "b+zh+Hans-w390dp-h844dp-mdpi")
    public void simplifiedSettingsSurviveRecreation() throws Exception {
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> a.findViewById(R.id.nav_settings).performClick());
            scenario.recreate();
            scenario.onActivity(
                    a -> {
                        assertEquals("语言", a.getString(R.string.language));
                        assertTrue(a.findViewById(R.id.nav_settings).isSelected());
                    });
            UiScreenshotTest.capture(scenario, "06-settings-zh");
        }
    }

    @Test
    @Config(qualifiers = "b+zh+Hant-w390dp-h844dp-mdpi")
    public void traditionalSettings() throws Exception {
        try (ActivityScenario<MainActivity> scenario =
                ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(
                    a -> {
                        assertEquals("語言", a.getString(R.string.language));
                        a.findViewById(R.id.nav_settings).performClick();
                    });
            UiScreenshotTest.capture(scenario, "07-settings-hant");
        }
    }
}
