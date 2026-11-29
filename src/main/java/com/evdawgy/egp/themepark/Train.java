package com.evdawgy.egp.themepark;

import io.papermc.paper.entity.TeleportFlag;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * A train of cars running on a ride's track. Coasters use gravity, drag, a station launch and the track's
 * lift/boost/brake sections; dark rides and sky rides are motor-driven at a steady speed.
 */
final class Train {
    static final double CAR_SPACING = 1.7;
    static final double BRAKE_ZONE = 7;

    enum State { STOPPED, RUNNING, UNLOADING, RETURNING }

    private final ThemePark plugin;
    private final Coaster coaster;
    final List<BlockDisplay> cars = new ArrayList<>();
    State state = State.STOPPED;
    double s; // position of the front car along the track (blocks)
    double v; // speed (blocks per tick)
    private int ticks, pause, wait;
    private double lastSlope;
    Runnable onStop;

    Train(ThemePark plugin, Coaster coaster) {
        this.plugin = plugin;
        this.coaster = coaster;
    }

    boolean valid() {
        if (cars.isEmpty()) return false;
        for (BlockDisplay c : cars) if (!c.isValid()) return false;
        return true;
    }

    private Material body() {
        return switch (coaster.style) {
            case WOODEN -> Material.OAK_PLANKS;
            case FLUME -> Material.STRIPPED_SPRUCE_LOG;
            case MINE -> Material.GRAY_CONCRETE;
            case SLIDE -> Material.BLUE_CONCRETE;
            case DARK -> Material.BLACK_CONCRETE;
            case SKY -> Material.LIGHT_BLUE_STAINED_GLASS;
            default -> Material.RED_CONCRETE;
        };
    }

    void spawn() {
        remove();
        if (coaster.spline == null) return;
        BlockData body = body().createBlockData();
        for (int i = 0; i < coaster.cars; i++) {
            Location loc = carLocation(i);
            BlockDisplay car = coaster.world.spawn(loc, BlockDisplay.class, d -> {
                d.setBlock(body);
                d.setPersistent(false);
                d.setTeleportDuration(2);
                d.setInterpolationDuration(2);
                d.setViewRange(1.5f);
            });
            coaster.tag(plugin, car);
            cars.add(car);
        }
        s = 0;
        v = 0;
        state = State.STOPPED;
        place();
    }

    void remove() {
        for (BlockDisplay c : cars) {
            for (Entity p : c.getPassengers()) c.removePassenger(p);
            c.remove();
        }
        cars.clear();
    }

    boolean isRider(Player p) {
        for (BlockDisplay c : cars) if (c.getPassengers().contains(p)) return true;
        return false;
    }

    List<Player> riders() {
        List<Player> list = new ArrayList<>();
        for (BlockDisplay c : cars) for (Entity e : c.getPassengers()) if (e instanceof Player p) list.add(p);
        return list;
    }

    /** Puts a player in the first empty car. */
    boolean board(Player p) {
        for (BlockDisplay c : cars) {
            if (c.getPassengers().isEmpty()) {
                c.addPassenger(p);
                return true;
            }
        }
        return false;
    }

