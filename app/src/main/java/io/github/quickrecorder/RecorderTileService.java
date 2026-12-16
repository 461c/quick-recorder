package io.github.quickrecorder;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

public abstract class RecorderTileService extends TileService {
    protected abstract int slot();

    public static final class First extends RecorderTileService {
        @Override
        protected int slot() {
            return 1;
        }
    }

    public static final class Second extends RecorderTileService {
        @Override
        protected int slot() {
            return 2;
        }
    }

    public static final class Third extends RecorderTileService {
        @Override
        protected int slot() {
            return 3;
        }
    }

    public static Class<?> type(int slot) {
        return slot == 1 ? First.class : slot == 2 ? Second.class : Third.class;
    }

    public static void refresh(Context context) {
        // Some OEMs reject listening requests for tiles that have not been added yet.
        // A SystemUI refresh must never interrupt an already-persisted app recording.
        for (int i = 1; i <= 3; i++) {
            try {
                requestListeningState(context, new ComponentName(context, type(i)));
            } catch (SecurityException | IllegalArgumentException | IllegalStateException e) {
                android.util.Log.w("QuickRecorder", "SystemUI declined tile refresh", e);
            }
        }
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        update();
    }

    private void update() {
        Tile tile = getQsTile();
        if (tile == null) return;
        RecorderStore store = RecorderStore.get(this);
        RecorderStore.Recorder r = store.bound(slot());
        tile.setLabel(r == null ? getString(R.string.tile_name) + slot() : r.name());
        tile.setSubtitle(
                r == null
                        ? getString(R.string.tap_setup)
                        : getString(R.string.tile_count, store.stats(r.id()).today()));
        tile.setContentDescription(
                r == null
                        ? getString(R.string.tile_setup)
                        : getString(R.string.log_prefix) + r.name());
        // An unconfigured tile remains clickable so it can open configuration.
        tile.setState(r == null ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        tile.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        // Each user click is one event; do not debounce or lose legitimate rapid clicks.
        if (isLocked()) unlockAndRun(this::record);
        else record();
    }

    // Android 13 has no PendingIntent overload; the legacy call is only reached on API 33.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private void record() {
        RecorderStore store = RecorderStore.get(this);
        RecorderStore.Recorder r = store.bound(slot());
        if (r == null) {
            Intent intent =
                    new Intent(this, MainActivity.class)
                            .addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            .putExtra("configureTile", slot());
            PendingIntent pending =
                    PendingIntent.getActivity(
                            this,
                            slot(),
                            intent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(pending);
            else startActivityAndCollapse(intent);
            return;
        }
        try {
            store.record(r.id(), "tile");
            update();
            Toast.makeText(this, r.name() + getString(R.string.tile_success), Toast.LENGTH_SHORT)
                    .show();
        } catch (RuntimeException e) {
            Toast.makeText(this, getString(R.string.tile_error), Toast.LENGTH_LONG).show();
        }
    }
}
