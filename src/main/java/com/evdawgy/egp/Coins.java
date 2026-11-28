package com.evdawgy.egp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.*;

/** The server currency. Earned from jobs, shops, bounties, favors and rides. */
final class Coins {
    private final EGPPlugin plugin;
    private final Map<UUID, Long> bal = new HashMap<>();
    private boolean dirty;

    Coins(EGPPlugin plugin) {
        this.plugin = plugin;
        YamlConfiguration yml = Util.load(plugin, "coins.yml");
        for (String k : yml.getKeys(false)) bal.put(UUID.fromString(k), yml.getLong(k));
        plugin.every(20 * 60, this::save);
        plugin.cmd("coins", (p, a) -> {
            if (a.length > 0 && a[0].equalsIgnoreCase("top")) top(p);
            else EGPPlugin.msg(p, "You have " + get(p.getUniqueId()) + " coins. (/pay <player> <amount>, /coins top)", NamedTextColor.GOLD);
        });
        plugin.cmd("pay", (p, a) -> {
            if (a.length < 2) {
                EGPPlugin.msg(p, "Usage: /pay <player> <amount>", NamedTextColor.YELLOW);
                return;
            }
            OfflinePlayer to = Bukkit.getOfflinePlayerIfCached(a[0]);
            long n = Util.parseLong(a[1], -1);
            if (to == null || to.getUniqueId().equals(p.getUniqueId())) {
                EGPPlugin.msg(p, "Unknown player.", NamedTextColor.RED);
                return;
            }
            if (n <= 0) {
                EGPPlugin.msg(p, "Amount must be a positive number.", NamedTextColor.RED);
                return;
            }
            if (!take(p, n)) return;
            add(to.getUniqueId(), n);
            EGPPlugin.msg(p, "Paid " + to.getName() + " " + n + " coins.", NamedTextColor.GREEN);
            Player op = to.getPlayer();
            if (op != null) EGPPlugin.msg(op, p.getName() + " paid you " + n + " coins.", NamedTextColor.GOLD);
        });
    }

    long get(UUID u) {
        return bal.getOrDefault(u, 0L);
    }

    void add(UUID u, long n) {
        bal.merge(u, n, Long::sum);
        dirty = true;
    }

    /** Takes coins, telling the player if they can't afford it. Creative/admin isn't free - coins are coins. */
    boolean take(Player p, long n) {
        if (n <= 0) return true;
        if (get(p.getUniqueId()) < n) {
            EGPPlugin.msg(p, "You need " + n + " coins (you have " + get(p.getUniqueId()) + ").", NamedTextColor.RED);
            return false;
        }
        add(p.getUniqueId(), -n);
        return true;
    }

    Map<UUID, Long> all() {
        return bal;
    }

    private void top(Player p) {
        List<Map.Entry<UUID, Long>> list = new ArrayList<>(bal.entrySet());
        list.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        EGPPlugin.msg(p, "Richest players:", NamedTextColor.GOLD);
        for (int i = 0; i < Math.min(10, list.size()); i++) {
            String name = Bukkit.getOfflinePlayer(list.get(i).getKey()).getName();
            EGPPlugin.msg(p, " " + (i + 1) + ". " + name + " - " + list.get(i).getValue(), NamedTextColor.YELLOW);
        }
    }

    void save() {
        if (!dirty) return;
        YamlConfiguration yml = new YamlConfiguration();
        bal.forEach((k, v) -> yml.set(k.toString(), v));
        Util.save(plugin, yml, "coins.yml");
        dirty = false;
    }
}
