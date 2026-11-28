package com.evdawgy.egp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.metadata.MetadataValue;

import java.util.*;

/**
 * VR gestures (needs Vivecraft-Spigot-Extension): wave a hand above your head to wave at people,
 * and touch raised hands with another VR player to high-five.
 */
final class Gestures implements Listener {
    private final EGPPlugin plugin;
    private final Map<UUID, Deque<double[]>> history = new HashMap<>();
    private final Map<UUID, Long> lastWave = new HashMap<>();

    Gestures(EGPPlugin plugin) {
        this.plugin = plugin;
        plugin.every(2, this::tick);
    }

    private static Location loc(Player p, String key) {
        for (MetadataValue v : p.getMetadata(key)) {
            if (v.getOwningPlugin() != null && v.getOwningPlugin().getName().equals("Vivecraft-Spigot-Extension")
                    && v.value() instanceof Location l) return l.clone();
        }
        return null;
    }

    private void tick() {
        List<Player> vr = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location head = loc(p, "head.pos");
            if (head == null) continue;
            vr.add(p);
            for (String hand : new String[]{"righthand.pos", "lefthand.pos"}) {
                Location h = loc(p, hand);
                if (h == null || h.getY() < head.getY() + 0.05) continue;
                // sideways position of the hand relative to the head
                double rad = Math.toRadians(head.getYaw());
                double side = (h.getX() - head.getX()) * Math.cos(rad) + (h.getZ() - head.getZ()) * Math.sin(rad);
                Deque<double[]> d = history.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
                d.addLast(new double[]{now, side});
                while (!d.isEmpty() && now - d.peekFirst()[0] > 1500) d.removeFirst();
                if (swings(d) >= 3 && now - lastWave.getOrDefault(p.getUniqueId(), 0L) > 4000) {
                    lastWave.put(p.getUniqueId(), now);
                    d.clear();
                    wave(p, h);
                }
            }
        }
        if (plugin.social == null) return;
        for (int i = 0; i < vr.size(); i++) {
            for (int j = i + 1; j < vr.size(); j++) {
                Player a = vr.get(i), b = vr.get(j);
                if (!a.getWorld().equals(b.getWorld())) continue;
                if (handsMeet(a, b)) plugin.social.highFive(a, b);
            }
        }
    }

    private static int swings(Deque<double[]> d) {
        int n = 0;
        double lastDir = 0, prev = Double.NaN;
        for (double[] s : d) {
            if (!Double.isNaN(prev)) {
                double delta = s[1] - prev;
                if (Math.abs(delta) > 0.04) {
                    double dir = Math.signum(delta);
                    if (lastDir != 0 && dir != lastDir) n++;
                    lastDir = dir;
                }
            }
            prev = s[1];
        }
        return n;
    }

    private void wave(Player p, Location hand) {
        p.getWorld().spawnParticle(Particle.NOTE, hand.clone().add(0, 0.3, 0), 3, 0.2, 0.1, 0.2, 0);
        for (Player o : p.getWorld().getPlayers()) {
            if (o != p && o.getLocation().distanceSquared(p.getLocation()) < 32 * 32) {
                o.sendActionBar(Util.text(p.getName() + " waves at you!", NamedTextColor.AQUA));
            }
        }
    }

    private static boolean handsMeet(Player a, Player b) {
        Location ha = loc(a, "head.pos"), hb = loc(b, "head.pos");
        if (ha == null || hb == null) return false;
        for (String x : new String[]{"righthand.pos", "lefthand.pos"}) {
            Location la = loc(a, x);
            if (la == null || la.getY() < ha.getY() - 0.2) continue;
            for (String y : new String[]{"righthand.pos", "lefthand.pos"}) {
                Location lb = loc(b, y);
                if (lb == null || lb.getY() < hb.getY() - 0.2) continue;
                if (la.distanceSquared(lb) < 0.3 * 0.3) return true;
            }
        }
        return false;
    }
}