    private Location carLocation(int i) {
        double cs = s - i * CAR_SPACING;
        Vector pos = coaster.spline.pos(cs);
        if (coaster.style == Coaster.Style.SKY) pos.add(new Vector(0, -2.2, 0));
        else pos.add(coaster.spline.up(cs).multiply(0.05));
        Location l = pos.toLocation(coaster.world);
        l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    private void place() {
        for (int i = 0; i < cars.size(); i++) {
            BlockDisplay car = cars.get(i);
            double cs = s - i * CAR_SPACING;
            Vector t = coaster.spline.tangent(cs);
            Quaternionf q = coaster.style == Coaster.Style.SKY
                    ? Coaster.orientation(t.clone().setY(0).lengthSquared() < 1e-6 ? new Vector(0, 0, 1) : t.clone().setY(0).normalize(), new Vector(0, 1, 0))
                    : Coaster.orientation(t, coaster.spline.up(cs));
            car.teleport(carLocation(i), TeleportFlag.EntityState.RETAIN_PASSENGERS);
            Matrix4f m = new Matrix4f().rotate(q);
            switch (coaster.style) {
                case SLIDE -> m.translate(-0.45f, -0.05f, -0.6f).scale(0.9f, 0.08f, 1.2f);
                case FLUME -> m.translate(-0.5f, -0.1f, -0.85f).scale(1.0f, 0.5f, 1.7f);
                case SKY -> m.translate(-0.6f, -0.3f, -0.6f).scale(1.2f, 1.6f, 1.2f);
                case MINE -> m.translate(-0.45f, -0.05f, -0.6f).scale(0.9f, 0.6f, 1.2f);
                default -> m.translate(-0.45f, -0.05f, -0.75f).scale(0.9f, 0.5f, 1.5f);
            }
            car.setTransformationMatrix(m);
            car.setInterpolationDelay(0);
        }
    }

    // ------------------------------------------------------------------ physics

    private double g() {
        return plugin.getConfig().getDouble("coaster.gravity", 24) / 400.0;
    }

    private double drag() {
        return plugin.getConfig().getDouble("coaster.drag", 0.0025);
    }

    private double launchSpeed() {
        return plugin.getConfig().getDouble("coaster.launch-speed", 14) / 20.0;
    }

    private double launchLength() {
        return plugin.getConfig().getDouble("coaster.launch-length", 10);
    }

    private double maxSpeed() {
        double base = plugin.getConfig().getDouble("coaster.max-speed", 40);
        return switch (coaster.style) {
            case WOODEN -> Math.min(base, 30);
            case FLUME -> Math.min(base, 18);
            case MINE -> Math.min(base, 16);
            case SLIDE -> Math.min(base, 20);
            default -> base;
        } / 20.0;
    }

    private double poweredSpeed() {
        return (coaster.style == Coaster.Style.SKY ? plugin.getConfig().getDouble("coaster.sky-ride-speed", 5)
                : plugin.getConfig().getDouble("coaster.dark-ride-speed", 3)) / 20.0;
    }

    /** One physics step while RUNNING. Returns false when the train has reached the station (or end station). */
    private boolean step(double[] st) {
        double pos = st[0], vel = st[1];
        Spline sp = coaster.spline;
        double end = coaster.endS();
        double goal = end > 0 ? end : sp.length;
        if (coaster.style.powered) {
            vel = poweredSpeed();
            if (pos > goal - 4) vel = Math.max(0.03, Math.min(vel, (goal - pos) * 0.05 + 0.03));
        } else {
            vel += -g() * sp.slope(pos) - drag() * vel * Math.abs(vel);
            if (pos < launchLength()) vel = Math.max(vel, launchSpeed());
            switch (coaster.zoneAt(pos)) {
                case 1 -> vel = Math.max(vel, plugin.getConfig().getDouble("coaster.lift-speed", 5) / 20.0);
                case 2 -> {
                    double b = plugin.getConfig().getDouble("coaster.boost-speed", 24) / 20.0;
                    if (vel < b) vel = Math.min(b, vel + 0.06);
                }
                case 3 -> {
                    double b = plugin.getConfig().getDouble("coaster.brake-speed", 4) / 20.0;
                    if (vel > b) vel = Math.max(b, vel * 0.85);
                }
                default -> { }
            }
            vel = Math.max(-maxSpeed(), Math.min(maxSpeed(), vel));
            if (pos > goal - BRAKE_ZONE) vel = Math.max(0.06, vel * 0.88);
        }
        pos += vel;
        st[0] = pos;
        st[1] = vel;
        return !(pos >= goal || pos < 0);
    }

    /** Simulates a full run. Returns null if the train makes it, or the place it would stall. */
    Location simulate() {
        if (coaster.style.powered) return null;
        double[] st = {0, 0};
        Spline sp = coaster.spline;
        double goal = coaster.endS() > 0 ? coaster.endS() : sp.length;
        for (int t = 0; t < 20 * 600; t++) {
            if (!step(st)) return null;
            if (st[0] > launchLength() && st[0] < goal - BRAKE_ZONE && st[1] < 0.02) {
                return sp.pos(st[0]).toLocation(coaster.world);
            }
        }
        return sp.pos(st[0]).toLocation(coaster.world);
    }

    void launch() {
        state = State.RUNNING;
        s = 0;
        v = coaster.style.powered ? poweredSpeed() : launchSpeed();
        ticks = 0;
        pause = 0;
    }

    void tick() {
        if (coaster.spline == null || state == State.STOPPED) return;
        ticks++;
        if (state == State.UNLOADING) {
            if (--wait <= 0) state = State.RETURNING;
            return;
        }
        if (state == State.RETURNING) {
            s += plugin.getConfig().getDouble("coaster.return-speed", 6) / 20.0;
            if (s >= coaster.spline.length) arrive();
            place();
            return;
        }
        if (pause > 0) {
            pause--;
            return;
        }
        double before = s;
        double[] st = {s, v};
        boolean running = step(st);
        s = st[0];
        v = st[1];
        markers(before, s);
        effects();
        if (!running) {
            double end = coaster.endS();
            if (end > 0 && s >= end) {
                s = end;
                unloadAtEnd();
            } else {
                arrive();
            }
        }
        place();
        if (ticks % 8 == 0 && state == State.RUNNING && !coaster.style.powered) {
            for (Player p : riders()) p.sendActionBar(Component.text(Math.round(Math.abs(v) * 20) + " blocks/s"));
        }
    }

    private void arrive() {
        s = 0;
        v = 0;
        state = State.STOPPED;
        for (Player p : riders()) {
            p.stopSound(Sound.ITEM_ELYTRA_FLYING);
            p.sendActionBar(Component.text("Ride over! Sneak to get off."));
        }
        if (onStop != null) onStop.run();
    }

    /** A-to-B rides: everyone gets off at the end station, then the empty train goes home. */
    private void unloadAtEnd() {
        Vector side = coaster.spline.tangent(s).crossProduct(new Vector(0, 1, 0));
        if (side.lengthSquared() < 1e-6) side = new Vector(1, 0, 0);
        Location off = coaster.spline.pos(s).add(side.normalize().multiply(2)).toLocation(coaster.world);
        for (Player p : riders()) {
            p.leaveVehicle();
            p.teleport(off);
            p.stopSound(Sound.ITEM_ELYTRA_FLYING);
            p.sendActionBar(Component.text("Thanks for riding " + coaster.name + "!"));
        }
        state = State.UNLOADING;
        wait = 60;
        v = 0;
    }

    private void effects() {
        if (state != State.RUNNING) return;
        Vector pos = coaster.spline.pos(s);
        Location at = pos.toLocation(coaster.world);
        double slope = coaster.spline.slope(s);
        if ((coaster.style == Coaster.Style.FLUME || coaster.style == Coaster.Style.SLIDE) && lastSlope < -0.3 && slope > -0.08 && Math.abs(v) > 0.35) {
            coaster.world.spawnParticle(Particle.SPLASH, at, 120, 1.2, 0.4, 1.2, 0.2);
            coaster.world.spawnParticle(Particle.BUBBLE_POP, at, 30, 1, 0.3, 1, 0.05);
            coaster.world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, 1.2f, 0.8f);
        }
        lastSlope = slope;
        if (coaster.style == Coaster.Style.WOODEN && ticks % 5 == 0 && Math.abs(v) > 0.3) {
            for (Player p : riders()) p.playSound(p, Sound.BLOCK_WOOD_STEP, 0.6f, 0.7f);
        }
        if (!coaster.style.powered && ticks % 200 == 1) {
            Sound snd = coaster.style == Coaster.Style.MINE ? Sound.ENTITY_MINECART_RIDING : Sound.ITEM_ELYTRA_FLYING;
            for (Player p : riders()) p.playSound(p, snd, SoundCategory.AMBIENT, 0.35f, 1.1f);
        }
    }

