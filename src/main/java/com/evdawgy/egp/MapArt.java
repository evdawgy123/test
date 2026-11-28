package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.*;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * /mapart <image link> <width> <height>: turns a picture into a wall of maps.
 * Costs width x height empty maps. Pixels are saved so the art survives restarts.
 */
@SuppressWarnings("deprecation")
final class MapArt {
    private final EGPPlugin plugin;
    private final File dir;
    private static volatile byte[] lut;

    MapArt(EGPPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "mapart");
        dir.mkdirs();
    }

    // ------------------------------------------------------------------ rendering

    private static final class ArtRenderer extends MapRenderer {
        private final byte[] pixels;
        private boolean drawn;

        ArtRenderer(byte[] pixels) {
            super(false);
            this.pixels = pixels;
        }

        @Override
        public void render(MapView map, MapCanvas canvas, Player player) {
            if (drawn) return;
            for (int i = 0; i < 128 * 128; i++) canvas.setPixel(i % 128, i / 128, pixels[i]);
            drawn = true;
        }
    }

    private static void attach(MapView view, byte[] pixels) {
        new ArrayList<>(view.getRenderers()).forEach(view::removeRenderer);
        view.setScale(MapView.Scale.CLOSEST);
        view.setTrackingPosition(false);
        view.setUnlimitedTracking(false);
        view.setLocked(true);
        view.addRenderer(new ArtRenderer(pixels));
    }

    /** Reattach every saved picture after a restart. */
    void loadAll() {
        File[] files = dir.listFiles((d, n) -> n.endsWith(".map"));
        if (files == null) return;
        for (File f : files) {
            try {
                int id = Integer.parseInt(f.getName().replace(".map", ""));
                MapView view = Bukkit.getMap(id);
                byte[] px = Files.readAllBytes(f.toPath());
                if (view != null && px.length == 128 * 128) attach(view, px);
            } catch (Exception e) {
                plugin.getLogger().warning("Couldn't load map art " + f.getName() + ": " + e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ command

    void command(Player p, String[] args) {
        if (args.length < 3) {
            EGPPlugin.msg(p, "Usage: /mapart <image link> <width> <height>   e.g. /mapart https://i.imgur.com/abc.png 3 2", NamedTextColor.YELLOW);
            EGPPlugin.msg(p, "Uses width x height empty maps. PNG or JPG links work best.", NamedTextColor.GRAY);
            return;
        }
        int w, h;
        try {
            w = Integer.parseInt(args[1]);
            h = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            EGPPlugin.msg(p, "Width and height must be numbers.", NamedTextColor.RED);
            return;
        }
        int maxW = plugin.getConfig().getInt("mapart.max-width", 8), maxH = plugin.getConfig().getInt("mapart.max-height", 8);
        if (w < 1 || h < 1 || w > maxW || h > maxH) {
            EGPPlugin.msg(p, "Size must be 1-" + maxW + " wide and 1-" + maxH + " tall.", NamedTextColor.RED);
            return;
        }
        int cost = w * h;
        boolean free = p.getGameMode() == GameMode.CREATIVE;
        if (!free && !p.getInventory().containsAtLeast(new ItemStack(Material.MAP), cost)) {
            EGPPlugin.msg(p, "You need " + cost + " empty maps for a " + w + "x" + h + " picture.", NamedTextColor.RED);
            return;
        }
        String url = args[0];
        boolean dither = plugin.getConfig().getBoolean("mapart.dithering", true);
        long maxBytes = plugin.getConfig().getLong("mapart.max-download-mb", 20) << 20;
        EGPPlugin.msg(p, "Painting your picture...", NamedTextColor.GRAY);

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                BufferedImage img = download(url, maxBytes);
                byte[][] tiles = convert(img, w, h, dither);
                Bukkit.getScheduler().runTask(plugin, () -> finish(p, tiles, w, h, cost, free));
            } catch (Exception e) {
                Bukkit.getScheduler().runTask(plugin, () ->
                        EGPPlugin.msg(p, "Couldn't make map art: " + e.getMessage(), NamedTextColor.RED));
            }
        });
    }

    private void finish(Player p, byte[][] tiles, int w, int h, int cost, boolean free) {
        if (!p.isOnline()) return;
        if (!free) {
            if (!p.getInventory().containsAtLeast(new ItemStack(Material.MAP), cost)) {
                EGPPlugin.msg(p, "You no longer have " + cost + " empty maps.", NamedTextColor.RED);
                return;
            }
            p.getInventory().removeItem(new ItemStack(Material.MAP, cost));
        }
        List<ItemStack> out = new ArrayList<>();
        for (int row = 0; row < h; row++) {
            for (int col = 0; col < w; col++) {
                byte[] px = tiles[row * w + col];
                MapView view = Bukkit.createMap(p.getWorld());
                attach(view, px);
                try {
                    Files.write(new File(dir, view.getId() + ".map").toPath(), px);
                } catch (IOException e) {
                    plugin.getLogger().warning("Couldn't save map art: " + e.getMessage());
                }
                ItemStack map = new ItemStack(Material.FILLED_MAP);
                MapMeta meta = (MapMeta) map.getItemMeta();
                meta.setMapView(view);
                meta.displayName(Component.text("Map Art " + (col + 1) + "," + (row + 1) + " of " + w + "x" + h, NamedTextColor.GOLD)
                        .decoration(TextDecoration.ITALIC, false));
                meta.lore(List.of(Component.text("Column " + (col + 1) + " from the left, row " + (row + 1) + " from the top",
                        NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
                map.setItemMeta(meta);
                out.add(map);
            }
        }
        for (ItemStack it : out) {
            for (ItemStack left : p.getInventory().addItem(it).values()) p.getWorld().dropItem(p.getLocation(), left);
        }
        EGPPlugin.msg(p, "Done! " + out.size() + " maps added. Put them in item frames: column 1 on the left, row 1 at the top.",
                NamedTextColor.GREEN);
    }

    // ------------------------------------------------------------------ image work (async)

    private static BufferedImage download(String url, long maxBytes) throws Exception {
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(Duration.ofSeconds(15)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "Mozilla/5.0 EGP-MapArt").GET().build();
        HttpResponse<InputStream> res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() / 100 != 2) throw new IOException("download failed (HTTP " + res.statusCode() + ")");
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (InputStream in = res.body()) {
            byte[] b = new byte[1 << 15];
            int n;
            while ((n = in.read(b)) > 0) {
                buf.write(b, 0, n);
                if (buf.size() > maxBytes) throw new IOException("image is too big");
            }
        }
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(buf.toByteArray()));
        if (img == null) throw new IOException("that link isn't a PNG/JPG/GIF image (use a direct image link)");
        return img;
    }

    private static byte[][] convert(BufferedImage src, int w, int h, boolean dither) {
        initLut();
        int W = w * 128, H = h * 128;
        // Fill the whole frame (crop the overflow) so there are no empty bars.
        BufferedImage canvas = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        double scale = Math.max((double) W / src.getWidth(), (double) H / src.getHeight());
        int sw = (int) Math.round(src.getWidth() * scale), sh = (int) Math.round(src.getHeight() * scale);
        Graphics2D g = canvas.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, (W - sw) / 2, (H - sh) / 2, sw, sh, null);
        g.dispose();

        int[] rgb = canvas.getRGB(0, 0, W, H, null, 0, W);
        byte[] all = new byte[W * H];
        if (dither) {
            // Floyd-Steinberg error diffusion
            float[] er = new float[W * H], eg = new float[W * H], eb = new float[W * H];
            for (int i = 0; i < rgb.length; i++) {
                er[i] = (rgb[i] >> 16) & 255;
                eg[i] = (rgb[i] >> 8) & 255;
                eb[i] = rgb[i] & 255;
            }
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    int i = y * W + x;
                    int r = clamp(Math.round(er[i])), gg = clamp(Math.round(eg[i])), b = clamp(Math.round(eb[i]));
                    byte c = match(r, gg, b);
                    all[i] = c;
                    Color pc = MapPalette.getColor(c);
                    float dr = r - pc.getRed(), dg = gg - pc.getGreen(), db = b - pc.getBlue();
                    spread(er, eg, eb, W, H, x + 1, y, dr, dg, db, 7 / 16f);
                    spread(er, eg, eb, W, H, x - 1, y + 1, dr, dg, db, 3 / 16f);
                    spread(er, eg, eb, W, H, x, y + 1, dr, dg, db, 5 / 16f);
                    spread(er, eg, eb, W, H, x + 1, y + 1, dr, dg, db, 1 / 16f);
                }
            }
        } else {
            for (int i = 0; i < rgb.length; i++) all[i] = match((rgb[i] >> 16) & 255, (rgb[i] >> 8) & 255, rgb[i] & 255);
        }

        byte[][] tiles = new byte[w * h][];
        for (int row = 0; row < h; row++) {
            for (int col = 0; col < w; col++) {
                byte[] t = new byte[128 * 128];
                for (int y = 0; y < 128; y++) System.arraycopy(all, (row * 128 + y) * W + col * 128, t, y * 128, 128);
                tiles[row * w + col] = t;
            }
        }
        return tiles;
    }

    private static void spread(float[] r, float[] g, float[] b, int W, int H, int x, int y, float dr, float dg, float db, float f) {
        if (x < 0 || x >= W || y >= H) return;
        int i = y * W + x;
        r[i] += dr * f;
        g[i] += dg * f;
        b[i] += db * f;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    private static synchronized void initLut() {
        if (lut != null) return;
        byte[] t = new byte[32 * 32 * 32];
        for (int r = 0; r < 32; r++)
            for (int g = 0; g < 32; g++)
                for (int b = 0; b < 32; b++)
                    t[(r << 10) | (g << 5) | b] = MapPalette.matchColor(r * 8 + 4, g * 8 + 4, b * 8 + 4);
        lut = t;
    }

    private static byte match(int r, int g, int b) {
        return lut[((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3)];
    }
}
