package com.evdawgy.egp.themepark;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.*;

/** One roller coaster: its station, planned track, built visuals and train. */
final class Coaster {
    final String id;
    final UUID owner;
    final Set<UUID> trusted = new HashSet<>();
    String name;
    final World world;
    final int sx, sy, sz;
    final BlockFace facing;
    final List<Vector> points = new ArrayList<>();
    int trackUsed;
    int cars;
    int gen;
    final List<UUID> visualIds = new ArrayList<>();
    /** Lift/boost/brake sections: {start, end, type} with type 1 = lift, 2 = booster, 3 = brake. */
    final List<double[]> zones = new ArrayList<>();
    /** Tickets per ride (0 = free). */
    int price;
    final LinkedHashSet<UUID> queue = new LinkedHashSet<>();
    boolean lastPowered;

    Spline spline;
    Train train;

    Coaster(String id, UUID owner, String name, World world, int sx, int sy, int sz, BlockFace facing) {
        this.id = id;
        this.owner = owner;
        this.name = name;
        this.world = world;
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        this.facing = facing;
    }

    boolean canEdit(Player p) {
        return p.getUniqueId().equals(owner) || trusted.contains(p.getUniqueId()) || p.hasPermission("themepark.admin");
    }

    Vector stationPoint() {
        return new Vector(sx + 0.5, sy + 0.1, sz + 0.5);
    }

    Vector forward() {
        return facing.getDirection().setY(0).normalize();
    }

    int zoneAt(double s) {
        for (double[] z : zones) if (s >= z[0] && s <= z[1]) return (int) z[2];
        return 0;
    }

    Location stationLocation() {
        return stationPoint().toLocation(world);
    }

    /** Station, a straight run out, the player's points, then a straight run back into the station. */
    List<Vector> fullPoints(List<Vector> userPoints) {
        Vector s = stationPoint(), f = forward();
        List<Vector> list = new ArrayList<>();
        list.add(s.clone());
        list.add(s.clone().add(f.clone().multiply(4)));
        for (Vector p : userPoints) list.add(p.clone());
        list.add(s.clone().subtract(f.clone().multiply(4)));
        return list;
    }

    void rebuildSpline() {
        spline = points.isEmpty() ? null : Spline.closed(fullPoints(points));
    }

    // ------------------------------------------------------------------ visuals

    void tag(ThemePark plugin, Entity e) {
        PersistentDataContainer pdc = e.getPersistentDataContainer();
        pdc.set(plugin.coasterKey, PersistentDataType.STRING, id);
        pdc.set(plugin.genKey, PersistentDataType.INTEGER, gen);
    }

    void removeVisuals() {
        for (UUID u : visualIds) {
            Entity e = Bukkit.getEntity(u);
            if (e != null) e.remove();
        }
        visualIds.clear();
    }

    /** (Re)builds the station and track. Old pieces in unloaded chunks are cleaned up when they load. */
    void buildVisuals(ThemePark plugin) {
        removeVisuals();
        gen++;
        Location st = stationLocation();
        Vector f = forward();
        float yaw = (float) Math.atan2(f.getX(), f.getZ());

        // Station platform (3 long) and sign
        BlockData slab = Material.SMOOTH_STONE_SLAB.createBlockData();
        add(plugin, world.spawn(st.clone().add(0, -0.1, 0), BlockDisplay.class, d -> {
            d.setBlock(slab);
            d.setTransformationMatrix(new Matrix4f().rotateY(yaw).translate(-1.5f, -0.5f, -2.5f).scale(3f, 1f, 5f));
        }));
        add(plugin, world.spawn(st.clone().add(f.clone().multiply(-0.5)).add(new Vector(0, 2.4, 0)), TextDisplay.class, t -> {
            t.text(Component.text(name, NamedTextColor.GOLD).append(Component.newline())
                    .append(Component.text("Right-click: board / launch", NamedTextColor.GRAY)));
            t.setBillboard(Display.Billboard.CENTER);
        }));
        add(plugin, world.spawn(st.clone().add(0, 0, 0), Interaction.class, i -> {
            i.setInteractionWidth(2.6f);
            i.setInteractionHeight(1.6f);
            i.setResponsive(true);
        }));

        if (spline == null) return;

        // Track: a rail and a steel beam for every block of length, plus support pillars.
        BlockData rail = Material.RAIL.createBlockData();
        BlockData liftRail = Material.DETECTOR_RAIL.createBlockData();
        BlockData boostRail = Material.POWERED_RAIL.createBlockData();
        if (boostRail instanceof org.bukkit.block.data.Powerable pw) pw.setPowered(true);
        BlockData brakeRail = Material.ACTIVATOR_RAIL.createBlockData();
        BlockData chain = Material.BLACK_CONCRETE.createBlockData();
        BlockData beam = Material.IRON_BLOCK.createBlockData();
        BlockData pillar = Material.DARK_OAK_FENCE.createBlockData();
        double len = spline.length;
        int pieces = (int) Math.floor(len);
        for (int i = 0; i < pieces; i++) {
            double s = i + 0.5;
            Vector pos = spline.pos(s);
            Quaternionf q = orientation(spline.tangent(s));
            Location loc = pos.toLocation(world);
            float stretch = (float) (len / pieces); // pieces meet exactly
            int zone = zoneAt(s);
            BlockData railHere = switch (zone) {
                case 1 -> liftRail;
                case 2 -> boostRail;
                case 3 -> brakeRail;
                default -> rail;
            };
            BlockData beamHere = zone == 1 ? chain : beam;
            add(plugin, world.spawn(loc, BlockDisplay.class, d -> {
                d.setBlock(railHere);
                d.setTransformationMatrix(new Matrix4f().rotate(q).translate(-0.5f, -0.02f, -0.5f * stretch).scale(1f, 1f, stretch));
            }));
            add(plugin, world.spawn(loc, BlockDisplay.class, d -> {
                d.setBlock(beamHere);
                d.setTransformationMatrix(new Matrix4f().rotate(q).translate(-0.12f, -0.2f, -0.5f * stretch).scale(0.24f, 0.17f, stretch));
            }));
            if (i % 6 == 3) {
                double ground = groundBelow(pos);
                float h = (float) (pos.getY() - 0.2 - ground);
                if (h > 0.6f && h < 64f) {
                    add(plugin, world.spawn(loc, BlockDisplay.class, d -> {
                        d.setBlock(pillar);
                        d.setTransformationMatrix(new Matrix4f().translate(-0.5f, -0.2f - h, -0.5f).scale(1f, h, 1f));
                    }));
                }
            }
        }
    }

