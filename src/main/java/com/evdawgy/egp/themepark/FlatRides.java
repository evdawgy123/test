package com.evdawgy.egp.themepark;

import io.papermc.paper.entity.TeleportFlag;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Flat rides: carousel, drop tower, launch tower, teacups, swing ride, Ferris wheel and pirate ship.
 * Crafted as kits, boarded by right-clicking, with tickets and a queue.
 */
final class FlatRides implements Listener {
    enum State { IDLE, COUNTDOWN, RUNNING }

    static final class Ride {
        String id, type;
        UUID owner;
        World world;
        int x, y, z, price;
        float yaw;
        State state = State.IDLE;
        int t;
        double angle, speed, spin, height = 0.6, vy;
        final List<ItemDisplay> seats = new ArrayList<>();
        final List<BlockDisplay> movers = new ArrayList<>(); // one per seat: horse, seat back, gondola, plank
        final List<BlockDisplay> parts = new ArrayList<>(); // other moving parts: cups, chains, spokes, ship
        BlockDisplay carriage;
        final List<Entity> statics = new ArrayList<>();
        Interaction hit;
        final LinkedHashSet<UUID> queue = new LinkedHashSet<>();

        Location center() {
            return new Location(world, x + 0.5, y, z + 0.5);
        }

        boolean carousel() {
            return type.equals("carousel");
        }

        boolean tower() {
            return type.equals("tower") || type.equals("launch");
        }

        Vector f() {
            double r = Math.toRadians(yaw);
            return new Vector(-Math.sin(r), 0, Math.cos(r));
        }

        Vector r() {
            Vector f = f();
            return new Vector(-f.getZ(), 0, f.getX());
        }

        String name() {
            return switch (type) {
                case "carousel" -> "Carousel";
                case "tower" -> "Drop Tower";
                case "launch" -> "Launch Tower";
                case "teacups" -> "Teacups";
                case "swings" -> "Swing Ride";
                case "ferris" -> "Ferris Wheel";
                case "pirate" -> "Pirate Ship";
                default -> "Ride";
            };
        }

        ThemeItems.Kind kit() {
            return switch (type) {
                case "carousel" -> ThemeItems.Kind.CAROUSEL_KIT;
                case "tower" -> ThemeItems.Kind.DROP_TOWER_KIT;
                case "launch" -> ThemeItems.Kind.LAUNCH_TOWER_KIT;
                case "teacups" -> ThemeItems.Kind.TEACUPS_KIT;
                case "swings" -> ThemeItems.Kind.SWING_KIT;
                case "ferris" -> ThemeItems.Kind.FERRIS_KIT;
                default -> ThemeItems.Kind.PIRATE_KIT;
            };
        }

        /** {half length along facing, half width, height} of the space it needs */
        double[] size() {
            return switch (type) {
                case "carousel" -> new double[]{3, 3, 5};
                case "tower", "launch" -> new double[]{1, 1, 16};
                case "teacups" -> new double[]{4, 4, 3};
                case "swings" -> new double[]{6, 6, 8};
                case "ferris" -> new double[]{8, 2, 17};
                default -> new double[]{9, 2, 14};
            };
        }

        int seatCount() {
            return switch (type) {
                case "carousel", "teacups" -> 6;
                case "tower", "launch" -> 4;
                default -> 8;
            };
        }

        List<Player> riders() {
            List<Player> out = new ArrayList<>();
            for (ItemDisplay s : seats) for (Entity e : s.getPassengers()) if (e instanceof Player p) out.add(p);
            return out;
        }
    }

    private final ThemePark plugin;
    private final NamespacedKey key;
    private final Map<String, Ride> rides = new LinkedHashMap<>();
    private long tick;

