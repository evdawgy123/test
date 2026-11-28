package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** /sethome /home /homes /delhome /tpa /tpahere /tpaccept /tpdeny /back /spawn. Instant teleports. */
final class Homes implements Listener {
    private final EGPPlugin plugin;
    private final Map<UUID, Map<String, Location>> homes = new HashMap<>();
    private final Map<UUID, Location> backs = new HashMap<>();
    private final Map<UUID, Long> lastTeleport = new HashMap<>();
    /** target -> (requester -> request) */
    private final Map<UUID, Map<UUID, Request>> requests = new HashMap<>();

    private record Request(UUID from, boolean here, long time) {}

    Homes(EGPPlugin plugin) {
        this.plugin = plugin;
        load();
        for (String c : new String[]{"sethome", "home", "homes", "delhome", "tpa", "tpahere", "tpaccept", "tpdeny", "back", "spawn"}) {
            plugin.cmd(c, (p, a) -> command(p, c, a));
        }
    }

    // ------------------------------------------------------------------ storage

    private File file() {
        return new File(plugin.getDataFolder(), "homes.yml");
    }

    private void load() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file());
        for (String uuid : yml.getKeys(false)) {
            ConfigurationSection sec = yml.getConfigurationSection(uuid);
            if (sec == null) continue;
            Map<String, Location> map = new LinkedHashMap<>();
            for (String name : sec.getKeys(false)) {
                Location l = sec.getLocation(name);
                if (l != null) map.put(name, l);
            }
            homes.put(UUID.fromString(uuid), map);
        }
    }

    void save() {
        YamlConfiguration yml = new YamlConfiguration();
        homes.forEach((uuid, map) -> {
            ConfigurationSection sec = yml.createSection(uuid.toString());
            map.forEach(sec::set);
        });
        try {
            yml.save(file());
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't save homes.yml: " + e.getMessage());
        }
    }

    Map<String, Location> homesOf(Player p) {
        return homes.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashMap<>());
    }

    // ------------------------------------------------------------------ teleporting

    /** Checks cooldown and cost, then teleports. Returns true if it happened. */
    boolean teleport(Player p, Location to, String what) {
        if (to == null || to.getWorld() == null) {
            EGPPlugin.msg(p, "That place doesn't exist anymore.", NamedTextColor.RED);
            return false;
        }
        long cooldown = plugin.getConfig().getLong("homes.cooldown", 30) * 1000;
        Long last = lastTeleport.get(p.getUniqueId());
        if (cooldown > 0 && last != null && !p.hasPermission("egp.admin")) {
            long left = cooldown - (System.currentTimeMillis() - last);
            if (left > 0) {
                EGPPlugin.msg(p, "Teleport cooldown: " + (left / 1000 + 1) + "s left.", NamedTextColor.YELLOW);
                return false;
            }
        }
        if (!pay(p)) return false;
        backs.put(p.getUniqueId(), p.getLocation());
        p.teleportAsync(to).thenAccept(ok -> {
            if (ok) {
                lastTeleport.put(p.getUniqueId(), System.currentTimeMillis());
                p.playSound(p, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1.2f);
                EGPPlugin.msg(p, "Teleported to " + what + ".", NamedTextColor.GREEN);
            }
        });
        return true;
    }

    private boolean pay(Player p) {
        String cost = plugin.getConfig().getString("homes.cost", "none");
        if (!"ender_pearl".equalsIgnoreCase(cost) || p.getGameMode() == GameMode.CREATIVE) return true;
        if (!p.getInventory().containsAtLeast(new ItemStack(Material.ENDER_PEARL), 1)) {
            EGPPlugin.msg(p, "Teleporting costs 1 ender pearl.", NamedTextColor.RED);
            return false;
        }
        p.getInventory().removeItem(new ItemStack(Material.ENDER_PEARL, 1));
        return true;
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        backs.put(e.getPlayer().getUniqueId(), e.getPlayer().getLocation());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        requests.remove(e.getPlayer().getUniqueId());
        for (Map<UUID, Request> m : requests.values()) m.remove(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ commands

    void command(Player p, String name, String[] args) {
        switch (name) {
            case "sethome" -> setHome(p, args.length > 0 ? args[0] : "home");
            case "home" -> {
                String h = args.length > 0 ? args[0] : "home";
                Map<String, Location> map = homesOf(p);
                Location l = map.get(h.toLowerCase());
                if (l == null && args.length == 0 && map.size() == 1) l = map.values().iterator().next();
                if (l == null) {
                    EGPPlugin.msg(p, "No home called " + h + ". Your homes: " + (map.isEmpty() ? "none - use /sethome" : String.join(", ", map.keySet())), NamedTextColor.RED);
                    return;
                }
                teleport(p, l, "home " + h);
            }
            case "homes" -> listHomes(p);
            case "delhome" -> {
                if (args.length == 0) {
                    EGPPlugin.msg(p, "Usage: /delhome <name>", NamedTextColor.YELLOW);
                    return;
                }
                if (homesOf(p).remove(args[0].toLowerCase()) != null) {
                    save();
                    EGPPlugin.msg(p, "Deleted home " + args[0] + ".", NamedTextColor.YELLOW);
                } else {
                    EGPPlugin.msg(p, "No home called " + args[0] + ".", NamedTextColor.RED);
                }
            }
            case "tpa", "tpahere" -> {
                if (args.length == 0) {
                    EGPPlugin.msg(p, "Usage: /" + name + " <player>", NamedTextColor.YELLOW);
                    return;
                }
                Player t = Bukkit.getPlayerExact(args[0]);
                if (t == null) t = Bukkit.getPlayer(args[0]);
                request(p, t, name.equals("tpahere"));
            }
            case "tpaccept" -> answer(p, args.length > 0 ? args[0] : null, true);
            case "tpdeny" -> answer(p, args.length > 0 ? args[0] : null, false);
            case "back" -> {
                Location l = backs.get(p.getUniqueId());
                if (l == null) EGPPlugin.msg(p, "Nowhere to go back to yet.", NamedTextColor.YELLOW);
                else teleport(p, l, "your last location");
            }
            case "spawn" -> teleport(p, Bukkit.getWorlds().get(0).getSpawnLocation().add(0.5, 0, 0.5), "spawn");
            default -> { }
        }
    }

    void setHome(Player p, String name) {
        name = name.toLowerCase();
        Map<String, Location> map = homesOf(p);
        int max = plugin.getConfig().getInt("homes.max-homes", 3);
        if (!map.containsKey(name) && map.size() >= max && !p.hasPermission("egp.admin")) {
            EGPPlugin.msg(p, "You have the most homes allowed (" + max + "). Delete one with /delhome <name>.", NamedTextColor.RED);
            return;
        }
        map.put(name, p.getLocation());
        save();
        EGPPlugin.msg(p, "Home " + name + " set. Use /home " + name + " to come back.", NamedTextColor.GREEN);
    }

    void listHomes(Player p) {
        Map<String, Location> map = homesOf(p);
        if (map.isEmpty()) {
            EGPPlugin.msg(p, "No homes yet. Stand somewhere and use /sethome <name>.", NamedTextColor.YELLOW);
            return;
        }
        Component line = Component.text("Homes: ", NamedTextColor.GOLD);
        boolean first = true;
        for (String h : map.keySet()) {
            if (!first) line = line.append(Component.text(", ", NamedTextColor.GRAY));
            line = line.append(Component.text(h, NamedTextColor.AQUA)
                    .clickEvent(ClickEvent.runCommand("/home " + h))
                    .hoverEvent(HoverEvent.showText(Component.text("Click to teleport"))));
            first = false;
        }
        p.sendMessage(line);
    }

    void request(Player from, Player to, boolean here) {
        if (to == null || !to.isOnline()) {
            EGPPlugin.msg(from, "That player isn't online.", NamedTextColor.RED);
            return;
        }
        if (to.equals(from)) {
            EGPPlugin.msg(from, "You can't teleport to yourself.", NamedTextColor.RED);
            return;
        }
        requests.computeIfAbsent(to.getUniqueId(), k -> new LinkedHashMap<>())
                .put(from.getUniqueId(), new Request(from.getUniqueId(), here, System.currentTimeMillis()));
        EGPPlugin.msg(from, "Request sent to " + to.getName() + ".", NamedTextColor.GREEN);
        to.sendMessage(Component.text(from.getName() + (here ? " wants you to teleport to them. " : " wants to teleport to you. "), NamedTextColor.GOLD)
                .append(Component.text("[Accept]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/tpaccept " + from.getName())))
                .append(Component.text(" "))
                .append(Component.text("[Deny]", NamedTextColor.RED).clickEvent(ClickEvent.runCommand("/tpdeny " + from.getName()))));
        to.playSound(to, Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.5f);
    }

    private void answer(Player p, String fromName, boolean accept) {
        Map<UUID, Request> mine = requests.getOrDefault(p.getUniqueId(), Map.of());
        long timeout = plugin.getConfig().getLong("homes.request-timeout", 60) * 1000;
        mine.values().removeIf(r -> System.currentTimeMillis() - r.time() > timeout);
        Request req = null;
        if (fromName != null) {
            Player f = Bukkit.getPlayerExact(fromName);
            if (f != null) req = mine.get(f.getUniqueId());
        } else if (mine.size() == 1) {
            req = mine.values().iterator().next();
        } else if (mine.size() > 1) {
            EGPPlugin.msg(p, "You have several requests - use /tp" + (accept ? "accept" : "deny") + " <player>.", NamedTextColor.YELLOW);
            return;
        }
        if (req == null) {
            EGPPlugin.msg(p, "No teleport request to answer.", NamedTextColor.YELLOW);
            return;
        }
        mine.remove(req.from());
        Player from = Bukkit.getPlayer(req.from());
        if (from == null) {
            EGPPlugin.msg(p, "They went offline.", NamedTextColor.YELLOW);
            return;
        }
        if (!accept) {
            EGPPlugin.msg(p, "Denied.", NamedTextColor.GRAY);
            EGPPlugin.msg(from, p.getName() + " denied your teleport request.", NamedTextColor.RED);
            return;
        }
        if (req.here()) teleport(p, from.getLocation(), from.getName());
        else teleport(from, p.getLocation(), p.getName());
    }
}
