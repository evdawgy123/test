package com.evdawgy.screencast;

import org.bukkit.map.MapPalette;

/** Fast RGB -> map colour lookup (32 levels per channel), built once from Minecraft's own palette. */
@SuppressWarnings("deprecation")
final class Palette {
    private static volatile byte[] lut;

    private static final int[][] BAYER = {
            {0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};

    private Palette() {}

    static void init() {
        if (lut != null) return;
        byte[] table = new byte[32 * 32 * 32];
        for (int r = 0; r < 32; r++) {
            for (int g = 0; g < 32; g++) {
                for (int b = 0; b < 32; b++) {
                    table[(r << 10) | (g << 5) | b] = MapPalette.matchColor(r * 8 + 4, g * 8 + 4, b * 8 + 4);
                }
            }
        }
        lut = table;
    }

    static byte match(int r, int g, int b) {
        return lut[((clamp(r) >> 3) << 10) | ((clamp(g) >> 3) << 5) | (clamp(b) >> 3)];
    }

    /** Converts an ARGB pixel array to map colours, optionally with ordered dithering. */
    static byte[] convert(int[] argb, int width, int height, boolean dither) {
        byte[] out = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                int p = argb[i];
                int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
                if (dither) {
                    int d = (BAYER[y & 3][x & 3] - 8) * 3;
                    r += d;
                    g += d;
                    b += d;
                }
                out[i] = match(r, g, b);
            }
        }
        return out;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
