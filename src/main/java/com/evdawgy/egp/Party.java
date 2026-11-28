package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;

/** Automatic party: friends near each other get bonus XP. No commands needed. */
final class Party implements Listener {
    private final EGPPlugin plugin;
    private final Map<UUID, List<String>> nearby = new HashMap<>();
    private final Map<UUID, Double> leftover = new HashMap<>();

    Party(EGPPlugin plugin) {
        this.plugin = plugin;
    }

    List<String> members(Player p) {
        return nearby.getOrDefault(p.getUniqueId(), List.of());
    }

    double bonus(Player p) {
        double per = plugin.getConfig().getDouble("party.bonus-per-friend", 0.10);
        double max = plugin.getConfig().getDouble("party.max-bonus", 0.30);
        return Math.min(max, per * members(p).size());
    }

    void tick() {
        double range = plugin.getConfig().getDouble("party.range", 16);
        double r2 = range * range;
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        for (Player p : online) {
            List<String> list = new ArrayList<>();
            if (p.getGameMode() != GameMode.SPECTATOR) {
                for (Player o : online) {
                    if (o == p || o.getGameMode() == GameMode.SPECTATOR || !o.getWorld().equals(p.getWorld())) continue;
                    if (o.getLocation().distanceSquared(p.getLocation()) <= r2) list.add(o.getName());
                }
            }
            Collections.sort(list);
            List<String> before = nearby.put(p.getUniqueId(), list);
            if (!list.equals(before == null ? List.of() : before)) {
                if (list.isEmpty()) {
                    if (before != null && !before.isEmpty()) p.sendActionBar(Component.text("Party ended", NamedTextColor.GRAY));
                } else {
                    p.sendActionBar(Component.text("Party: " + String.join(", ", list) + "  (+" + Math.round(bonus(p) * 100) + "% XP)",
                            NamedTextColor.LIGHT_PURPLE));
                }
            }
        }
    }

    @EventHandler
    public void onXp(PlayerExpChangeEvent e) {
        if (e.getAmount() <= 0) return;
        double b = bonus(e.getPlayer());
        if (b <= 0) return;
        double extra = e.getAmount() * b + leftover.getOrDefault(e.getPlayer().getUniqueId(), 0.0);
        int whole = (int) Math.floor(extra);
        leftover.put(e.getPlayer().getUniqueId(), extra - whole);
        e.setAmount(e.getAmount() + whole);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        nearby.remove(e.getPlayer().getUniqueId());
        leftover.remove(e.getPlayer().getUniqueId());
    }
}
