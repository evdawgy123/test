package com.evdawgy.egp;

import io.papermc.paper.advancement.AdvancementDisplay;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wither;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.time.LocalDate;
import java.util.*;

/** Memories: hall of fame, server timeline, time capsules and friendship stats. */
final class Memories implements Listener {
    private final EGPPlugin plugin;
    private final YamlConfiguration timeline, friends;
    private boolean dirty;

    Memories(EGPPlugin plugin) {
        this.plugin = plugin;
        timeline = Util.load(plugin, "timeline.yml");
        friends = Util.load(plugin, "friendship.yml");

        Items.block("time_capsule", Material.BARREL, "Time Capsule", NamedTextColor.LIGHT_PURPLE,
                "Place it, fill it, then look at it: /capsule seal <days>", "Nobody can open it until then.");
        Items.recipe("time_capsule", 1, new String[]{"ICI", "IBI", "III"}, "iron around a clock (top) and a barrel (middle)",
                'I', Material.IRON_INGOT, 'C', Material.CLOCK, 'B', Material.BARREL);
        plugin.blocks.placeable.put("time_capsule", "capsule");
        plugin.blocks.placed.put("capsule", (p, s) -> {
            plugin.blocks.label(Blocks.blockOf(s), net.kyori.adventure.text.Component.text("Time Capsule (open)", NamedTextColor.LIGHT_PURPLE));
            EGPPlugin.msg(p, "Fill the capsule, then look at it and type /capsule seal <days>.", NamedTextColor.GREEN);
        });
        plugin.blocks.clicks.put("capsule", this::clickCapsule);
        plugin.blocks.canBreak.put("capsule", (p, s) -> !locked(s) && Blocks.isOwner(p, s));

        plugin.cmd("timeline", this::timelineCmd);
        plugin.cmd("halloffame", this::hallOfFame);
        plugin.cmd("friendstats", this::friendStats);
        plugin.cmd("capsule", this::capsuleCmd);
        plugin.every(20, this::together);
        plugin.every(20 * 60, this::save);
    }

    // ------------------------------------------------------------------ timeline

    void log(String text) {
        List<String> list = new ArrayList<>(timeline.getStringList("events"));
        list.add(Util.today() + " - " + text);
        while (list.size() > 1000) list.remove(0);
        timeline.set("events", list);
        Util.save(plugin, timeline, "timeline.yml");
    }

    List<String> events() {
        return timeline.getStringList("events");
    }

