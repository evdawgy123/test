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
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.*;

/** One track ride (roller coaster, flume, mine train, dark ride, sky ride...): station, track, visuals and train. */
final class Coaster {
    /** Ride styles, picked by the kind of car you add. */
    enum Style {
        STEEL("Roller Coaster", false), WOODEN("Wooden Coaster", false), FLUME("Log Flume", false), MINE("Mine Train", false),
        SLIDE("Water Slide", false), DARK("Dark Ride", true), SKY("Sky Ride", true);

        final String title;
        final boolean powered;

        Style(String title, boolean powered) {
            this.title = title;
            this.powered = powered;
        }
    }

    static final String[] SCARES = {"Zombie", "Skeleton", "Spider", "Ghost", "Jumpscare", "Scream", "Blackout", "Fog", "Lightning", "Shake", "Stop"};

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
    Style style = Style.STEEL;
    final List<UUID> visualIds = new ArrayList<>();
    /** Lift/boost/brake sections: {start, end, type, auto}. type 1 = lift, 2 = booster, 3 = brake. auto=1 came with a track element. */
    final List<double[]> zones = new ArrayList<>();
    /** Scare markers: {s, scare index} */
    final List<double[]> markers = new ArrayList<>();
    /** Index (in points) of the end station, or -1 for a loop ride. */
    int endIndex = -1;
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

