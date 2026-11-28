package com.evdawgy.screencast;

import org.bukkit.entity.Player;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

/** Draws one 128x128 tile of a screen. Only pixels that changed are written, so only they are sent. */
@SuppressWarnings("deprecation")
final class TileRenderer extends MapRenderer {
    static final int SIZE = 128;

    final byte[] pixels = new byte[SIZE * SIZE];
    private final byte[] shown = new byte[SIZE * SIZE];
    private boolean dirty = true;
    private boolean firstDraw = true;

    TileRenderer() {
        super(false); // same picture for every player
    }

    /** Copies this tile's region out of a full screen frame. */
    void update(byte[] frame, int frameWidth, int tileX, int tileY) {
        int ox = tileX * SIZE, oy = tileY * SIZE;
        for (int y = 0; y < SIZE; y++) {
            System.arraycopy(frame, (oy + y) * frameWidth + ox, pixels, y * SIZE, SIZE);
        }
        dirty = true;
    }

    void clear() {
        java.util.Arrays.fill(pixels, (byte) 0);
        dirty = true;
    }

    @Override
    public void render(MapView map, MapCanvas canvas, Player player) {
        if (!dirty) return;
        for (int i = 0; i < pixels.length; i++) {
            if (firstDraw || pixels[i] != shown[i]) {
                canvas.setPixel(i % SIZE, i / SIZE, pixels[i]);
                shown[i] = pixels[i];
            }
        }
        firstDraw = false;
        dirty = false;
    }
}