    private void timelineCmd(Player p, String[] a) {
        if (a.length >= 2 && a[0].equalsIgnoreCase("add")) {
            log(p.getName() + ": " + Util.join(a, 1));
            EGPPlugin.msg(p, "Added to the server timeline.", NamedTextColor.GREEN);
            return;
        }
        List<String> list = events();
        int page = a.length > 0 ? (int) Util.parseLong(a[0], 1) : 1;
        int per = 8, pages = Math.max(1, (list.size() + per - 1) / per);
        page = Math.max(1, Math.min(pages, page));
        EGPPlugin.msg(p, "Server timeline (page " + page + "/" + pages + ", newest first). /timeline add <memory>", NamedTextColor.GOLD);
        for (int i = list.size() - 1 - (page - 1) * per; i >= 0 && i > list.size() - 1 - page * per; i--) {
            EGPPlugin.msg(p, " " + list.get(i), NamedTextColor.WHITE);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (!e.getPlayer().hasPlayedBefore()) log(e.getPlayer().getName() + " joined the server for the first time");
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent e) {
        AdvancementDisplay d = e.getAdvancement().getDisplay();
        if (d == null || !d.doesAnnounceToChat()) return;
        if (d.frame() == AdvancementDisplay.Frame.CHALLENGE || d.frame() == AdvancementDisplay.Frame.GOAL) {
            log(e.getPlayer().getName() + " got \"" + Util.plain(d.title()) + "\"");
        }
    }

    @EventHandler
    public void onBoss(EntityDeathEvent e) {
        Player k = e.getEntity().getKiller();
        if (k == null) return;
        if (e.getEntity() instanceof EnderDragon) log(k.getName() + " killed the Ender Dragon!");
        if (e.getEntity() instanceof Wither) log(k.getName() + " killed the Wither!");
    }

    // ------------------------------------------------------------------ friendship

    private static String pair(UUID a, UUID b) {
        return a.compareTo(b) < 0 ? a + "_" + b : b + "_" + a;
    }

    void stat(Player a, Player b, String what) {
        String k = pair(a.getUniqueId(), b.getUniqueId()) + "." + what;
        friends.set(k, friends.getLong(k) + 1);
        dirty = true;
    }

    long total(UUID who, String what) {
        long n = 0;
        for (String k : friends.getKeys(false)) if (k.contains(who.toString())) n += friends.getLong(k + "." + what);
        return n;
    }

    private void together() {
        double range = plugin.getConfig().getDouble("party.range", 16);
        List<Player> list = new ArrayList<>(Bukkit.getOnlinePlayers());
        for (int i = 0; i < list.size(); i++) {
            for (int j = i + 1; j < list.size(); j++) {
                Player a = list.get(i), b = list.get(j);
                if (!a.getWorld().equals(b.getWorld()) || a.getLocation().distanceSquared(b.getLocation()) > range * range) continue;
                String k = pair(a.getUniqueId(), b.getUniqueId()) + ".seconds";
                friends.set(k, friends.getLong(k) + 1);
                dirty = true;
            }
        }
    }

    static String time(long seconds) {
        long h = seconds / 3600, m = (seconds % 3600) / 60;
        return h > 0 ? h + "h " + m + "m" : m + "m";
    }

    List<String> friendLines(UUID me) {
        List<Map.Entry<String, ConfigurationSection>> list = new ArrayList<>();
        for (String k : friends.getKeys(false)) {
            if (!k.contains(me.toString())) continue;
            ConfigurationSection s = friends.getConfigurationSection(k);
            if (s != null) list.add(Map.entry(k, s));
        }
        list.sort((x, y) -> Long.compare(y.getValue().getLong("seconds"), x.getValue().getLong("seconds")));
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, ConfigurationSection> e : list) {
            String[] ids = e.getKey().split("_");
            UUID other = UUID.fromString(ids[0].equals(me.toString()) ? ids[1] : ids[0]);
            ConfigurationSection s = e.getValue();
            out.add(Bukkit.getOfflinePlayer(other).getName() + ": " + time(s.getLong("seconds")) + " together, "
                    + s.getLong("hugs") + " hugs, " + s.getLong("highfives") + " high fives, " + s.getLong("gifts") + " gifts");
        }
        return out;
    }

    private void friendStats(Player p, String[] a) {
        OfflinePlayer who = a.length > 0 ? Bukkit.getOfflinePlayerIfCached(a[0]) : p;
        if (who == null) {
            EGPPlugin.msg(p, "Unknown player.", NamedTextColor.RED);
            return;
        }
        List<String> lines = friendLines(who.getUniqueId());
        EGPPlugin.msg(p, who.getName() + "'s friends:", NamedTextColor.LIGHT_PURPLE);
        if (lines.isEmpty()) EGPPlugin.msg(p, " No friendship stats yet - go hang out!", NamedTextColor.GRAY);
        for (int i = 0; i < Math.min(10, lines.size()); i++) EGPPlugin.msg(p, " " + lines.get(i), NamedTextColor.WHITE);
    }

    void save() {
        if (!dirty) return;
        Util.save(plugin, friends, "friendship.yml");
        dirty = false;
    }

    // ------------------------------------------------------------------ hall of fame

