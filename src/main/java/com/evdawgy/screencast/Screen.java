package com.evdawgy.screencast;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.GlowItemFrame;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A wall of glow item frames, each holding a map that shows one 128x128 tile of the video.
 * Tile (0,0) is the top-left block; columns go right and rows go down as seen by someone facing the screen.
 */
@SuppressWarnings("deprecation")
final class Screen {
    final String name;
    final World world;
    final int ox, oy, oz;
    final BlockFace facing;
    int width, height;
    final List<Integer> mapIds = new ArrayList<>();
    final List<UUID> frameIds = new ArrayList<>();
    TileRenderer[] tiles = new TileRenderer[0];
    Playback playback;

    Screen(String name, World world, int ox, int oy, int oz, BlockFace facing, int width, int height) {
        this.name = name;
        this.world = world;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        this.facing = facing;
        this.width = width;
        this.height = height;
    }

    /** Direction that "right" is for a viewer looking at the screen. */
    Vector right() {
        Vector view = facing.getDirection().multiply(-1); // viewer looks opposite to the way the frames face
        return new Vector(-view.getZ(), 0, view.getX());
    }

    Location center() {
        Vector r = right();
        double cx = ox + 0.5 + r.getX() * (width - 1) / 2.0;
        double cz = oz + 0.5 + r.getZ() * (width - 1) / 2.0;
        double cy = oy + 0.5 - (height - 1) / 2.0;
        return new Location(world, cx, cy, cz);
    }

    int pixelWidth() {
        return width * TileRenderer.SIZE;
    }

    int pixelHeight() {
        return height * TileRenderer.SIZE;
    }

    /** Places frames and maps. Returns an error message, or null on success. */
    String build() {
        Vector r = right();
        tiles = new TileRenderer[width * height];
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int x = ox + r.getBlockX() * col;
                int z = oz + r.getBlockZ() * col;
                int y = oy - row;
                Location loc = new Location(world, x + 0.5, y + 0.5, z + 0.5);
                if (!loc.getBlock().isPassable()) {
                    destroy();
                    return "A block is in the way at " + x + " " + y + " " + z + ".";
                }
                if (!loc.getBlock().getRelative(facing.getOppositeFace()).getType().isSolid()) {
                    destroy();
                    return "The wall is missing a block behind " + x + " " + y + " " + z + ".";
                }
                MapView view = Bukkit.createMap(world);
                TileRenderer tile = new TileRenderer();
                attach(view, tile);
                tiles[row * width + col] = tile;
                mapIds.add(view.getId());

                ItemStack map = new ItemStack(Material.FILLED_MAP);
                MapMeta meta = (MapMeta) map.getItemMeta();
                meta.setMapView(view);
                map.setItemMeta(meta);

                GlowItemFrame frame = world.spawn(loc, GlowItemFrame.class, f -> {
                    f.setFacingDirection(facing, true);
                    f.setItem(map, false);
                    f.setVisible(false);
                    f.setFixed(true);
                    f.setInvulnerable(true);
                    f.setPersistent(true);
                });
                frameIds.add(frame.getUniqueId());
            }
        }
        return null;
    }

    /** Reconnects renderers to existing maps after a restart. */
    void reattach() {
        tiles = new TileRenderer[mapIds.size()];
        for (int i = 0; i < mapIds.size(); i++) {
            TileRenderer tile = new TileRenderer();
            tiles[i] = tile;
            MapView view = Bukkit.getMap(mapIds.get(i));
            if (view != null) attach(view, tile);
        }
    }

    private static void attach(MapView view, TileRenderer tile) {
        new ArrayList<>(view.getRenderers()).forEach(view::removeRenderer);
        view.setScale(MapView.Scale.CLOSEST);
        view.setTrackingPosition(false);
        view.setUnlimitedTracking(false);
        view.addRenderer(tile);
    }

    void showFrame(byte[] frame) {
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                TileRenderer t = tiles[row * width + col];
                if (t != null) t.update(frame, pixelWidth(), col, row);
            }
        }
    }

    void clear() {
        for (TileRenderer t : tiles) if (t != null) t.clear();
    }

    void destroy() {
        for (UUID id : frameIds) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        frameIds.clear();
        mapIds.clear();
        tiles = new TileRenderer[0];
    }

    void save(ConfigurationSection s) {
        s.set("world", world.getName());
        s.set("x", ox);
        s.set("y", oy);
        s.set("z", oz);
        s.set("facing", facing.name());
        s.set("width", width);
        s.set("height", height);
        s.set("maps", mapIds);
        s.set("frames", frameIds.stream().map(UUID::toString).toList());
    }

    static Screen load(String name, ConfigurationSection s) {
        World world = Bukkit.getWorld(s.getString("world", "world"));
        if (world == null) return null;
        Screen screen = new Screen(name, world, s.getInt("x"), s.getInt("y"), s.getInt("z"),
                BlockFace.valueOf(s.getString("facing", "NORTH")), s.getInt("width"), s.getInt("height"));
        screen.mapIds.addAll(s.getIntegerList("maps"));
        for (String id : s.getStringList("frames")) screen.frameIds.add(UUID.fromString(id));
        screen.reattach();
        return screen;
    }
}
