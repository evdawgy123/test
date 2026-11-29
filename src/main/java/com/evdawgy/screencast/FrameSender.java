package com.evdawgy.screencast;

import org.bukkit.entity.Player;

import java.util.*;

/**
 * Pushes frames to nearby players on its own thread, at the video's real frame rate (can go above 20 fps).
 * Only the part of each map tile that changed is sent.
 */
final class FrameSender implements Runnable {
    private static final int S = TileRenderer.SIZE;
    private final Screen screen;
    private final Playback pb;
    private final int[] mapIds;
    private final int width, height;
    private byte[] last;
    private final Set<UUID> primed = new HashSet<>();
    volatile List<Player> viewers = List.of();
    volatile byte[] latest;

    FrameSender(Screen screen, Playback pb) {
        this.screen = screen;
        this.pb = pb;
        this.width = screen.width;
        this.height = screen.height;
        this.mapIds = screen.mapIds.stream().mapToInt(Integer::intValue).toArray();
    }

    @Override
    public void run() {
        long frameMs = Math.max(5, 1000L / pb.fps / 2);
        while (!pb.isStopped() && !pb.finished) {
            byte[] f = pb.poll();
            if (f != null) push(f);
            try {
                Thread.sleep(frameMs);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void push(byte[] f) {
        int fw = width * S;
        List<Player> who = viewers;
        Set<UUID> now = new HashSet<>();
        for (Player p : who) now.add(p.getUniqueId());
        primed.retainAll(now);
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int idx = row * width + col;
                if (idx >= mapIds.length) continue;
                // changed rectangle inside this tile
                int minX = S, minY = S, maxX = -1, maxY = -1;
                for (int y = 0; y < S; y++) {
                    int base = (row * S + y) * fw + col * S;
                    for (int x = 0; x < S; x++) {
                        if (last == null || f[base + x] != last[base + x]) {
                            if (x < minX) minX = x;
                            if (x > maxX) maxX = x;
                            if (y < minY) minY = y;
                            if (y > maxY) maxY = y;
                        }
                    }
                }
                byte[] full = null, part = null;
                for (Player p : who) {
                    boolean fresh = !primed.contains(p.getUniqueId());
                    if (fresh) {
                        if (full == null) full = rect(f, fw, col * S, row * S, 0, 0, S, S);
                        MapPackets.send(p, mapIds[idx], 0, 0, S, S, full);
                    } else if (maxX >= 0) {
                        int w = maxX - minX + 1, h = maxY - minY + 1;
                        if (part == null) part = rect(f, fw, col * S, row * S, minX, minY, w, h);
                        MapPackets.send(p, mapIds[idx], minX, minY, w, h, part);
                    }
                }
            }
        }
        primed.addAll(now);
        last = f;
        latest = f;
    }

    private static byte[] rect(byte[] f, int fw, int ox, int oy, int x0, int y0, int w, int h) {
        byte[] out = new byte[w * h];
        for (int y = 0; y < h; y++) System.arraycopy(f, (oy + y0 + y) * fw + ox + x0, out, y * w, w);
        return out;
    }

    Screen screen() {
        return screen;
    }
}