    private void top(Player p, String title, Map<String, Long> values, java.util.function.LongFunction<String> fmt) {
        List<Map.Entry<String, Long>> list = new ArrayList<>(values.entrySet());
        list.removeIf(e -> e.getValue() <= 0);
        list.sort((x, y) -> Long.compare(y.getValue(), x.getValue()));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(3, list.size()); i++) {
            if (i > 0) b.append(", ");
            b.append(i + 1).append(". ").append(list.get(i).getKey()).append(" (").append(fmt.apply(list.get(i).getValue())).append(")");
        }
        EGPPlugin.msg(p, title + ": " + (b.isEmpty() ? "nobody yet" : b), NamedTextColor.WHITE);
    }

    private void hallOfFame(Player p, String[] a) {
        Map<String, Long> play = new HashMap<>(), kills = new HashMap<>(), deaths = new HashMap<>(), rich = new HashMap<>();
        for (OfflinePlayer o : Bukkit.getOfflinePlayers()) {
            if (o.getName() == null) continue;
            try {
                play.put(o.getName(), (long) o.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20);
                kills.put(o.getName(), (long) o.getStatistic(Statistic.MOB_KILLS));
                deaths.put(o.getName(), (long) o.getStatistic(Statistic.DEATHS));
            } catch (Exception ignored) {
            }
            rich.put(o.getName(), plugin.coins.get(o.getUniqueId()));
        }
        EGPPlugin.msg(p, "=== Hall of Fame ===", NamedTextColor.GOLD);
        top(p, "Most time played", play, Memories::time);
        top(p, "Monster slayer", kills, v -> v + " kills");
        top(p, "Most deaths", deaths, v -> v + "");
        top(p, "Richest", rich, v -> v + " coins");
        if (plugin.arcade != null) top(p, "Whack-a-Mole champ", plugin.arcade.scores(), v -> v + " pts");
        Map<String, Long> pairs = new HashMap<>();
        for (String k : friends.getKeys(false)) {
            String[] ids = k.split("_");
            if (ids.length != 2) continue;
            pairs.put(Bukkit.getOfflinePlayer(UUID.fromString(ids[0])).getName() + " & "
                    + Bukkit.getOfflinePlayer(UUID.fromString(ids[1])).getName(), friends.getLong(k + ".seconds"));
        }
        top(p, "Best friends", pairs, Memories::time);
    }

    // ------------------------------------------------------------------ time capsules

    private static boolean locked(ConfigurationSection s) {
        String until = s.getString("until");
        return until != null && LocalDate.now().isBefore(LocalDate.parse(until));
    }

    private void clickCapsule(PlayerInteractEvent e, ConfigurationSection s) {
        Player p = e.getPlayer();
        String by = Bukkit.getOfflinePlayer(Blocks.owner(s)).getName();
        if (locked(s)) {
            e.setCancelled(true);
            EGPPlugin.msg(p, "Sealed by " + by + " on " + s.getString("sealed") + ". Opens on " + s.getString("until") + ".",
                    NamedTextColor.LIGHT_PURPLE);
            return;
        }
        if (s.contains("until") && !s.getBoolean("opened")) {
            s.set("opened", true);
            plugin.blocks.dirty();
            plugin.blocks.label(Blocks.blockOf(s), net.kyori.adventure.text.Component.text("Time Capsule (opened)", NamedTextColor.LIGHT_PURPLE));
            Bukkit.broadcast(net.kyori.adventure.text.Component.text(p.getName() + " opened a time capsule sealed by " + by + " on "
                    + s.getString("sealed") + "!", NamedTextColor.LIGHT_PURPLE));
            log(p.getName() + " opened " + by + "'s time capsule from " + s.getString("sealed"));
        }
    }

    private void capsuleCmd(Player p, String[] a) {
        Block b = Util.target(p);
        ConfigurationSection s = b == null ? null : plugin.blocks.get(b);
        if (s == null || !"capsule".equals(s.getString("type"))) {
            EGPPlugin.msg(p, "Look at a Time Capsule: /capsule seal <days>", NamedTextColor.YELLOW);
            return;
        }
        if (a.length < 2 || !a[0].equalsIgnoreCase("seal")) {
            EGPPlugin.msg(p, locked(s) ? "Sealed until " + s.getString("until") + "." : "Not sealed. /capsule seal <days>", NamedTextColor.GRAY);
            return;
        }
        if (!Blocks.isOwner(p, s) || locked(s)) {
            EGPPlugin.msg(p, "You can't seal this one.", NamedTextColor.RED);
            return;
        }
        long days = Util.parseLong(a[1], -1);
        if (days < 1 || days > 3650) {
            EGPPlugin.msg(p, "Pick 1 to 3650 days.", NamedTextColor.RED);
            return;
        }
        String until = LocalDate.now().plusDays(days).toString();
        s.set("sealed", Util.today());
        s.set("until", until);
        s.set("opened", false);
        plugin.blocks.dirty();
        plugin.blocks.label(b, net.kyori.adventure.text.Component.text("Time Capsule - sealed until " + until, NamedTextColor.LIGHT_PURPLE));
        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_IRON_DOOR_CLOSE, 1f, 0.6f);
        EGPPlugin.msg(p, "Sealed until " + until + ". Nobody can open or break it before then.", NamedTextColor.LIGHT_PURPLE);
        log(p.getName() + " sealed a time capsule until " + until);
    }
}
