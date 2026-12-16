package io.github.quickrecorder;

import android.app.LocaleManager;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.LocaleList;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.PopupMenu;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends AppCompatActivity {
    private static final int IMPORT = 200, EXPORT_JSON = 201, EXPORT_MD = 202;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private RecorderStore store;
    private CoordinatorLayout root;
    private LinearLayout content;
    private ScrollView scroll;
    private android.widget.FrameLayout pages;
    private final PageMotion pageMotion = new PageMotion();

    private enum Panel {
        NONE,
        TILES,
        BACKUP
    }

    private Panel panel = Panel.NONE;
    private LinearLayout navigation;
    private SharedPreferences appearance;
    private static final int[] THEMES = {
        0,
        R.style.Violet,
        R.style.Blue,
        R.style.Green,
        R.style.Amber,
        R.style.Red,
        R.style.Rose,
        R.style.Teal,
        R.style.Indigo,
        R.style.Cocoa
    };
    private static final int[] MODES = {
        AppCompatDelegate.MODE_NIGHT_UNSPECIFIED,
        AppCompatDelegate.MODE_NIGHT_NO,
        AppCompatDelegate.MODE_NIGHT_YES
    };

    private String selected;
    private int tab = R.id.nav_recorders, visible = 50;
    private boolean transferring;
    private BottomSheetDialog editor;
    private TextInputEditText activeNote;
    private String activeEntry;
    private String lastRecordedId;
    private TextInputEditText activeName, activePurpose;
    private String activeRecorderId;
    private String editorKind;
    private Snackbar feedback;
    private final Map<String, Integer> pagePositions = new HashMap<>(),
            pageLimits = new HashMap<>();
    private List<RecorderStore.Recorder> displayedRecorders;
    private String renderedPage;
    private int renderGeneration;
    private boolean pendingPosition;

    @Override
    public void onCreate(Bundle state) {
        appearance = getSharedPreferences("appearance", MODE_PRIVATE);
        getDelegate().setLocalNightMode(MODES[appearance.getInt("mode", 0)]);
        super.onCreate(state);
        int palette = appearance.getInt("palette", 0);
        if (palette == 0) DynamicColors.applyToActivityIfAvailable(this);
        else getTheme().applyStyle(THEMES[palette], true);
        RecorderTileService.refresh(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        store = RecorderStore.get(this);
        if (state != null) {
            lastRecordedId = state.getString("lastRecordedId");
            selected = state.getString("selected");
            panel = Panel.valueOf(state.getString("panel", "NONE"));
            visible = state.getInt("visible", 50);
            tab = state.getInt("tab", R.id.nav_recorders);
            Bundle positions = state.getBundle("pagePositions"),
                    limits = state.getBundle("pageLimits");
            if (positions != null)
                for (String key : positions.keySet()) pagePositions.put(key, positions.getInt(key));
            if (limits != null)
                for (String key : limits.keySet()) pageLimits.put(key, limits.getInt(key));
        }
        root = new CoordinatorLayout(this);
        root.setBackgroundColor(color(com.google.android.material.R.attr.colorSurface));
        pages = new android.widget.FrameLayout(this);
        root.addView(pages, new CoordinatorLayout.LayoutParams(-1, -1));
        int background = color(com.google.android.material.R.attr.colorSurface);
        View topFade = new View(this);
        topFade.setBackground(
                new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {background, background & 0xffffff}));
        root.addView(topFade, new CoordinatorLayout.LayoutParams(-1, dp(20)));
        // Fade scrolling content into the page below the floating destinations.
        int surface = color(com.google.android.material.R.attr.colorSurface);
        View fade = new View(this);
        fade.setBackground(
                new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {surface & 0x00ffffff, surface, surface}));
        CoordinatorLayout.LayoutParams bottom = new CoordinatorLayout.LayoutParams(-1, dp(106));
        bottom.gravity = Gravity.BOTTOM;
        root.addView(fade, bottom);
        installNavigation();
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(
                root,
                (view, insets) -> {
                    Insets i =
                            insets.getInsets(
                                    WindowInsetsCompat.Type.systemBars()
                                            | WindowInsetsCompat.Type.displayCutout());
                    view.setPadding(i.left, i.top, i.right, i.bottom);
                    return WindowInsetsCompat.CONSUMED;
                });
        getOnBackPressedDispatcher()
                .addCallback(
                        this,
                        new OnBackPressedCallback(true) {
                            @Override
                            public void handleOnBackPressed() {
                                if (showingChildPage()) closeChild();
                                else if (tab != R.id.nav_recorders) selectTab(R.id.nav_recorders);
                                else {
                                    setEnabled(false);
                                    getOnBackPressedDispatcher().onBackPressed();
                                    setEnabled(true);
                                }
                            }
                        });
        render();
        handleIntent(getIntent());
        if (state != null && "recorder".equals(state.getString("editorKind"))) {
            String id = state.getString("recorderDraftId");
            RecorderStore.Recorder r = id == null ? null : store.recorder(id);
            if (id == null || r != null)
                root.post(
                        () ->
                                editRecorder(
                                        r,
                                        state.getString("recorderDraftName", ""),
                                        state.getString("recorderDraftPurpose", "")));
        } else if (state != null && state.getString("entryDraftId") != null) {
            RecorderStore.Entry e = store.entry(state.getString("entryDraftId"));
            if (e != null) root.post(() -> editNote(e, state.getString("entryDraft", e.note())));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (content != null) render();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("lastRecordedId", lastRecordedId);
        rememberPosition();
        out.putString("selected", selected);
        out.putString("panel", panel.name());
        out.putInt("tab", tab);
        out.putInt("visible", visible);
        Bundle positions = new Bundle(), limits = new Bundle();
        for (var e : pagePositions.entrySet()) positions.putInt(e.getKey(), e.getValue());
        for (var e : pageLimits.entrySet()) limits.putInt(e.getKey(), e.getValue());
        out.putBundle("pagePositions", positions);
        out.putBundle("pageLimits", limits);
        out.putString("editorKind", editorKind);
        if (activeName != null && activePurpose != null) {
            out.putString("recorderDraftId", activeRecorderId);
            out.putString("recorderDraftName", value(activeName));
            out.putString("recorderDraftPurpose", value(activePurpose));
        }
        if (activeEntry != null && activeNote != null) {
            out.putString("entryDraftId", activeEntry);
            out.putString("entryDraft", value(activeNote));
        }
    }

    @Override
    protected void onDestroy() {
        pageMotion.finish();
        if (editor != null) editor.dismiss();
        super.onDestroy();
    }

    private void handleIntent(Intent intent) {
        int slot = intent.getIntExtra("configureTile", 0);
        intent.removeExtra("configureTile");
        if (slot > 0 && slot <= 3) root.post(() -> chooseTile(slot));
    }

    private Locale appLocale() {
        return getResources().getConfiguration().getLocales().get(0);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int color(int attr) {
        return MaterialColors.getColor(this, attr, "QuickRecorder");
    }

    private LinearLayout column(Context context) {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private LinearLayout row() {
        LinearLayout v = new LinearLayout(this);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private TextView text(Context context, String value, int size, boolean bold) {
        TextView t = new TextView(context);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLineSpacing(dp(3), 1);
        return t;
    }

    private TextView text(String value, int size, boolean bold) {
        return text(this, value, size, bold);
    }

    private void muted(LinearLayout parent, String value) {
        TextView t = text(value, 13, false);
        t.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
        t.setPadding(0, dp(6), 0, dp(6));
        parent.addView(t);
    }

    private void heading(String title, String subtitle) {
        TextView t = text(title, 20, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(24), 0, dp(8));
        content.addView(t, lp);
        if (subtitle != null) muted(content, subtitle);
    }

    private LinearLayout card(int background) {
        MaterialCardView card = new MaterialCardView(this);
        card.setRadius(dp(28));
        card.setClipToOutline(true);
        card.setCardElevation(0);
        card.setStrokeWidth(0);
        card.setCardBackgroundColor(background);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(9), 0, dp(9));
        content.addView(card, lp);
        LinearLayout body = column(this);
        body.setPadding(dp(20), dp(20), dp(20), dp(20));
        card.addView(body);
        return body;
    }

    private LinearLayout card() {
        return card(color(com.google.android.material.R.attr.colorSurfaceContainerLow));
    }

    private MaterialButton button(Context context, String label, boolean filled, Runnable action) {
        MaterialButton b =
                new MaterialButton(
                        context,
                        null,
                        filled
                                ? com.google.android.material.R.attr.materialButtonStyle
                                : androidx.appcompat.R.attr.borderlessButtonStyle);
        b.setCornerRadius(dp(28));
        b.setText(label);
        b.setAllCaps(false);
        b.setMinHeight(dp(48));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void success(String value) {
        if (!isFinishing() && !isDestroyed())
            android.widget.Toast.makeText(this, value, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void message(String value) {
        if (!isFinishing() && !isDestroyed())
            Snackbar.make(root, value, Snackbar.LENGTH_LONG).setAnchorView(navigation).show();
    }

    private void rememberPosition() {
        if (renderedPage != null) {
            if (!pendingPosition) pagePositions.put(renderedPage, scroll.getScrollY());
            pageLimits.put(renderedPage, visible);
        }
    }

    private boolean showingChildPage() {
        return selected != null || panel != Panel.NONE;
    }

    private void closeChild() {
        panel = Panel.NONE;
        selected = null;
        render();
    }

    private void switchPage(String nextPage) {
        if (nextPage.equals(renderedPage)) {
            content.removeAllViews();
            return;
        }
        boolean forward = ("tab:" + tab).equals(renderedPage) && showingChildPage();
        boolean backward =
                renderedPage != null
                        && !showingChildPage()
                        && ((renderedPage.startsWith("recorder:") && tab == R.id.nav_recorders)
                                || (renderedPage.startsWith("settings:")
                                        && tab == R.id.nav_settings));
        ScrollView outgoing = scroll;
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, 0, 0, dp(86));
        content = column(this);
        content.setPadding(dp(22), dp(22), dp(22), dp(20));
        scroll.addView(content);
        pageMotion.replace(pages, outgoing, scroll, forward ? dp(32) : backward ? -dp(32) : 0);
    }

    private void pageTitle(String value) {
        LinearLayout line = row();
        line.setPadding(0, 0, 0, dp(9));
        if (showingChildPage()) {
            MaterialButton back =
                    iconAction(
                            R.drawable.ic_back, getString(R.string.back), false, this::closeChild);
            back.setBackgroundTintList(ColorStateList.valueOf(0));
            back.setIconTint(
                    ColorStateList.valueOf(
                            color(com.google.android.material.R.attr.colorOnSurface)));
            line.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        TextView title = text(value, showingChildPage() ? 24 : 28, true);
        title.setGravity(
                showingChildPage() ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        title.setAccessibilityHeading(true);
        title.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setMinHeight(dp(36));
        line.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(line);
    }

    private void render() {
        rememberPosition();
        if (selected != null && store.recorder(selected) == null) selected = null;
        String nextPage =
                selected != null
                        ? "recorder:" + selected
                        : panel != Panel.NONE ? "settings:" + panel : "tab:" + tab;
        switchPage(nextPage);
        visible = pageLimits.getOrDefault(nextPage, 50);
        renderedPage = nextPage;
        int desiredY = pagePositions.getOrDefault(nextPage, 0), generation = ++renderGeneration;
        pendingPosition = true;
        displayedRecorders = store.recorders();
        updateNavigation();
        if (selected != null) {
            RecorderStore.Recorder recorder = store.recorder(selected);
            pageTitle(recorder.name());
            detail(recorder);
        } else if (panel == Panel.TILES) {
            pageTitle(getString(R.string.quick_settings));
            tilePage();
        } else if (panel == Panel.BACKUP) {
            pageTitle(getString(R.string.backup));
            backupPage();
        } else if (tab == R.id.nav_timeline) {
            pageTitle(getString(R.string.timeline));
            timeline();
        } else if (tab == R.id.nav_settings) {
            pageTitle(getString(R.string.settings));
            settings();
        } else {
            pageTitle(getString(R.string.app_name));
            home();
        }
        scroll.post(
                () -> {
                    if (generation == renderGeneration) {
                        scroll.scrollTo(0, desiredY);
                        pendingPosition = false;
                    }
                });
    }

    private void summary(RecorderStore.Stats stats) {
        LinearLayout body = card();
        body.setPadding(0, 0, 0, dp(18));
        LinearLayout header = row();
        int ink = color(com.google.android.material.R.attr.colorOnPrimaryContainer);
        int accent = color(androidx.appcompat.R.attr.colorPrimary);
        int background = color(com.google.android.material.R.attr.colorPrimaryContainer);
        boolean dark =
                (getResources().getConfiguration().uiMode
                                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                        == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        GradientDrawable band = new GradientDrawable();
        float radius = dp(28);
        band.setCornerRadii(new float[] {radius, radius, radius, radius, 0, 0, 0, 0});
        band.setColor(
                androidx.core.graphics.ColorUtils.blendARGB(background, accent, dark ? 0 : .08f));
        header.setBackground(band);
        header.setPadding(dp(20), dp(15), dp(20), dp(15));
        android.widget.ImageView chartIcon = new android.widget.ImageView(this);
        chartIcon.setImageResource(R.drawable.ic_chart);
        chartIcon.setImageTintList(ColorStateList.valueOf(ink));
        header.addView(chartIcon, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView date =
                text(
                        LocalDate.now()
                                .format(
                                        DateTimeFormatter.ofPattern(
                                                getString(R.string.home_date), appLocale())),
                        16,
                        true);
        date.setTextColor(ink);
        date.setPadding(dp(10), 0, 0, 0);
        header.addView(date, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(header);
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(12), dp(10), dp(12), 0);
        long[] values = {stats.today(), stats.week(), stats.total()};
        String[] labels = {
            getString(R.string.today), getString(R.string.week), getString(R.string.total)
        };
        for (int i = 0; i < 3; i++) {
            LinearLayout cell = column(this);
            cell.setGravity(Gravity.CENTER);
            TextView number = text("" + values[i], i == 0 ? 40 : 30, true);
            number.setGravity(Gravity.CENTER);
            number.setMaxLines(1);
            number.setTextColor(
                    i == 0 ? accent : color(com.google.android.material.R.attr.colorOnSurface));
            number.setAutoSizeTextTypeUniformWithConfiguration(
                    16, i == 0 ? 40 : 30, 1, TypedValue.COMPLEX_UNIT_SP);
            cell.addView(number, new LinearLayout.LayoutParams(-1, dp(56)));
            TextView label = text(labels[i], 13, true);
            label.setGravity(Gravity.CENTER);
            label.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
            label.setPadding(0, 0, 0, 0);
            cell.addView(label);
            if (i > 0) {
                View divider = new View(this);
                divider.setBackgroundColor(number.getCurrentTextColor());
                divider.setAlpha(.18f);
                line.addView(divider, new LinearLayout.LayoutParams(dp(1), dp(40)));
            }
            line.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        body.addView(line);
        weekChart(body);
    }

    private void weekChart(LinearLayout body) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        long[] counts = store.dailyCounts(selected, today, zone);
        long peak = 1;
        for (long n : counts) peak = Math.max(peak, n);
        int ink = color(androidx.appcompat.R.attr.colorPrimary);
        LinearLayout chart = row();
        chart.setPadding(dp(16), dp(20), dp(16), 0);
        chart.setContentDescription(getString(R.string.week_title));
        DateTimeFormatter date =
                DateTimeFormatter.ofPattern(getString(R.string.day_date), appLocale());
        for (int i = 0; i < 7; i++) {
            LocalDate day = today.minusDays(6 - i);
            LinearLayout cell = column(this);
            cell.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            cell.setContentDescription(day.format(date) + " · " + counts[i]);
            android.widget.FrameLayout track = new android.widget.FrameLayout(this);
            GradientDrawable rail = new GradientDrawable();
            rail.setColor(ink);
            rail.setAlpha(24);
            rail.setCornerRadius(dp(14));
            track.setBackground(rail);
            if (counts[i] > 0) {
                View bar = new View(this);
                GradientDrawable fill = new GradientDrawable();
                fill.setColor(ink);
                fill.setCornerRadius(dp(14));
                bar.setBackground(fill);
                bar.setAlpha(i == 6 ? 1f : .62f);
                int height = Math.max(dp(5), Math.round(dp(44) * (float) counts[i] / peak));
                track.addView(
                        bar,
                        new android.widget.FrameLayout.LayoutParams(-1, height, Gravity.BOTTOM));
            }
            cell.addView(track, new LinearLayout.LayoutParams(dp(24), dp(44)));
            TextView label = text(Integer.toString(day.getDayOfMonth()), 12, i == 6);
            label.setTextColor(
                    i == 6 ? ink : color(com.google.android.material.R.attr.colorOnSurfaceVariant));
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, dp(6), 0, 0);
            cell.addView(label);
            chart.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        chart.setGravity(Gravity.BOTTOM);
        body.addView(chart);
    }

    private LinearLayout emptyState(int icon, int title, int hint) {
        LinearLayout body = card();
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(24), dp(36), dp(24), dp(36));
        View mark = badge(icon);
        body.addView(mark, new LinearLayout.LayoutParams(dp(54), dp(54)));
        TextView label = text(getString(title), 20, true);
        label.setPadding(0, dp(16), 0, dp(8));
        label.setGravity(Gravity.CENTER);
        body.addView(label);
        TextView description = text(getString(hint), 14, false);
        description.setGravity(Gravity.CENTER);
        description.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
        body.addView(description);
        return body;
    }

    private void home() {
        List<RecorderStore.Recorder> rs = displayedRecorders;
        if (rs.isEmpty()) {
            LinearLayout first =
                    emptyState(R.drawable.ic_chart, R.string.empty_title, R.string.empty_body);
            MaterialButton create =
                    tonalButton(R.drawable.ic_add, R.string.add_counter, () -> editRecorder(null));
            create.setId(R.id.create_recorder);
            create.setContentDescription(getString(R.string.add_counter));
            tintAction(create, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = dp(20);
            first.addView(create, lp);
            return;
        }
        summary(store.stats(null));
        Map<String, RecorderStore.Stats> counts = store.statsByRecorder();
        LinearLayout header = row();
        header.setPadding(dp(4), dp(6), dp(4), dp(4));
        header.addView(
                text(getString(R.string.counters), 20, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        MaterialButton add =
                iconAction(
                        R.drawable.ic_new_counter,
                        getString(R.string.add_counter),
                        false,
                        () -> editRecorder(null));
        add.setId(R.id.create_recorder);
        header.addView(add, new LinearLayout.LayoutParams(dp(48), dp(48)));
        content.addView(header);
        RecorderStore.Entry last = lastRecordedId == null ? null : store.entry(lastRecordedId);
        for (RecorderStore.Recorder r : rs) {
            RecorderStore.Stats s = counts.get(r.id());
            LinearLayout body = card();
            body.setPadding(dp(18), dp(18), dp(16), dp(18));
            MaterialCardView surface = (MaterialCardView) body.getParent();
            surface.setRadius(dp(22));
            LinearLayout.LayoutParams cardParams =
                    (LinearLayout.LayoutParams) surface.getLayoutParams();
            cardParams.topMargin = cardParams.bottomMargin = dp(7);
            LinearLayout line = row();
            LinearLayout words = column(this);
            words.setPadding(0, 0, dp(12), 0);
            TextView name = text(r.name(), 18, true);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(name);
            if (!r.purpose().isEmpty()) {
                TextView caption = text(r.purpose(), 12, false);
                caption.setTextColor(
                        color(com.google.android.material.R.attr.colorOnSurfaceVariant));
                caption.setMaxLines(1);
                caption.setEllipsize(TextUtils.TruncateAt.END);
                caption.setPadding(0, dp(5), 0, 0);
                words.addView(caption);
            }
            TextView count = text(getString(R.string.stats, s.today(), s.total()), 13, true);
            count.setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
            count.setPadding(0, dp(7), 0, 0);
            words.addView(count);
            line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            MaterialButton plus =
                    iconAction(
                            R.drawable.ic_add,
                            getString(R.string.log_prefix) + r.name(),
                            true,
                            () -> record(r));
            line.addView(plus, new LinearLayout.LayoutParams(dp(56), dp(56)));
            body.addView(line);
            LinearLayout footer = row();
            footer.setGravity(Gravity.END);
            if (last != null && last.recorderId().equals(r.id())) {
                String label =
                        last.note().isEmpty()
                                ? getString(R.string.add_note)
                                : getString(R.string.edit_note);
                MaterialButton note =
                        button(
                                this,
                                label,
                                false,
                                () -> {
                                    RecorderStore.Entry current = store.entry(last.id());
                                    if (current != null) editNote(current, current.note());
                                });
                note.setContentDescription(label);
                note.setMinWidth(0);
                note.setMinimumWidth(0);
                note.setIconResource(R.drawable.ic_edit);
                note.setIconSize(dp(18));
                note.setIconPadding(dp(6));
                note.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
                tintAction(note, false);
                footer.setPadding(0, dp(10), 0, 0);
                footer.addView(note, new LinearLayout.LayoutParams(-1, -2));
                body.addView(footer, new LinearLayout.LayoutParams(-1, -2));
            }
            plus.setStateDescription(getString(R.string.today_count, s.today()));
            MaterialCardView card = (MaterialCardView) body.getParent();
            card.setContentDescription(getString(R.string.view_prefix) + r.name());
            card.setStateDescription(getString(R.string.stats, s.today(), s.total()));
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(
                    v -> {
                        selected = r.id();
                        render();
                    });
        }
    }

    private void detail(RecorderStore.Recorder r) {
        if (!r.purpose().isEmpty()) muted(content, r.purpose());
        summary(store.stats(r.id()));
        LinearLayout actions = row();
        actions.setGravity(Gravity.TOP);
        actions.setPadding(0, dp(12), 0, dp(2));
        roundAction(actions, R.drawable.ic_edit, R.string.edit, false, () -> editRecorder(r));
        roundAction(actions, R.drawable.ic_add, R.string.log_once, true, () -> record(r));
        roundAction(
                actions,
                R.drawable.ic_delete,
                R.string.delete_counter,
                false,
                () -> confirmDeleteRecorder(r));
        content.addView(actions);
        heading(getString(R.string.entries), getString(R.string.note_hint));
        entries(store.entries(r.id(), visible + 1, 0), false);
    }

    private void timeline() {
        LinearLayout body = card(color(com.google.android.material.R.attr.colorPrimaryContainer));
        LinearLayout line = row();
        int ink = color(com.google.android.material.R.attr.colorOnPrimaryContainer);
        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageResource(R.drawable.ic_timeline);
        icon.setImageTintList(ColorStateList.valueOf(ink));
        line.addView(icon, new LinearLayout.LayoutParams(dp(30), dp(30)));
        LinearLayout words = column(this);
        words.setPadding(dp(16), 0, 0, 0);
        TextView heading = text(getString(R.string.recent), 16, true);
        heading.setTextColor(ink);
        words.addView(heading);
        TextView meta =
                text(
                        getString(
                                R.string.timeline_meta,
                                store.stats(null).total(),
                                ZoneId.systemDefault().getId()),
                        13,
                        false);
        meta.setTextColor(ink);
        meta.setPadding(0, dp(5), 0, 0);
        words.addView(meta);
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(line);
        entries(store.timeline(visible + 1), true);
    }

    private String dayLabel(LocalDate date) {
        LocalDate today = LocalDate.now();
        if (date.equals(today)) return getString(R.string.today_heading);
        if (date.equals(today.minusDays(1))) return getString(R.string.yesterday);
        return date.format(
                DateTimeFormatter.ofPattern(
                        date.getYear() == today.getYear()
                                ? getString(R.string.day_date)
                                : getString(R.string.year_date),
                        appLocale()));
    }

    private void entries(List<RecorderStore.Entry> es, boolean showName) {
        if (es.isEmpty()) {
            emptyState(R.drawable.ic_timeline, R.string.no_entries, R.string.no_entries_hint);
            return;
        }
        Map<String, String> names = new HashMap<>();
        for (var r : displayedRecorders) names.put(r.id(), r.name());
        String previous = "";
        for (int i = 0; i < Math.min(es.size(), visible); i++) {
            RecorderStore.Entry e = es.get(i);
            var time = Instant.ofEpochMilli(e.time()).atZone(ZoneId.systemDefault());
            String day = time.toLocalDate().toString();
            if (!day.equals(previous)) {
                TextView date = text(dayLabel(time.toLocalDate()), 14, true);
                date.setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
                date.setPadding(dp(4), dp(18), 0, dp(4));
                content.addView(date);
                previous = day;
            }
            LinearLayout body = card();
            body.setPadding(dp(18), dp(16), dp(10), dp(16));
            MaterialCardView container = (MaterialCardView) body.getParent();
            container.setRadius(dp(22));
            LinearLayout.LayoutParams spacing =
                    (LinearLayout.LayoutParams) container.getLayoutParams();
            spacing.topMargin = spacing.bottomMargin = dp(7);
            LinearLayout line = row();
            line.addView(
                    badge(e.source().equals("tile") ? R.drawable.ic_grid : R.drawable.ic_timeline));
            LinearLayout title = column(this);
            title.setPadding(dp(12), 0, 0, 0);
            if (showName) {
                TextView name =
                        text(
                                names.getOrDefault(e.recorderId(), getString(R.string.entries)),
                                15,
                                true);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                title.addView(name);
            }
            TextView metadata =
                    text(
                            time.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                                    + " · "
                                    + (e.source().equals("tile")
                                            ? getString(R.string.quick_settings)
                                            : getString(R.string.app_source)),
                            12,
                            false);
            metadata.setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
            metadata.setPadding(0, showName ? dp(4) : 0, 0, 0);
            title.addView(metadata);
            line.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            MaterialButton more = button(this, "", false, () -> {});
            more.setIconResource(R.drawable.ic_more);
            more.setIconPadding(0);
            more.setPadding(dp(12), 0, dp(12), 0);
            more.setMinWidth(0);
            more.setMinimumWidth(0);
            more.setTag("entry-menu:" + e.id());
            more.setContentDescription(
                    getString(R.string.entry_actions)
                            + time.format(
                                    DateTimeFormatter.ofPattern(
                                            getString(R.string.entry_date), appLocale())));
            more.setOnClickListener(
                    v -> {
                        PopupMenu menu = new PopupMenu(this, more);
                        menu.getMenu()
                                .add(getString(R.string.edit_note))
                                .setOnMenuItemClickListener(
                                        x -> {
                                            editNote(e, e.note());
                                            return true;
                                        });
                        menu.getMenu()
                                .add(getString(R.string.delete_entry))
                                .setOnMenuItemClickListener(
                                        x -> {
                                            deleteEntry(e);
                                            return true;
                                        });
                        menu.show();
                    });
            line.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
            body.addView(line);
            TextView note =
                    text(e.note().isEmpty() ? getString(R.string.add_note) : e.note(), 15, false);
            note.setTextColor(
                    e.note().isEmpty()
                            ? color(androidx.appcompat.R.attr.colorPrimary)
                            : color(com.google.android.material.R.attr.colorOnSurface));
            note.setMaxLines(4);
            note.setEllipsize(TextUtils.TruncateAt.END);
            note.setPadding(0, dp(6), 0, 0);
            title.addView(note);
            line.setGravity(Gravity.TOP);
            container.setTag("entry:" + e.id());
            container.setContentDescription(
                    getString(R.string.edit_note_prefix)
                            + names.getOrDefault(e.recorderId(), getString(R.string.entries))
                            + getString(R.string.comma)
                            + time.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                            + getString(R.string.comma)
                            + (e.note().isEmpty()
                                    ? getString(R.string.add_note)
                                    : e.note().substring(0, Math.min(120, e.note().length()))));
            container.setOnClickListener(v -> editNote(e, e.note()));
            container.setClickable(true);
            container.setFocusable(true);
        }
        if (es.size() > visible)
            content.addView(
                    button(
                            this,
                            getString(R.string.load_more),
                            false,
                            () -> {
                                visible += 50;
                                render();
                            }));
    }

    private void selectTab(int id) {
        if (feedback != null) feedback.dismiss();
        panel = Panel.NONE;
        tab = id;
        selected = null;
        render();
    }

    private void installNavigation() {
        navigation = row();
        navigation.setId(R.id.main_navigation);
        navigation.setPadding(dp(6), dp(6), dp(6), dp(6));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(48));
        pill.setColor(color(com.google.android.material.R.attr.colorPrimaryContainer));
        navigation.setBackground(pill);
        navigation.setElevation(dp(12));
        CoordinatorLayout.LayoutParams lp = new CoordinatorLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(12);
        root.addView(navigation, lp);
        destination(R.id.nav_recorders, R.drawable.ic_grid, getString(R.string.recorders));
        destination(R.id.nav_timeline, R.drawable.ic_timeline, getString(R.string.timeline));
        destination(R.id.nav_settings, R.drawable.ic_settings, getString(R.string.settings));
    }

    private void destination(int id, int icon, String label) {
        MaterialButton item = button(this, label, true, () -> selectTab(id));
        item.setId(id);
        item.setContentDescription(label);
        item.setIconResource(icon);
        item.setIconSize(dp(24));
        item.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        item.setInsetTop(0);
        item.setInsetBottom(0);
        item.setStateListAnimator(null);
        item.setElevation(0);
        item.setMinWidth(dp(52));
        item.setMinimumWidth(dp(52));
        item.setMaxLines(1);
        item.setEllipsize(TextUtils.TruncateAt.END);
        navigation.addView(item, new LinearLayout.LayoutParams(-2, dp(54)));
    }

    private void updateNavigation() {
        for (int i = 0; i < navigation.getChildCount(); i++) {
            MaterialButton b = (MaterialButton) navigation.getChildAt(i);
            boolean active = b.getId() == tab;
            int ink =
                    color(
                            active
                                    ? com.google.android.material.R.attr.colorOnPrimary
                                    : com.google.android.material.R.attr.colorOnPrimaryContainer);
            b.setSelected(active);
            b.setText(active ? b.getContentDescription() : "");
            b.setTextColor(ink);
            b.setIconTint(ColorStateList.valueOf(ink));
            b.setIconPadding(active ? dp(8) : 0);
            b.setPaddingRelative(dp(14), 0, dp(14), 0);
            b.setMaxWidth(dp(Math.max(84, getResources().getConfiguration().screenWidthDp - 136)));
            b.setBackgroundTintList(
                    ColorStateList.valueOf(
                            active ? color(androidx.appcompat.R.attr.colorPrimary) : 0));
        }
    }

    private View badge(int icon) {
        android.widget.ImageView image = new android.widget.ImageView(this);
        image.setImageResource(icon);
        image.setImageTintList(
                ColorStateList.valueOf(
                        color(com.google.android.material.R.attr.colorOnPrimaryContainer)));
        image.setPadding(dp(9), dp(9), dp(9), dp(9));
        GradientDrawable circle = new GradientDrawable();
        circle.setCornerRadius(dp(14));
        circle.setColor(color(com.google.android.material.R.attr.colorPrimaryContainer));
        image.setBackground(circle);
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return image;
    }

    private LinearLayout section(int icon, String title, String subtitle) {
        LinearLayout body = card(), header = row(), labels = column(this);
        header.addView(badge(icon));
        labels.setPadding(dp(14), 0, 0, 0);
        labels.addView(text(title, 16, true));
        muted(labels, subtitle);
        header.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        header.setPadding(0, 0, 0, dp(12));
        body.addView(header);
        return body;
    }

    private void appearanceCard() {
        LinearLayout body =
                section(
                        R.drawable.ic_palette,
                        getString(R.string.appearance),
                        getString(R.string.appearance_hint));
        body.addView(text(getString(R.string.theme_color), 14, true));
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout colors = row();
        colors.setPadding(0, dp(12), 0, dp(18));
        scroller.addView(colors);
        body.addView(scroller);
        String[] names = {
            getString(R.string.dynamic),
            getString(R.string.violet),
            getString(R.string.blue),
            getString(R.string.green),
            getString(R.string.orange),
            getString(R.string.red),
            getString(R.string.rose),
            getString(R.string.teal),
            getString(R.string.indigo),
            getString(R.string.brown)
        };
        int current = appearance.getInt("palette", 0);
        for (int i = 0; i < THEMES.length; i++) {
            int index = i;
            int tint =
                    i == 0
                            ? getColor(android.R.color.system_accent1_600)
                            : MaterialColors.getColor(
                                    new android.view.ContextThemeWrapper(this, THEMES[i]),
                                    androidx.appcompat.R.attr.colorPrimary,
                                    "palette");
            MaterialButton swatch =
                    button(
                            this,
                            "",
                            true,
                            () -> {
                                if (index != current) {
                                    appearance.edit().putInt("palette", index).apply();
                                    recreate();
                                }
                            });
            swatch.setContentDescription(names[i]);
            swatch.setSelected(i == current);
            swatch.setPadding(0, 0, 0, 0);
            swatch.setInsetTop(0);
            swatch.setInsetBottom(0);
            swatch.setElevation(0);
            swatch.setStateListAnimator(null);
            swatch.setBackgroundTintList(ColorStateList.valueOf(tint));
            swatch.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
            swatch.setIconPadding(0);
            swatch.setIconTint(
                    ColorStateList.valueOf(
                            androidx.core.graphics.ColorUtils.calculateLuminance(tint) > .35
                                    ? 0xff17151b
                                    : 0xffffffff));
            if (i == current) swatch.setIconResource(R.drawable.ic_check);
            else if (i == 0) swatch.setIconResource(R.drawable.ic_palette);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
            lp.setMarginEnd(dp(10));
            colors.addView(swatch, lp);
            if (i == current)
                scroller.post(() -> scroller.scrollTo(Math.max(0, swatch.getLeft() - dp(58)), 0));
        }
        body.addView(text(getString(R.string.display_mode), 14, true));
        ChipGroup group = new ChipGroup(this);
        group.setSingleSelection(true);
        String[] modes = {
            getString(R.string.system_default), getString(R.string.light), getString(R.string.dark)
        };
        for (int i = 0; i < MODES.length; i++) {
            int index = i;
            Chip chip = new Chip(this);
            chip.setText(modes[i]);
            chip.setCheckable(true);
            chip.setCheckedIconVisible(true);
            group.addView(chip);
            chip.setChecked(appearance.getInt("mode", 0) == i);
            chip.setOnClickListener(
                    v -> {
                        appearance.edit().putInt("mode", index).apply();
                        getDelegate().setLocalNightMode(MODES[index]);
                    });
        }
        group.setSelectionRequired(true);
        body.addView(group);
        LocaleManager manager = getSystemService(LocaleManager.class);
        String[] languages = {
            getString(R.string.system_default),
            getString(R.string.simplified),
            getString(R.string.traditional),
            "English"
        };
        String[] tags = {"", "zh-Hans", "zh-Hant", "en"};
        LocaleList locales = manager.getApplicationLocales();
        int selectedLanguage = 0;
        if (!locales.isEmpty()) {
            Locale locale = locales.get(0);
            selectedLanguage =
                    "en".equals(locale.getLanguage())
                            ? 3
                            : "Hant".equals(locale.getScript()) ? 2 : 1;
        }
        int checked = selectedLanguage;
        settingRow(
                body,
                getString(R.string.language),
                languages[checked],
                () ->
                        new MaterialAlertDialogBuilder(this)
                                .setTitle(getString(R.string.language))
                                .setSingleChoiceItems(
                                        languages,
                                        checked,
                                        (dialog, index) -> {
                                            dialog.dismiss();
                                            manager.setApplicationLocales(
                                                    LocaleList.forLanguageTags(tags[index]));
                                        })
                                .setNegativeButton(getString(R.string.cancel), null)
                                .show(),
                false);
    }

    private void settings() {
        appearanceCard();
        panelLink(Panel.TILES, R.drawable.ic_grid, R.string.quick_settings, R.string.tiles_hint);
        panelLink(Panel.BACKUP, R.drawable.ic_backup, R.string.backup, R.string.backup_hint);
        TextView footer = text(getString(R.string.privacy), 13, false);
        footer.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(18), 0, dp(12));
        content.addView(footer);
    }

    private void panelLink(Panel target, int icon, int label, int hint) {
        LinearLayout body = section(icon, getString(label), getString(hint));
        LinearLayout header = (LinearLayout) body.getChildAt(0);
        header.setPadding(0, 0, 0, 0);
        android.widget.ImageView arrow = new android.widget.ImageView(this);
        arrow.setImageResource(R.drawable.ic_chevron);
        arrow.setImageTintList(
                ColorStateList.valueOf(
                        color(com.google.android.material.R.attr.colorOnSurfaceVariant)));
        header.addView(arrow, new LinearLayout.LayoutParams(dp(24), dp(24)));
        MaterialCardView link = (MaterialCardView) body.getParent();
        link.setFocusable(true);
        link.setContentDescription(getString(label) + getString(R.string.comma) + getString(hint));
        link.setOnClickListener(
                v -> {
                    panel = target;
                    render();
                });
    }

    private void tilePage() {
        LinearLayout shortcuts =
                section(
                        R.drawable.ic_grid,
                        getString(R.string.tiles),
                        getString(R.string.tiles_hint));
        for (int i = 1; i <= 3; i++) {
            final int slot = i;
            RecorderStore.Recorder r = store.bound(i);
            settingRow(
                    shortcuts,
                    getString(R.string.tile_prefix) + i,
                    r == null ? getString(R.string.unlinked) : r.name(),
                    () -> chooseTile(slot),
                    i < 3);
        }
        shortcuts.addView(tonalButton(R.drawable.ic_help, R.string.tile_help, this::tiles));
    }

    private void backupPage() {
        LinearLayout export =
                section(
                        R.drawable.ic_upload,
                        getString(R.string.export_data),
                        getString(R.string.export_formats));
        muted(export, getString(R.string.backup_hint));
        export.addView(tonalButton(R.drawable.ic_upload, R.string.export_action, this::pickExport));
        LinearLayout restore =
                section(
                        R.drawable.ic_download,
                        getString(R.string.import_backup),
                        getString(R.string.import_hint));
        muted(restore, getString(R.string.restore_summary));
        restore.addView(
                tonalButton(R.drawable.ic_download, R.string.import_action, this::pickImport));
    }

    private MaterialButton tonalButton(int icon, int label, Runnable action) {
        MaterialButton b = button(this, getString(label), true, action);
        b.setIconResource(icon);
        b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        b.setIconPadding(dp(8));
        b.setMinHeight(dp(56));
        tintAction(b, false);
        return b;
    }

    private void tintAction(MaterialButton b, boolean primary) {
        int ink =
                color(
                        primary
                                ? com.google.android.material.R.attr.colorOnPrimary
                                : com.google.android.material.R.attr.colorOnSecondaryContainer);
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setBackgroundTintList(
                ColorStateList.valueOf(
                        color(
                                primary
                                        ? androidx.appcompat.R.attr.colorPrimary
                                        : com.google.android.material.R.attr
                                                .colorSecondaryContainer)));
        b.setIconTint(ColorStateList.valueOf(ink));
        b.setTextColor(ink);
    }

    private MaterialButton iconAction(int icon, String label, boolean primary, Runnable action) {
        MaterialButton b = button(this, "", true, action);
        b.setContentDescription(label);
        b.setIconResource(icon);
        b.setIconSize(dp(primary ? 28 : 24));
        b.setPadding(0, 0, 0, 0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setIconPadding(0);
        b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        tintAction(b, primary);
        return b;
    }

    private void roundAction(
            LinearLayout actions, int icon, int label, boolean primary, Runnable action) {
        LinearLayout group = column(this);
        group.setGravity(Gravity.CENTER_HORIZONTAL);
        String description = getString(label);
        MaterialButton b = iconAction(icon, description, primary, action);
        if (label == R.string.delete_counter) {
            b.setBackgroundTintList(
                    ColorStateList.valueOf(
                            color(com.google.android.material.R.attr.colorErrorContainer)));
            b.setIconTint(
                    ColorStateList.valueOf(
                            color(com.google.android.material.R.attr.colorOnErrorContainer)));
        }
        if (label == R.string.log_once) b.setId(R.id.main_action);
        group.addView(b, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView caption =
                text(
                        label == R.string.delete_counter ? getString(R.string.delete) : description,
                        12,
                        true);
        caption.setPadding(dp(2), dp(6), dp(2), 0);
        caption.setGravity(Gravity.CENTER);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        group.addView(caption);
        actions.addView(group, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void settingRow(
            LinearLayout parent, String title, String subtitle, Runnable action, boolean divider) {
        LinearLayout line = row();
        line.setPadding(0, dp(14), 0, dp(14));
        line.setMinimumHeight(dp(72));
        LinearLayout labels = column(this);
        labels.addView(text(title, 16, true));
        TextView secondary = text(subtitle, 13, false);
        secondary.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
        secondary.setPadding(0, dp(5), dp(8), 0);
        secondary.setMaxLines(2);
        secondary.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(secondary);
        line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageView arrow = new android.widget.ImageView(this);
        arrow.setImageResource(R.drawable.ic_chevron);
        arrow.setImageTintList(
                ColorStateList.valueOf(
                        color(com.google.android.material.R.attr.colorOnSurfaceVariant)));
        line.addView(arrow, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TypedValue background = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true);
        line.setBackgroundResource(background.resourceId);
        line.setContentDescription(title + getString(R.string.comma) + subtitle);
        line.setFocusable(true);
        line.setClickable(true);
        line.setOnClickListener(v -> action.run());
        parent.addView(line, new LinearLayout.LayoutParams(-1, -2));
        if (divider) {
            View rule = new View(this);
            rule.setBackgroundColor(
                    color(com.google.android.material.R.attr.colorOnSurfaceVariant));
            rule.setAlpha(.12f);
            parent.addView(rule, new LinearLayout.LayoutParams(-1, dp(1)));
        }
    }

    private void record(RecorderStore.Recorder r) {
        if (r == null) return;
        RecorderStore.Entry e;
        try {
            e = store.record(r.id(), "app");
        } catch (RuntimeException error) {
            message(getString(R.string.log_failed));
            android.util.Log.e("QuickRecorder", "Saving record failed", error);
            return;
        }
        // Saving a click and editing its optional note are separate operations.
        lastRecordedId = e.id();
        render();
        RecorderTileService.refresh(this);
        root.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        if (selected != null) success(getString(R.string.logged));
    }

    private void refresh() {
        render();
        RecorderTileService.refresh(this);
    }

    private void deleteEntry(RecorderStore.Entry e) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.delete_question))
                .setMessage(getString(R.string.delete_hint))
                .setNegativeButton(getString(R.string.keep), null)
                .setPositiveButton(
                        getString(R.string.delete),
                        (d, w) -> {
                            store.deleteEntry(e.id());
                            refresh();
                            success(getString(R.string.deleted));
                        })
                .show();
    }

    private BottomSheetDialog sheet(String title, String subtitle) {
        if (editor != null) editor.dismiss();
        editor = new BottomSheetDialog(this);
        LinearLayout form = column(editor.getContext());
        form.setPadding(dp(24), dp(16), dp(24), dp(24));
        View handle = new View(editor.getContext());
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(2));
        shape.setColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
        handle.setBackground(shape);
        handle.setAlpha(.4f);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(32), dp(4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.bottomMargin = dp(12);
        form.addView(handle, handleParams);
        TextView heading = text(editor.getContext(), title, 24, true);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, dp(12), 0, dp(8));
        form.addView(heading);
        TextView caption = text(editor.getContext(), subtitle, 13, false);
        caption.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(0, 0, 0, dp(16));
        form.addView(caption);
        sheetForm = form;
        ScrollView scroller = new ScrollView(editor.getContext());
        scroller.setFillViewport(true);
        scroller.addView(form);
        editor.setContentView(scroller);
        editor.setOnDismissListener(
                d -> {
                    activeEntry = null;
                    activeNote = null;
                    activeName = null;
                    activePurpose = null;
                    activeRecorderId = null;
                    editorKind = null;
                });
        return editor;
    }

    private LinearLayout sheetForm;

    private TextInputEditText input(
            LinearLayout parent, String hint, String value, int limit, boolean multiline, int id) {
        TextInputLayout layout =
                new TextInputLayout(
                        parent.getContext(),
                        null,
                        com.google.android.material.R.attr.textInputStyle);
        layout.setBoxCornerRadii(dp(16), dp(16), dp(16), dp(16));
        layout.setHint(hint);
        layout.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        TextInputEditText edit = new TextInputEditText(layout.getContext());
        edit.setId(id);
        edit.setText(value);
        edit.setFilters(new InputFilter[] {new InputFilter.LengthFilter(limit)});
        edit.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | (multiline
                                ? InputType.TYPE_TEXT_FLAG_MULTI_LINE
                                : InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
        if (multiline) {
            edit.setMinLines(id == R.id.recorder_purpose ? 2 : 3);
            edit.setMaxLines(id == R.id.recorder_purpose ? 4 : 7);
            edit.setGravity(Gravity.TOP | Gravity.START);
        } else {
            edit.setSingleLine(true);
            edit.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        }
        // TextInputLayout requires LinearLayout.LayoutParams. Generic ViewGroup params crash here.
        layout.addView(edit, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(8), 0, dp(8));
        parent.addView(layout, lp);
        return edit;
    }

    private String value(TextInputEditText e) {
        return e.getText() == null ? "" : e.getText().toString();
    }

    private void showSheet(BottomSheetDialog dialog) {
        dialog.setOnShowListener(
                d -> {
                    android.widget.FrameLayout frame =
                            dialog.findViewById(
                                    com.google.android.material.R.id.design_bottom_sheet);
                    if (frame != null) {
                        var behavior =
                                com.google.android.material.bottomsheet.BottomSheetBehavior.from(
                                        frame);
                        behavior.setMaxWidth(dp(640));
                        behavior.setState(
                                com.google.android.material.bottomsheet.BottomSheetBehavior
                                        .STATE_EXPANDED);
                    }
                    if (dialog.getWindow() != null)
                        dialog.getWindow()
                                .setSoftInputMode(
                                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                });
        dialog.show();
    }

    private void styleEditorActions(LinearLayout actions) {
        MaterialButton confirm = (MaterialButton) actions.getChildAt(1);
        confirm.setIconResource(R.drawable.ic_check);
        confirm.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        confirm.setMinHeight(dp(56));
        tintAction(confirm, true);
        MaterialButton dismiss = (MaterialButton) actions.getChildAt(0);
        tintAction(dismiss, false);
        dismiss.setMinHeight(dp(56));
        for (int i = 0; i < 2; i++) {
            MaterialButton b = (MaterialButton) actions.getChildAt(i);
            b.setPaddingRelative(dp(10), dp(6), dp(10), dp(6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i == 1) lp.setMarginStart(dp(10));
            b.setLayoutParams(lp);
        }
    }

    private void editRecorder(RecorderStore.Recorder r) {
        editRecorder(r, r == null ? "" : r.name(), r == null ? "" : r.purpose());
    }

    private void editRecorder(RecorderStore.Recorder r, String draftName, String draftPurpose) {
        BottomSheetDialog dialog =
                sheet(
                        r == null
                                ? getString(R.string.new_counter)
                                : getString(R.string.edit_counter),
                        getString(R.string.counter_intro));
        LinearLayout form = sheetForm;
        TextInputEditText name =
                input(form, getString(R.string.name), draftName, 80, false, R.id.recorder_name);
        TextInputEditText purpose =
                input(
                        form,
                        getString(R.string.purpose),
                        draftPurpose,
                        500,
                        true,
                        R.id.recorder_purpose);
        editorKind = "recorder";
        activeName = name;
        activePurpose = purpose;
        activeRecorderId = r == null ? null : r.id();
        LinearLayout actions = row();
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(10), 0, dp(4));
        actions.addView(
                button(dialog.getContext(), getString(R.string.cancel), false, dialog::dismiss));
        actions.addView(
                button(
                        dialog.getContext(),
                        getString(R.string.save),
                        true,
                        () -> {
                            if (value(name).trim().isEmpty()) {
                                name.setError(getString(R.string.name_required));
                                return;
                            }
                            try {
                                store.saveRecorder(
                                        r == null ? null : r.id(), value(name), value(purpose));
                                dialog.dismiss();
                                refresh();
                            } catch (RuntimeException e) {
                                name.setError(getString(R.string.save_failed));
                            }
                        }));
        styleEditorActions(actions);
        form.addView(actions);
        if (r != null)
            form.addView(
                    button(
                            dialog.getContext(),
                            getString(R.string.delete_counter),
                            false,
                            () -> {
                                dialog.dismiss();
                                confirmDeleteRecorder(r);
                            }));
        showSheet(dialog);
    }

    private void confirmDeleteRecorder(RecorderStore.Recorder recorder) {
        if (recorder == null) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.delete_title, recorder.name()))
                .setMessage(getString(R.string.delete_message, store.stats(recorder.id()).total()))
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(
                        getString(R.string.delete_all),
                        (dialog, which) -> {
                            store.deleteRecorder(recorder.id());
                            selected = null;
                            refresh();
                            success(getString(R.string.counter_deleted));
                        })
                .show();
    }

    private void editNote(RecorderStore.Entry e, String draft) {
        if (isFinishing() || isDestroyed() || store.entry(e.id()) == null) return;
        BottomSheetDialog dialog =
                sheet(
                        getString(R.string.note_title),
                        Instant.ofEpochMilli(e.time())
                                        .atZone(ZoneId.systemDefault())
                                        .format(
                                                DateTimeFormatter.ofPattern(
                                                        getString(R.string.note_date), appLocale()))
                                + getString(R.string.time_saved));
        LinearLayout form = sheetForm;
        editorKind = "note";
        activeEntry = e.id();
        activeNote =
                input(
                        form,
                        getString(R.string.note_placeholder),
                        draft,
                        20000,
                        true,
                        R.id.entry_note);
        TextInputEditText note = activeNote;
        LinearLayout actions = row();
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(10), 0, dp(4));
        actions.addView(
                button(dialog.getContext(), getString(R.string.later), false, dialog::dismiss));
        actions.addView(
                button(
                        dialog.getContext(),
                        getString(R.string.save_note),
                        true,
                        () -> {
                            try {
                                store.note(e.id(), value(note));
                                dialog.dismiss();
                                render();
                                success(getString(R.string.note_saved));
                            } catch (RuntimeException error) {
                                note.setError(getString(R.string.save_failed));
                            }
                        }));
        styleEditorActions(actions);
        form.addView(actions);
        showSheet(dialog);
    }

    private void tiles() {
        String[] labels = new String[3];
        for (int i = 1; i <= 3; i++) {
            RecorderStore.Recorder r = store.bound(i);
            labels[i - 1] =
                    getString(R.string.button_prefix)
                            + i
                            + " · "
                            + (r == null ? getString(R.string.not_set) : r.name());
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.tiles))
                .setItems(labels, (d, w) -> chooseTile(w + 1))
                .setPositiveButton(
                        getString(R.string.instructions),
                        (d, w) ->
                                new MaterialAlertDialogBuilder(this)
                                        .setTitle(getString(R.string.tap_now))
                                        .setMessage(getString(R.string.guide))
                                        .setPositiveButton(getString(R.string.got_it), null)
                                        .show())
                .setNegativeButton(getString(R.string.close), null)
                .show();
    }

    private void chooseTile(int slot) {
        List<RecorderStore.Recorder> rs = store.recorders();
        if (rs.isEmpty()) {
            message(getString(R.string.create_first));
            return;
        }
        String[] labels = new String[rs.size() + 1];
        for (int i = 0; i < rs.size(); i++) labels[i] = rs.get(i).name();
        labels[rs.size()] = getString(R.string.unlink);
        RecorderStore.Recorder current = store.bound(slot);
        int checked = rs.size();
        for (int i = 0; i < rs.size(); i++)
            if (current != null && rs.get(i).id().equals(current.id())) checked = i;
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.choose_tile, slot))
                .setSingleChoiceItems(
                        labels,
                        checked,
                        (d, w) -> {
                            d.dismiss();
                            store.bind(slot, w == rs.size() ? null : rs.get(w).id());
                            refresh();
                            if (w == rs.size()) {
                                message(getString(R.string.unlinked_hint));
                                return;
                            }
                            StatusBarManager manager = getSystemService(StatusBarManager.class);
                            if (manager == null) {
                                message(getString(R.string.manual));
                                return;
                            }
                            try {
                                manager.requestAddTileService(
                                        new ComponentName(this, RecorderTileService.type(slot)),
                                        rs.get(w).name(),
                                        Icon.createWithResource(this, R.drawable.ic_record),
                                        getMainExecutor(),
                                        result -> {
                                            if (result
                                                            == StatusBarManager
                                                                    .TILE_ADD_REQUEST_RESULT_TILE_ADDED
                                                    || result
                                                            == StatusBarManager
                                                                    .TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                                                message(getString(R.string.linked));
                                            else message(getString(R.string.manual_tile, slot));
                                        });
                            } catch (RuntimeException e) {
                                message(getString(R.string.manual_saved));
                            }
                        })
                .setNegativeButton(getString(R.string.cancel), null)
                .show();
    }

    @SuppressWarnings("deprecation")
    private void pickImport() {
        if (transferring) {
            message(getString(R.string.busy));
            return;
        }
        Intent intent =
                new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, IMPORT);
        } catch (RuntimeException e) {
            message(getString(R.string.no_picker));
        }
    }

    private void pickExport() {
        if (transferring) {
            message(getString(R.string.busy));
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.export_all))
                .setItems(
                        new String[] {getString(R.string.json), getString(R.string.markdown)},
                        (d, w) -> createExport(w == 0 ? EXPORT_JSON : EXPORT_MD))
                .setNegativeButton(getString(R.string.cancel), null)
                .show();
    }

    @SuppressWarnings("deprecation")
    private void createExport(int code) {
        String suffix = code == EXPORT_JSON ? "json" : "md";
        Intent intent =
                new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(code == EXPORT_JSON ? "application/json" : "text/markdown")
                        .putExtra(
                                Intent.EXTRA_TITLE,
                                "quick-recorder-"
                                        + java.time.LocalDateTime.now()
                                                .format(
                                                        DateTimeFormatter.ofPattern(
                                                                "uuuuMMdd-HHmmss"))
                                        + "."
                                        + suffix);
        try {
            startActivityForResult(intent, code);
        } catch (RuntimeException e) {
            message(getString(R.string.no_picker));
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request != IMPORT && request != EXPORT_JSON && request != EXPORT_MD) return;
        transferring = true;
        message(getString(R.string.processing));
        IO.execute(
                () -> {
                    try {
                        if (request == IMPORT) {
                            String json;
                            try (InputStream input = getContentResolver().openInputStream(uri)) {
                                if (input == null)
                                    throw new IllegalArgumentException(
                                            getString(R.string.open_failed));
                                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                                byte[] buf = new byte[8192];
                                int n;
                                while ((n = input.read(buf)) != -1) {
                                    if (bytes.size() + n > 32 * 1024 * 1024)
                                        throw new IllegalArgumentException(
                                                getString(R.string.too_large));
                                    bytes.write(buf, 0, n);
                                }
                                json = bytes.toString(StandardCharsets.UTF_8.name());
                            }
                            JSONObject backup =
                                    new JSONObject(
                                            json.startsWith("\uFEFF") ? json.substring(1) : json);
                            BackupCodec.validate(this, backup);
                            runOnUiThread(
                                    () -> {
                                        transferring = false;
                                        if (isDestroyed() || isFinishing()) return;
                                        try {
                                            new MaterialAlertDialogBuilder(this)
                                                    .setTitle(getString(R.string.merge))
                                                    .setMessage(
                                                            getString(
                                                                    R.string.merge_message,
                                                                    backup.getJSONArray("recorders")
                                                                            .length(),
                                                                    backup.getJSONArray("entries")
                                                                            .length()))
                                                    .setNegativeButton(
                                                            getString(R.string.cancel), null)
                                                    .setPositiveButton(
                                                            getString(R.string.import_action),
                                                            (d, w) -> merge(backup))
                                                    .show();
                                        } catch (Exception e) {
                                            message(
                                                    getString(R.string.import_failed)
                                                            + e.getMessage());
                                        }
                                    });
                        } else {
                            JSONObject backup = store.backup();
                            String output =
                                    request == EXPORT_JSON
                                            ? backup.toString(2) + "\n"
                                            : BackupCodec.markdown(this, backup);
                            try (OutputStream stream =
                                    getContentResolver().openOutputStream(uri, "wt")) {
                                if (stream == null)
                                    throw new IllegalArgumentException(
                                            getString(R.string.write_failed));
                                stream.write(output.getBytes(StandardCharsets.UTF_8));
                            }
                            runOnUiThread(
                                    () -> {
                                        transferring = false;
                                        success(getString(R.string.exported));
                                    });
                        }
                    } catch (Exception e) {
                        runOnUiThread(
                                () -> {
                                    transferring = false;
                                    message(
                                            (request == IMPORT
                                                            ? getString(R.string.unchanged)
                                                            : getString(R.string.export_failed))
                                                    + e.getMessage());
                                });
                    }
                });
    }

    private void merge(JSONObject backup) {
        transferring = true;
        IO.execute(
                () -> {
                    try {
                        int[] count = store.importBackup(backup);
                        runOnUiThread(
                                () -> {
                                    transferring = false;
                                    if (!isDestroyed()) {
                                        refresh();
                                        success(getString(R.string.added, count[0], count[1]));
                                    }
                                });
                    } catch (Exception e) {
                        runOnUiThread(
                                () -> {
                                    transferring = false;
                                    message(getString(R.string.rolled_back) + e.getMessage());
                                });
                    }
                });
    }
}