    private void add(ThemePark plugin, Entity e) {
        e.setPersistent(true);
        if (e instanceof Display d) d.setViewRange(1.5f);
        tag(plugin, e);
        visualIds.add(e.getUniqueId());
    }

    private double groundBelow(Vector pos) {
        int x = pos.getBlockX(), z = pos.getBlockZ();
        for (int y = (int) Math.floor(pos.getY()) - 1; y > Math.max(world.getMinHeight(), pos.getY() - 64); y--) {
            if (world.getBlockAt(x, y, z).getType().isSolid()) return y + 1;
        }
        return pos.getY() - 64;
    }

    /** Rotation that points a model's +Z axis along the track. */
    static Quaternionf orientation(Vector t) {
        float yaw = (float) Math.atan2(t.getX(), t.getZ());
        float pitch = (float) -Math.asin(Math.max(-1, Math.min(1, t.getY())));
        return new Quaternionf().rotationY(yaw).rotateX(pitch);
    }

    // ------------------------------------------------------------------ storage

    void save(ConfigurationSection s) {
        s.set("owner", owner.toString());
        s.set("trusted", trusted.stream().map(UUID::toString).toList());
        s.set("name", name);
        s.set("world", world.getName());
        s.set("x", sx);
        s.set("y", sy);
        s.set("z", sz);
        s.set("facing", facing.name());
        List<String> pts = new ArrayList<>();
        for (Vector v : points) pts.add(v.getX() + "," + v.getY() + "," + v.getZ());
        s.set("points", pts);
        s.set("track-used", trackUsed);
        s.set("cars", cars);
        s.set("gen", gen);
        s.set("visuals", visualIds.stream().map(UUID::toString).toList());
        s.set("zones", zones.stream().map(z -> z[0] + "," + z[1] + "," + (int) z[2]).toList());
        s.set("price", price);
    }

    static Coaster load(String id, ConfigurationSection s) {
        World w = Bukkit.getWorld(s.getString("world", "world"));
        if (w == null) return null;
        Coaster c = new Coaster(id, UUID.fromString(s.getString("owner")), s.getString("name", "Coaster"), w,
                s.getInt("x"), s.getInt("y"), s.getInt("z"), BlockFace.valueOf(s.getString("facing", "NORTH")));
        for (String t : s.getStringList("trusted")) c.trusted.add(UUID.fromString(t));
        for (String p : s.getStringList("points")) {
            String[] a = p.split(",");
            c.points.add(new Vector(Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2])));
        }
        c.trackUsed = s.getInt("track-used");
        c.cars = s.getInt("cars");
        c.gen = s.getInt("gen");
        for (String u : s.getStringList("visuals")) c.visualIds.add(UUID.fromString(u));
        for (String z : s.getStringList("zones")) {
            String[] a = z.split(",");
            c.zones.add(new double[]{Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2])});
        }
        c.price = s.getInt("price");
        c.rebuildSpline();
        return c;
    }
}