    FlatRides(ThemePark plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin.host, "flat_ride");
        load();
    }

    // ------------------------------------------------------------------ storage

    private File file() {
        return new File(plugin.getDataFolder(), "rides.yml");
    }

    private void load() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file());
        for (String id : yml.getKeys(false)) {
            ConfigurationSection s = yml.getConfigurationSection(id);
            World w = s == null ? null : Bukkit.getWorld(s.getString("world", ""));
            if (w == null) continue;
            Ride r = new Ride();
            r.id = id;
            r.type = s.getString("type", "carousel");
            r.owner = UUID.fromString(s.getString("owner"));
            r.world = w;
            r.x = s.getInt("x");
            r.y = s.getInt("y");
            r.z = s.getInt("z");
            r.price = s.getInt("price");
            r.yaw = (float) s.getDouble("yaw");
            rides.put(id, r);
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Ride r : rides.values()) {
            yml.set(r.id + ".type", r.type);
            yml.set(r.id + ".owner", r.owner.toString());
            yml.set(r.id + ".world", r.world.getName());
            yml.set(r.id + ".x", r.x);
            yml.set(r.id + ".y", r.y);
            yml.set(r.id + ".z", r.z);
            yml.set(r.id + ".price", r.price);
            yml.set(r.id + ".yaw", r.yaw);
        }
        try {
            yml.save(file());
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't save rides.yml: " + e.getMessage());
        }
    }

    void shutdown() {
        for (Ride r : rides.values()) despawn(r);
    }

    // ------------------------------------------------------------------ placing

    private static String typeOf(ThemeItems.Kind kind) {
        return switch (kind) {
            case CAROUSEL_KIT -> "carousel";
            case DROP_TOWER_KIT -> "tower";
            case LAUNCH_TOWER_KIT -> "launch";
            case TEACUPS_KIT -> "teacups";
            case SWING_KIT -> "swings";
            case FERRIS_KIT -> "ferris";
            default -> "pirate";
        };
    }

    void place(Player p, Block clicked, BlockFace face, ItemStack item, ThemeItems.Kind kind) {
        if (clicked == null || face != BlockFace.UP) {
            p.sendMessage(Component.text("Right-click the top of the ground.", NamedTextColor.RED));
            return;
        }
        Block base = clicked.getRelative(BlockFace.UP);
        Ride ride = new Ride();
        ride.type = typeOf(kind);
        ride.yaw = Math.round(p.getLocation().getYaw() / 90f) * 90f;
        ride.world = base.getWorld();
        ride.x = base.getX();
        ride.y = base.getY();
        ride.z = base.getZ();
        double[] size = ride.size();
        Vector f = ride.f(), r = ride.r();
        for (double a = -size[0]; a <= size[0]; a += 1) {
            for (double b = -size[1]; b <= size[1]; b += 1) {
                for (int dy = 0; dy < size[2]; dy++) {
                    Location l = ride.center().add(f.clone().multiply(a)).add(r.clone().multiply(b)).add(0, dy, 0);
                    if (!l.getBlock().isPassable()) {
                        p.sendMessage(Component.text("Not enough room - the " + ride.name() + " needs a clear area about "
                                + (int) (size[0] * 2 + 1) + " x " + (int) (size[1] * 2 + 1) + " and " + (int) size[2] + " tall.", NamedTextColor.RED));
                        return;
                    }
                }
            }
        }
        for (Ride o : rides.values()) {
            if (o.world.equals(ride.world) && o.center().distanceSquared(ride.center()) < 12 * 12) {
                p.sendMessage(Component.text("Too close to another ride.", NamedTextColor.RED));
                return;
            }
        }
        ride.id = UUID.randomUUID().toString().substring(0, 8);
        ride.owner = p.getUniqueId();
        rides.put(ride.id, ride);
        save();
        spawn(ride);
        if (p.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        p.playSound(p, Sound.BLOCK_ANVIL_USE, 0.6f, 1.2f);
        p.sendMessage(Component.text(ride.name() + " built! Right-click it to ride. Owner: /ride price <tickets>, sneak-punch to take it down.",
                NamedTextColor.GREEN));
        com.evdawgy.egp.Api.timeline(p.getName() + " built a " + ride.name());
    }

    // ------------------------------------------------------------------ visuals

    private <T extends Entity> T tagged(T e, Ride r) {
        e.setPersistent(false);
        e.getPersistentDataContainer().set(key, PersistentDataType.STRING, r.id);
        if (e instanceof Display d) {
            d.setViewRange(1.5f);
            d.setTeleportDuration(2);
            d.setInterpolationDuration(2);
        }
        return e;
    }

    private BlockDisplay block(Ride r, Location at, Material m, Matrix4f t) {
        return tagged(at.getWorld().spawn(at, BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setTransformationMatrix(t);
        }), r);
    }

    /** A thin beam from a to b. */
    private static Matrix4f beam(Vector a, Vector b, float w) {
        Vector d = b.clone().subtract(a);
        float len = (float) d.length();
        Quaternionf q = new Quaternionf().rotationTo(new Vector3f(0, 1, 0),
                new Vector3f((float) d.getX(), (float) d.getY(), (float) d.getZ()).normalize());
        return new Matrix4f().rotate(q).translate(-w / 2, 0, -w / 2).scale(w, len, w);
    }

    private void spawn(Ride r) {
        despawn(r);
        Location c = r.center();
        Vector f = r.f(), rr = r.r();
        switch (r.type) {
            case "carousel" -> {
                r.statics.add(block(r, c, Material.OAK_PLANKS, new Matrix4f().translate(-3.5f, 0, -3.5f).scale(7, 0.1f, 7)));
                r.statics.add(block(r, c, Material.STRIPPED_OAK_LOG, new Matrix4f().translate(-0.3f, 0, -0.3f).scale(0.6f, 4.2f, 0.6f)));
                r.statics.add(block(r, c, Material.RED_WOOL, new Matrix4f().translate(-3.5f, 4.2f, -3.5f).scale(7, 0.3f, 7)));
                r.statics.add(block(r, c, Material.YELLOW_WOOL, new Matrix4f().translate(-2, 4.5f, -2).scale(4, 0.3f, 4)));
            }
            case "tower", "launch" -> {
                r.statics.add(block(r, c, Material.IRON_BLOCK, new Matrix4f().translate(-0.4f, 0, -0.4f).scale(0.8f, 15, 0.8f)));
                r.statics.add(block(r, c, r.type.equals("launch") ? Material.BLUE_CONCRETE : Material.RED_CONCRETE,
                        new Matrix4f().translate(-0.9f, 15, -0.9f).scale(1.8f, 0.6f, 1.8f)));
                r.carriage = block(r, c.clone().add(0, r.height, 0), Material.BLACK_CONCRETE, new Matrix4f().translate(-1.7f, -0.7f, -1.7f).scale(3.4f, 0.3f, 3.4f));
            }
            case "teacups" -> {
                r.statics.add(block(r, c, Material.SMOOTH_STONE, new Matrix4f().translate(-4.5f, 0, -4.5f).scale(9, 0.1f, 9)));
                r.statics.add(block(r, c, Material.WHITE_CONCRETE, new Matrix4f().translate(-0.6f, 0, -0.6f).scale(1.2f, 1.2f, 1.2f)));
                for (Material m : new Material[]{Material.PINK_TERRACOTTA, Material.LIGHT_BLUE_TERRACOTTA, Material.YELLOW_TERRACOTTA}) {
                    r.parts.add(block(r, c, m, new Matrix4f()));
                }
            }
            case "swings" -> {
                r.statics.add(block(r, c, Material.IRON_BLOCK, new Matrix4f().translate(-0.35f, 0, -0.35f).scale(0.7f, 6.6f, 0.7f)));
                r.statics.add(block(r, c, Material.RED_WOOL, new Matrix4f().translate(-2.6f, 6.3f, -2.6f).scale(5.2f, 0.4f, 5.2f)));
                r.statics.add(block(r, c, Material.YELLOW_WOOL, new Matrix4f().translate(-1.5f, 6.7f, -1.5f).scale(3, 0.4f, 3)));
                for (int i = 0; i < 8; i++) r.parts.add(block(r, c, Material.BLACK_CONCRETE, new Matrix4f()));
            }
            case "ferris" -> {
                Vector hub = c.toVector().add(new Vector(0, 8.5, 0));
                for (int side = -1; side <= 1; side += 2) {
                    for (int leg = -1; leg <= 1; leg += 2) {
                        Vector foot = c.toVector().add(rr.clone().multiply(side * 1.3)).add(f.clone().multiply(leg * 3.5));
                        Vector top = hub.clone().add(rr.clone().multiply(side * 1.1));
                        r.statics.add(block(r, foot.toLocation(r.world), Material.WHITE_CONCRETE, beam(foot, top, 0.35f)));
                    }
                }
                r.statics.add(block(r, hub.toLocation(r.world), Material.IRON_BLOCK,
                        new Matrix4f().rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0),
                                new Vector3f((float) rr.getX(), 0, (float) rr.getZ()))).translate(-0.4f, -1.2f, -0.4f).scale(0.8f, 2.4f, 0.8f)));
                for (int i = 0; i < 8; i++) r.parts.add(block(r, hub.toLocation(r.world), Material.WHITE_CONCRETE, new Matrix4f()));
            }
            case "pirate" -> {
                Vector pivot = c.toVector().add(new Vector(0, 7.5, 0));
                for (int side = -1; side <= 1; side += 2) {
                    for (int leg = -1; leg <= 1; leg += 2) {
                        Vector foot = c.toVector().add(rr.clone().multiply(side * 2.3)).add(f.clone().multiply(leg * 3));
                        Vector top = pivot.clone().add(rr.clone().multiply(side * 1.6));
                        r.statics.add(block(r, foot.toLocation(r.world), Material.DARK_OAK_LOG, beam(foot, top, 0.4f)));
                    }
                }
                Material[] ship = {Material.SPRUCE_PLANKS, Material.DARK_OAK_PLANKS, Material.DARK_OAK_PLANKS, Material.SPRUCE_LOG, Material.WHITE_WOOL};
                for (Material m : ship) r.parts.add(block(r, pivot.toLocation(r.world), m, new Matrix4f()));
            }
            default -> { }
        }
        for (int i = 0; i < r.seatCount(); i++) {
            r.seats.add(tagged(c.getWorld().spawn(c, ItemDisplay.class), r));
            Material body = switch (r.type) {
                case "carousel" -> i % 2 == 0 ? Material.WHITE_CONCRETE : Material.BROWN_CONCRETE;
                case "ferris" -> new Material[]{Material.RED_STAINED_GLASS, Material.YELLOW_STAINED_GLASS, Material.LIME_STAINED_GLASS,
                        Material.LIGHT_BLUE_STAINED_GLASS}[i % 4];
                case "swings" -> Material.RED_CONCRETE;
                case "pirate", "teacups" -> null;
                default -> Material.YELLOW_CONCRETE;
            };
            if (body != null) r.movers.add(block(r, c, body, new Matrix4f()));
            if (r.carousel()) r.parts.add(block(r, c, Material.GOLD_BLOCK, new Matrix4f().translate(-0.04f, 0, -0.04f).scale(0.08f, 4.2f, 0.08f)));
        }
        double[] size = r.size();
        r.hit = tagged(c.getWorld().spawn(c, Interaction.class, i -> {
            i.setInteractionWidth((float) Math.min(8, Math.max(size[0], size[1]) * 2 * 0.8));
            i.setInteractionHeight(2.2f);
            i.setResponsive(true);
        }), r);
        layout(r);
    }

    private void despawn(Ride r) {
        for (ItemDisplay s : r.seats) {
            for (Entity e : s.getPassengers()) s.removePassenger(e);
            s.remove();
        }
        r.seats.clear();
        r.movers.forEach(Entity::remove);
        r.movers.clear();
        r.parts.forEach(Entity::remove);
        r.parts.clear();
        r.statics.forEach(Entity::remove);
        r.statics.clear();
        if (r.carriage != null) r.carriage.remove();
        r.carriage = null;
        if (r.hit != null) r.hit.remove();
        r.hit = null;
    }

    private static float yawOf(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private void seatAt(Ride r, int i, Vector pos, float yaw) {
        Location l = pos.toLocation(r.world);
        l.setYaw(yaw);
        r.seats.get(i).teleport(l, TeleportFlag.EntityState.RETAIN_PASSENGERS);
    }

    private void moveDisplay(BlockDisplay d, Vector at, Matrix4f m) {
        d.teleport(at.toLocation(d.getWorld()));
        d.setTransformationMatrix(m);
        d.setInterpolationDelay(0);
    }

    /** Puts seats and moving parts where they belong right now. */
    private void layout(Ride r) {
        Vector c = r.center().toVector();
        int n = r.seats.size();
        switch (r.type) {
            case "carousel" -> {
                for (int i = 0; i < n; i++) {
                    double a = r.angle + i * Math.PI * 2 / n;
                    double dx = Math.cos(a) * 2.6, dz = Math.sin(a) * 2.6;
                    double bob = 0.35 * Math.sin(r.angle * 3 + i * 1.7) * Math.min(1, r.speed / 0.04);
                    float yaw = (float) Math.toDegrees(a);
                    Vector seat = c.clone().add(new Vector(dx, 1.1 + bob, dz));
                    seatAt(r, i, seat, yaw);
                    moveDisplay(r.movers.get(i), seat, new Matrix4f().rotateY((float) Math.toRadians(-yaw)).translate(-0.2f, -0.55f, -0.55f).scale(0.4f, 0.5f, 1.1f));
                    r.parts.get(i).teleport(c.clone().add(new Vector(dx, 0.1, dz)).toLocation(r.world));
                }
            }
            case "tower", "launch" -> {
                for (int i = 0; i < n; i++) {
                    double a = i * Math.PI * 2 / n;
                    double dx = Math.cos(a) * 1.3, dz = Math.sin(a) * 1.3;
                    float yaw = yawOf(dx, dz);
                    Vector seat = c.clone().add(new Vector(dx, r.height, dz));
                    seatAt(r, i, seat, yaw);
                    moveDisplay(r.movers.get(i), seat, new Matrix4f().rotateY((float) Math.toRadians(-yaw)).translate(-0.35f, -0.1f, -0.45f).scale(0.7f, 0.9f, 0.12f));
                }
                if (r.carriage != null) r.carriage.teleport(c.clone().add(new Vector(0, r.height, 0)).toLocation(r.world));
            }
            case "teacups" -> {
                for (int k = 0; k < 3; k++) {
                    double ca = r.angle + k * Math.PI * 2 / 3;
                    Vector cup = c.clone().add(new Vector(Math.cos(ca) * 2.8, 0.1, Math.sin(ca) * 2.8));
                    double b = r.spin + k;
                    moveDisplay(r.parts.get(k), cup, new Matrix4f().rotateY((float) b).translate(-0.9f, 0, -0.9f).scale(1.8f, 0.7f, 1.8f));
                    for (int j = 0; j < 2; j++) {
                        double th = b + j * Math.PI;
                        Vector off = new Vector(Math.cos(th) * 0.5, 0, -Math.sin(th) * 0.5);
                        seatAt(r, k * 2 + j, cup.clone().add(off).add(new Vector(0, 0.45, 0)), yawOf(-off.getX(), -off.getZ()));
                    }
                }
            }
            case "swings" -> {
                double phi = Math.toRadians(55) * Math.min(1, r.speed / 0.07);
                double L = 3.5;
                for (int i = 0; i < n; i++) {
                    double a = r.angle + i * Math.PI * 2 / n;
                    Vector dir = new Vector(Math.cos(a), 0, Math.sin(a));
                    Vector attach = c.clone().add(new Vector(0, 6.3, 0)).add(dir.clone().multiply(2.2));
                    Vector seat = attach.clone().add(dir.clone().multiply(L * Math.sin(phi))).add(new Vector(0, -L * Math.cos(phi), 0));
                    float yaw = (float) Math.toDegrees(a);
                    seatAt(r, i, seat, yaw);
                    moveDisplay(r.parts.get(i), attach, beam(attach, seat, 0.05f));
                    moveDisplay(r.movers.get(i), seat, new Matrix4f().translate(-0.3f, -0.55f, -0.3f).scale(0.6f, 0.08f, 0.6f));
                }
            }
            case "ferris" -> {
                Vector f = r.f();
                Vector hub = c.clone().add(new Vector(0, 8.5, 0));
                for (int i = 0; i < n; i++) {
                    double a = r.angle + i * Math.PI * 2 / n;
                    Vector dir = f.clone().multiply(Math.cos(a)).add(new Vector(0, Math.sin(a), 0));
                    moveDisplay(r.parts.get(i), hub, beam(new Vector(), dir.clone().multiply(7), 0.15f));
                    Vector seat = hub.clone().add(dir.clone().multiply(7)).add(new Vector(0, -1.3, 0));
                    seatAt(r, i, seat, r.yaw + 90);
                    moveDisplay(r.movers.get(i), seat, new Matrix4f().translate(-0.7f, -0.6f, -0.7f).scale(1.4f, 1.7f, 1.4f));
                }
            }
            case "pirate" -> {
                Vector pivot = c.clone().add(new Vector(0, 7.5, 0));
                Quaternionf q = new Quaternionf().rotationY((float) Math.toRadians(-r.yaw)).rotateX((float) r.angle);
                float[][] ship = {{-1.2f, -7.4f, -4.5f, 2.4f, 1.2f, 9f}, {-1.2f, -6.2f, 3.4f, 2.4f, 0.8f, 1.1f},
                        {-1.2f, -6.2f, -4.5f, 2.4f, 0.8f, 1.1f}, {-0.15f, -6.2f, -0.15f, 0.3f, 6.2f, 0.3f}, {-0.05f, -5.5f, -1.5f, 0.1f, 3.5f, 3f}};
                for (int k = 0; k < r.parts.size() && k < ship.length; k++) {
                    float[] s = ship[k];
                    moveDisplay(r.parts.get(k), pivot, new Matrix4f().rotate(q).translate(s[0], s[1], s[2]).scale(s[3], s[4], s[5]));
                }
                float[] zs = {-2.6f, -0.9f, 0.9f, 2.6f};
                for (int i = 0; i < n; i++) {
                    Vector3f local = new Vector3f(i % 2 == 0 ? -0.6f : 0.6f, -5.7f, zs[(i / 2) % 4]);
                    q.transform(local);
                    seatAt(r, i, pivot.clone().add(new Vector(local.x, local.y, local.z)), r.yaw + (i % 2 == 0 ? 90 : -90));
                }
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ running

    void tick() {
        tick++;
        for (Ride r : rides.values()) {
            if (tick % 20 == 0 && r.world.isChunkLoaded(r.x >> 4, r.z >> 4) && (r.hit == null || !r.hit.isValid())) spawn(r);
            if (r.hit == null || !r.hit.isValid()) continue;
            switch (r.state) {
                case IDLE -> { }
                case COUNTDOWN -> {
                    r.t--;
                    if (r.t % 20 == 0 && r.t > 0) for (Player p : r.riders()) p.sendActionBar(Component.text("Starting in " + r.t / 20 + "...", NamedTextColor.YELLOW));
                    if (r.riders().isEmpty()) r.state = State.IDLE;
                    else if (r.t <= 0) {
                        r.state = State.RUNNING;
                        r.t = 0;
                        r.speed = 0;
                        r.vy = 0;
                        for (Player p : r.riders()) p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.2f);
                    }
                }
                case RUNNING -> run(r);
            }
        }
    }

    /** Speed up to {@code top}, hold, then slow down for the last {@code len - stopAt} ticks. */
    private static double ramp(Ride r, double top, int len, double accel) {
        double target = r.t < len - (int) (top / accel) ? top : 0;
        if (r.speed < target) r.speed = Math.min(target, r.speed + accel);
        else r.speed = Math.max(target, r.speed - accel);
        return r.speed;
    }

    private void run(Ride r) {
        r.t++;
        boolean done = false;
        switch (r.type) {
            case "carousel" -> {
                int len = plugin.getConfig().getInt("flat-rides.carousel-length", 25) * 20;
                r.angle += ramp(r, 0.045, len, 0.0008);
                if (r.t % 30 == 0 && r.speed > 0.01) r.world.playSound(r.center(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 0.8f + (r.t / 30 % 5) * 0.1f);
                done = r.t >= len && r.speed <= 0;
            }
            case "teacups" -> {
                int len = 30 * 20;
                r.angle += ramp(r, 0.03, len, 0.0006);
                r.spin += r.speed * 4;
                done = r.t >= len && r.speed <= 0;
            }
            case "swings" -> {
                int len = 30 * 20;
                r.angle += ramp(r, 0.07, len, 0.0008);
                if (r.t % 40 == 0 && r.speed > 0.03) r.world.playSound(r.center(), Sound.ENTITY_PHANTOM_FLAP, 0.6f, 1f);
                done = r.t >= len && r.speed <= 0;
            }
            case "ferris" -> {
                int len = 45 * 20;
                r.angle += ramp(r, 0.012, len, 0.0002);
                done = r.t >= len && r.speed <= 0;
            }
            case "pirate" -> {
                double amp;
                if (r.t < 300) amp = 75 * r.t / 300.0;
                else if (r.t < 500) amp = 75;
                else amp = Math.max(0, 75 * (1 - (r.t - 500) / 200.0));
                r.angle = Math.toRadians(amp) * Math.sin(2 * Math.PI * r.t / 90.0);
                if (r.t % 45 == 0 && amp > 30) r.world.playSound(r.center(), Sound.BLOCK_WOOD_HIT, 0.8f, 0.6f);
                done = r.t >= 700;
                if (done) r.angle = 0;
            }
            case "tower" -> {
                if (r.t < 200) {
                    r.height = 0.6 + 12.4 * (1 - Math.cos(Math.min(1, r.t / 160.0) * Math.PI)) / 2;
                    if (r.t % 10 == 0 && r.t < 160) r.world.playSound(r.center(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.5f, 0.8f);
                } else {
                    if (r.height > 3) r.vy = Math.min(1.2, r.vy + 0.08);
                    else r.vy = Math.max(0.04, r.vy * 0.8);
                    r.height = Math.max(0.6, r.height - r.vy);
                    if (r.t == 201) r.world.playSound(r.center(), Sound.BLOCK_PISTON_CONTRACT, 1f, 0.5f);
                }
                done = r.t > 200 && r.height <= 0.6;
            }
            case "launch" -> {
                if (r.t < 40) {
                    r.height = 0.6;
                    if (r.t % 10 == 0) r.world.playSound(r.center(), Sound.BLOCK_BEACON_AMBIENT, 1f, 2f);
                } else if (r.t < 56) {
                    double k = (r.t - 40) / 16.0;
                    r.height = 0.6 + 12.4 * (1 - Math.pow(1 - k, 3));
                    if (r.t == 40) r.world.playSound(r.center(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.5f, 0.6f);
                } else if (r.t < 140) {
                    double k = (r.t - 56) / 20.0;
                    r.height = 11.5 + 1.5 * Math.exp(-k * 0.6) * Math.cos(k * 3);
                } else {
                    r.height = Math.max(0.6, r.height - 0.06);
                }
                done = r.t >= 140 && r.height <= 0.6;
            }
            default -> done = true;
        }
        layout(r);
        if (done) finish(r);
    }

    private void finish(Ride r) {
        r.state = State.IDLE;
        r.speed = 0;
        r.height = 0.6;
        Location c = r.center();
        double[] size = r.size();
        for (ItemDisplay s : r.seats) {
            for (Entity e : new ArrayList<>(s.getPassengers())) {
                s.removePassenger(e);
                Location off = c.clone().add(r.r().multiply(size[1] + 1.5));
                if (r.type.equals("carousel") || r.type.equals("teacups") || r.type.equals("swings") || r.tower()) {
                    Vector out = s.getLocation().toVector().subtract(c.toVector()).setY(0);
                    if (out.lengthSquared() < 1e-4) out = new Vector(1, 0, 0);
                    off = c.clone().add(out.normalize().multiply(Math.max(size[0], size[1]) + 1.5));
                }
                off.setY(c.getY());
                e.teleport(off);
                if (e instanceof Player p) p.sendActionBar(Component.text("Thanks for riding the " + r.name() + "!", NamedTextColor.GREEN));
            }
        }
        layout(r);
        Iterator<UUID> it = r.queue.iterator();
        while (it.hasNext()) {
            Player p = Bukkit.getPlayer(it.next());
            it.remove();
            if (p == null || !p.getWorld().equals(r.world) || p.getLocation().distanceSquared(c) > 24 * 24) continue;
            if (!board(p, r)) break;
        }
    }

    // ------------------------------------------------------------------ riders

    private int tickets(Player p) {
        int n = 0;
        for (ItemStack s : p.getInventory().getContents()) if (ThemeItems.kindOf(s) == ThemeItems.Kind.TICKET) n += s.getAmount();
        return n;
    }

    private boolean pay(Player p, Ride r) {
        if (r.price <= 0 || p.getUniqueId().equals(r.owner) || p.getGameMode() == GameMode.CREATIVE) return true;
        if (tickets(p) < r.price) {
            p.sendMessage(Component.text("The " + r.name() + " costs " + r.price + " ticket(s). Craft them or /tickets buy <n>.", NamedTextColor.RED));
            return false;
        }
        int left = r.price;
        for (ItemStack s : p.getInventory().getContents()) {
            if (left <= 0) break;
            if (ThemeItems.kindOf(s) != ThemeItems.Kind.TICKET) continue;
            int t = Math.min(left, s.getAmount());
            s.setAmount(s.getAmount() - t);
            left -= t;
        }
        com.evdawgy.egp.Api.giveCoins(r.owner, (long) r.price * plugin.getConfig().getLong("tickets.owner-coins-per-ticket", 2));
        return true;
    }

    /** Seats a player. Returns false if the ride is full. */
    private boolean board(Player p, Ride r) {
        for (ItemDisplay s : r.seats) {
            if (!s.getPassengers().isEmpty()) continue;
            if (!pay(p, r)) return true;
            if (p.isInsideVehicle()) p.leaveVehicle();
            s.addPassenger(p);
            if (r.state == State.IDLE) {
                r.state = State.COUNTDOWN;
                r.t = plugin.getConfig().getInt("flat-rides.countdown", 8) * 20;
            }
            p.sendMessage(Component.text("Hold on! The " + r.name() + " starts soon. Sneak to get off before it starts.", NamedTextColor.GREEN));
            return true;
        }
        return false;
    }

    private Ride rideOf(Entity e) {
        String id = e.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return id == null ? null : rides.get(id);
    }

    @EventHandler
    public void onClick(PlayerInteractEntityEvent e) {
        Ride r = rideOf(e.getRightClicked());
        if (r == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (r.riders().contains(p)) return;
        if (r.state == State.RUNNING || !board(p, r)) {
            if (r.queue.add(p.getUniqueId())) {
                p.sendMessage(Component.text("You're #" + r.queue.size() + " in line for the " + r.name() + ". Stay nearby!", NamedTextColor.YELLOW));
            }
        }
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        Ride r = rideOf(e.getDismounted());
        if (r != null && r.state == State.RUNNING) e.setCancelled(true);
    }

    @EventHandler
    public void onPunch(PrePlayerAttackEntityEvent e) {
        Ride r = rideOf(e.getAttacked());
        if (r == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.isSneaking() || !(e.getAttacked() instanceof Interaction)) return;
        if (!p.getUniqueId().equals(r.owner) && !p.hasPermission("themepark.admin")) {
            p.sendMessage(Component.text("Only the owner can take this ride down.", NamedTextColor.RED));
            return;
        }
        if (r.state == State.RUNNING) {
            p.sendMessage(Component.text("Wait for the ride to stop.", NamedTextColor.RED));
            return;
        }
        despawn(r);
        rides.remove(r.id);
        save();
        r.world.dropItem(r.center().add(0, 0.5, 0), ThemeItems.create(r.kit(), 1));
        p.sendMessage(Component.text(r.name() + " taken down.", NamedTextColor.YELLOW));
    }

    // ------------------------------------------------------------------ command

    void command(Player p, String[] args) {
        Ride best = null;
        double bd = 16 * 16;
        for (Ride r : rides.values()) {
            if (!r.world.equals(p.getWorld())) continue;
            double d = r.center().distanceSquared(p.getLocation());
            if (d < bd) {
                bd = d;
                best = r;
            }
        }
        if (best == null) {
            p.sendMessage(Component.text("Stand near a flat ride (carousel, teacups, Ferris wheel...).", NamedTextColor.RED));
            return;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("price")) {
            if (!p.getUniqueId().equals(best.owner) && !p.hasPermission("themepark.admin")) {
                p.sendMessage(Component.text("Only the owner can set the price.", NamedTextColor.RED));
                return;
            }
            best.price = ThemePark.safeInt(args[1]);
            save();
            p.sendMessage(Component.text("The " + best.name() + " now costs " + best.price + " ticket(s).", NamedTextColor.GREEN));
            return;
        }
        p.sendMessage(Component.text(best.name() + " - owner " + Bukkit.getOfflinePlayer(best.owner).getName() + ", price " + best.price
                + " ticket(s), " + best.queue.size() + " in line. Owner: /ride price <tickets>", NamedTextColor.GOLD));
    }
}