    // ------------------------------------------------------------------ scare markers

    private void markers(double from, double to) {
        for (double[] m : coaster.markers) {
            if (m[0] > from && m[0] <= to) scare((int) m[1], m[0]);
        }
    }

    private void scare(int type, double at) {
        Spline sp = coaster.spline;
        Vector pos = sp.pos(at), t = sp.tangent(at);
        Vector right = t.clone().crossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 1e-6) right = new Vector(1, 0, 0);
        right.normalize();
        World w = coaster.world;
        List<Player> riders = riders();
        Location side = pos.clone().add(right.clone().multiply(2.2)).toLocation(w);
        side.setDirection(right.clone().multiply(-1));
        switch (type) {
            case 0 -> popUp(side, Zombie.class, Sound.ENTITY_ZOMBIE_AMBIENT);
            case 1 -> popUp(side, Skeleton.class, Sound.ENTITY_SKELETON_AMBIENT);
            case 2 -> popUp(side, Spider.class, Sound.ENTITY_SPIDER_AMBIENT);
            case 3 -> popUp(side.add(0, 1, 0), Vex.class, Sound.ENTITY_VEX_CHARGE);
            case 4 -> {
                Location front = pos.clone().add(t.clone().multiply(2.5)).toLocation(w);
                front.setDirection(t.clone().multiply(-1));
                popUp(front, Zombie.class, Sound.ENTITY_GHAST_SCREAM);
            }
            case 5 -> {
                for (Player p : riders) p.playSound(p, Sound.ENTITY_GHAST_SCREAM, 1f, 0.6f);
            }
            case 6 -> {
                for (Player p : riders) p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0, false, false));
            }
            case 7 -> {
                w.spawnParticle(Particle.LARGE_SMOKE, pos.toLocation(w), 80, 2, 1, 2, 0.01);
                for (Player p : riders) p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 100, 0, false, false));
            }
            case 8 -> w.strikeLightningEffect(side);
            case 9 -> {
                for (Player p : riders) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 80, 0, false, false));
                    p.playSound(p, Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 0.8f);
                }
            }
            case 10 -> pause = 80;
            default -> { }
        }
    }

    private <T extends Mob> void popUp(Location at, Class<T> type, Sound sound) {
        T mob = at.getWorld().spawn(at, type, m -> {
            m.setAI(false);
            m.setInvulnerable(true);
            m.setPersistent(false);
            m.setRemoveWhenFarAway(true);
            m.setSilent(true);
            m.setCollidable(false);
        });
        at.getWorld().playSound(at, sound, 1.4f, 0.7f);
        Bukkit.getScheduler().runTaskLater(plugin.host, mob::remove, 50L);
    }
}