    /** Distance along the track of the end station, or -1. */
    double endS() {
        if (endIndex < 0 || spline == null || endIndex + 2 >= spline.knots.length) return -1;
        return spline.knots[endIndex + 2];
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

    private void platform(ThemePark plugin, Location at, Vector f, String label) {
        float yaw = (float) Math.atan2(f.getX(), f.getZ());
        BlockData slab = Material.SMOOTH_STONE_SLAB.createBlockData();
        add(plugin, world.spawn(at.clone().add(0, -0.1, 0), BlockDisplay.class, d -> {
            d.setBlock(slab);
            d.setTransformationMatrix(new Matrix4f().rotateY(yaw).translate(-1.5f, -0.5f, -2.5f).scale(3f, 1f, 5f));
        }));
        add(plugin, world.spawn(at.clone().add(f.clone().multiply(-0.5)).add(new Vector(0, 2.4, 0)), TextDisplay.class, t -> {
            t.text(Component.text(label, NamedTextColor.GOLD));
            t.setBillboard(Display.Billboard.CENTER);
        }));
    }

    /** (Re)builds the station and track. Old pieces in unloaded chunks are cleaned up when they load. */
    void buildVisuals(ThemePark plugin) {
        removeVisuals();
        gen++;
        Location st = stationLocation();
        Vector f = forward();
        platform(plugin, st, f, name + "\n" + style.title + " - right-click: board / launch");
        add(plugin, world.spawn(st.clone(), Interaction.class, i -> {
            i.setInteractionWidth(2.6f);
            i.setInteractionHeight(1.6f);
            i.setResponsive(true);
        }));

        if (spline == null) return;
        double end = endS();
        if (end > 0) platform(plugin, spline.pos(end).toLocation(world), spline.tangent(end).setY(0).normalize(), "Exit");

        Material railM, beamM, pillarM;
        switch (style) {
            case WOODEN -> { railM = Material.RAIL; beamM = Material.OAK_PLANKS; pillarM = Material.OAK_FENCE; }
            case MINE -> { railM = Material.RAIL; beamM = Material.DARK_OAK_LOG; pillarM = Material.SPRUCE_FENCE; }
            case DARK -> { railM = Material.RAIL; beamM = Material.BLACK_CONCRETE; pillarM = null; }
            case SKY -> { railM = null; beamM = Material.BLACK_CONCRETE; pillarM = Material.IRON_BLOCK; }
            case FLUME, SLIDE -> { railM = null; beamM = null; pillarM = Material.STRIPPED_OAK_LOG; }
            default -> { railM = Material.RAIL; beamM = Material.IRON_BLOCK; pillarM = Material.DARK_OAK_FENCE; }
        }
        BlockData liftRail = Material.DETECTOR_RAIL.createBlockData();
        BlockData boostRail = Material.POWERED_RAIL.createBlockData();
        if (boostRail instanceof org.bukkit.block.data.Powerable pw) pw.setPowered(true);
        BlockData brakeRail = Material.ACTIVATOR_RAIL.createBlockData();
        double len = spline.length;
        int pieces = (int) Math.floor(len);
        float stretch = (float) (len / pieces); // pieces meet exactly
        int pillarEvery = style == Style.WOODEN ? 3 : style == Style.SKY ? 12 : 6;
        for (int i = 0; i < pieces; i++) {
            double s = i + 0.5;
            Vector pos = spline.pos(s);
            Quaternionf q = orientation(spline.tangent(s), spline.up(s));
            Location loc = pos.toLocation(world);
            int zone = zoneAt(s);
            if (style == Style.FLUME || style == Style.SLIDE) {
                Material water = style == Style.FLUME ? Material.LIGHT_BLUE_STAINED_GLASS : Material.BLUE_STAINED_GLASS;
                Material wall = style == Style.FLUME ? Material.STRIPPED_SPRUCE_LOG : Material.WHITE_CONCRETE;
                piece(plugin, loc, wall, q, -0.65f, -0.25f, 0.15f, 0.6f, stretch);
                piece(plugin, loc, wall, q, 0.5f, -0.25f, 0.15f, 0.6f, stretch);
                piece(plugin, loc, wall, q, -0.65f, -0.35f, 1.3f, 0.1f, stretch);
                piece(plugin, loc, water, q, -0.5f, -0.25f, 1.0f, 0.2f, stretch);
            } else if (style == Style.SKY) {
                piece(plugin, loc, beamM, q, -0.04f, -0.04f, 0.08f, 0.08f, stretch);
            } else {
                Material rail = zone == 1 ? Material.DETECTOR_RAIL : zone == 2 ? Material.POWERED_RAIL : zone == 3 ? Material.ACTIVATOR_RAIL : railM;
                BlockData railData = zone == 1 ? liftRail : zone == 2 ? boostRail : zone == 3 ? brakeRail : rail.createBlockData();
                add(plugin, world.spawn(loc, BlockDisplay.class, d -> {
                    d.setBlock(railData);
                    d.setTransformationMatrix(new Matrix4f().rotate(q).translate(-0.5f, -0.02f, -0.5f * stretch).scale(1f, 1f, stretch));
                }));
                Material beam = zone == 1 ? Material.BLACK_CONCRETE : beamM;
                float bw = style == Style.WOODEN ? 0.6f : 0.24f, bh = style == Style.WOODEN ? 0.3f : 0.17f;
                piece(plugin, loc, beam, q, -bw / 2, -0.03f - bh, bw, bh, stretch);
            }
            if (pillarM != null && i % pillarEvery == pillarEvery / 2 && spline.up(s).getY() > 0.3) {
                double ground = groundBelow(pos);
                float h = (float) (pos.getY() - 0.2 - ground);
                BlockData pillar = pillarM.createBlockData();
                float w = style == Style.SKY ? 0.3f : style == Style.FLUME || style == Style.SLIDE ? 0.4f : 1f;
                if (h > 0.6f && h < 64f) {
                    add(plugin, world.spawn(loc, BlockDisplay.class, d -> {
                        d.setBlock(pillar);
                        d.setTransformationMatrix(new Matrix4f().translate(-w / 2, -0.2f - h, -w / 2).scale(w, h, w));
                    }));
                }
            }
        }
        // scare markers: a small dark block under the track
        for (double[] m : markers) {
            Location loc = spline.pos(m[0]).toLocation(world);
            add(plugin, world.spawn(loc, BlockDisplay.class, d -> {
                d.setBlock(Material.CRYING_OBSIDIAN.createBlockData());
                d.setTransformationMatrix(new Matrix4f().translate(-0.15f, -0.55f, -0.15f).scale(0.3f));
            }));
        }
    }

    private void piece(ThemePark plugin, Location loc, Material m, Quaternionf q, float x, float y, float w, float h, float stretch) {
        BlockData data = m.createBlockData();
        add(plugin, world.spawn(loc, BlockDisplay.class, d -> {
            d.setBlock(data);
            d.setTransformationMatrix(new Matrix4f().rotate(q).translate(x, y, -0.5f * stretch).scale(w, h, stretch));
        }));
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

    /** Rotation that points a model's +Z axis along the track and +Y along the track's "up". */
    static Quaternionf orientation(Vector t, Vector up) {
        Vector z = t.clone().normalize();
        Vector y = up.clone().subtract(z.clone().multiply(up.dot(z)));
        if (y.lengthSquared() < 1e-9) y = new Vector(0, 1, 0);
        y.normalize();
        Vector x = y.clone().crossProduct(z);
        Matrix3f m = new Matrix3f((float) x.getX(), (float) x.getY(), (float) x.getZ(),
                (float) y.getX(), (float) y.getY(), (float) y.getZ(),
                (float) z.getX(), (float) z.getY(), (float) z.getZ());
        return new Quaternionf().setFromNormalized(m);
    }

    /** Old yaw/pitch only orientation (no roll). */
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
        s.set("zones", zones.stream().map(z -> z[0] + "," + z[1] + "," + (int) z[2] + "," + (int) (z.length > 3 ? z[3] : 0)).toList());
        s.set("markers", markers.stream().map(m -> m[0] + "," + (int) m[1]).toList());
        s.set("price", price);
        s.set("style", style.name());
        s.set("end-index", endIndex);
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
            c.zones.add(new double[]{Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2]),
                    a.length > 3 ? Double.parseDouble(a[3]) : 0});
        }
        for (String m : s.getStringList("markers")) {
            String[] a = m.split(",");
            c.markers.add(new double[]{Double.parseDouble(a[0]), Double.parseDouble(a[1])});
        }
        c.price = s.getInt("price");
        try {
            c.style = Style.valueOf(s.getString("style", "STEEL"));
        } catch (IllegalArgumentException ignored) {
        }
        c.endIndex = s.getInt("end-index", -1);
        c.rebuildSpline();
        return c;
    }
}
