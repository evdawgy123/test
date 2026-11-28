package com.evdawgy.egp.themepark;

import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * A train of cars running on a coaster's spline. Physics: gravity along the slope, air drag,
 * a launch at the station and brakes on the way back in.
 */
final class Train {
    static final double CAR_SPACING = 1.7;
    static final double BRAKE_ZONE = 7;

    enum State { STOPPED, RUNNING }

    private final ThemePark plugin;
    private final Coaster coaster;
    final List<BlockDisplay> cars = new ArrayList<>();
    State state = State.STOPPED;
    double s; // position of the front car along the track (blocks)
    double v; // speed (blocks per tick)
    private int ticks;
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

    void spawn() {
        remove();
        if (coaster.spline == null) return;
        BlockData body = Material.RED_CONCRETE.createBlockData();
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
        Vector pos = coaster.spline.pos(s - i * CAR_SPACING).add(new Vector(0, 0.05, 0));
        Location l = pos.toLocation(coaster.world);
        l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    private void place() {
        for (int i = 0; i < cars.size(); i++) {
            BlockDisplay car = cars.get(i);
            double cs = s - i * CAR_SPACING;
            Quaternionf q = Coaster.orientation(coaster.spline.tangent(cs));
            car.teleport(carLocation(i), TeleportFlag.EntityState.RETAIN_PASSENGERS);
            car.setTransformationMatrix(new Matrix4f().rotate(q).translate(-0.45f, -0.05f, -0.75f).scale(0.9f, 0.5f, 1.5f));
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
        return plugin.getConfig().getDouble("coaster.max-speed", 40) / 20.0;
    }

    /** One physics step. Returns false when the train has come back to rest in the station. */
    private boolean step(double[] state) {
        double pos = state[0], vel = state[1];
        Spline sp = coaster.spline;
        vel += -g() * sp.slope(pos) - drag() * vel * Math.abs(vel);
        if (pos < launchLength()) vel = Math.max(vel, launchSpeed());
        vel = Math.max(-maxSpeed(), Math.min(maxSpeed(), vel));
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
        if (pos > sp.length - BRAKE_ZONE) vel = Math.max(0.06, vel * 0.88);
        pos += vel;
        state[0] = pos;
        state[1] = vel;
        return !(pos >= sp.length || pos < 0);
    }

    /**
     * Simulates a full run. Returns null if the train makes it round, or the place it would stall.
     */
    Location simulate() {
        double[] st = {0, 0};
        Spline sp = coaster.spline;
        for (int t = 0; t < 20 * 600; t++) {
            if (!step(st)) return null;
            if (st[0] > launchLength() && st[0] < sp.length - BRAKE_ZONE && st[1] < 0.02) {
                return sp.pos(st[0]).toLocation(coaster.world);
            }
        }
        return sp.pos(st[0]).toLocation(coaster.world);
    }

    void launch() {
        state = State.RUNNING;
        s = 0;
        v = launchSpeed();
        ticks = 0;
    }

    void tick() {
        if (state != State.RUNNING || coaster.spline == null) return;
        double[] st = {s, v};
        boolean running = step(st);
        s = st[0];
        v = st[1];
        if (!running) {
            s = 0;
            v = 0;
            state = State.STOPPED;
            for (Player p : riders()) p.sendActionBar(net.kyori.adventure.text.Component.text("Ride over! Sneak to get off."));
            if (onStop != null) onStop.run();
        }
        place();
        if (ticks % 200 == 0 && state == State.RUNNING) {
            for (Player p : riders()) p.playSound(p, Sound.ITEM_ELYTRA_FLYING, SoundCategory.AMBIENT, 0.35f, 1.1f);
        }
        if (++ticks % 8 == 0 && state == State.RUNNING) {
            for (Player p : riders()) {
                p.sendActionBar(net.kyori.adventure.text.Component.text(Math.round(Math.abs(v) * 20) + " blocks/s"));
            }
        }
        if (state == State.STOPPED) {
            for (Player p : riders()) p.stopSound(Sound.ITEM_ELYTRA_FLYING);
        }
    }
}
