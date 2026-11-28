package com.evdawgy.egp;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.*;
import java.util.function.Predicate;

/** Titles you unlock by playing and show in chat and the tab list. */
final class Titles implements Listener {
    private final EGPPlugin plugin;
    private final YamlConfiguration yml;
    private final Map<String, Predicate<Player>> builtIn = new LinkedHashMap<>();
    private final Map<String, String> howTo = new LinkedHashMap<>();

    Titles(EGPPlugin plugin) {
        this.plugin = plugin;
        yml = Util.load(plugin, "titles.yml");
        add("Newcomer", "everyone has it", p -> true);
        add("Rich", "have 1,000 coins", p -> plugin.coins.get(p.getUniqueId()) >= 1000);
        add("Tycoon", "have 10,000 coins", p -> plugin.coins.get(p.getUniqueId()) >= 10000);
        add("Veteran", "play 24 hours", p -> p.getStatistic(Statistic.PLAY_ONE_MINUTE) >= 20 * 60 * 60 * 24);
        add("Monster Hunter", "kill 500 mobs", p -> p.getStatistic(Statistic.MOB_KILLS) >= 500);
        add("Explorer", "walk 100 km", p -> p.getStatistic(Statistic.WALK_ONE_CM) >= 10_000_000);
        add("Hugger", "give 25 hugs", p -> plugin.memories != null && plugin.memories.total(p.getUniqueId(), "hugs") >= 25);
        add("Gift Giver", "give 10 gifts", p -> plugin.memories != null && plugin.memories.total(p.getUniqueId(), "gifts") >= 10);
        add("Arcade Champ", "score 40 at Whack-a-Mole", p -> plugin.arcade != null
                && plugin.arcade.scores().getOrDefault(p.getName(), 0L) >= 40);
        add("Dragon Slayer", "kill the Ender Dragon", p -> p.getStatistic(Statistic.KILL_ENTITY, org.bukkit.entity.EntityType.ENDER_DRAGON) > 0);
        plugin.cmd("titles", this::command);
    }

    private void add(String title, String how, Predicate<Player> test) {
        builtIn.put(title, test);
        howTo.put(title, how);
    }

    void grant(UUID u, String title) {
        List<String> list = new ArrayList<>(yml.getStringList(u + ".granted"));
        if (!list.contains(title)) list.add(title);
        yml.set(u + ".granted", list);
        save();
    }

    List<String> unlocked(Player p) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Predicate<Player>> e : builtIn.entrySet()) {
            try {
                if (e.getValue().test(p)) out.add(e.getKey());
            } catch (Exception ignored) {
            }
        }
        out.addAll(yml.getStringList(p.getUniqueId() + ".granted"));
        return out;
    }

    String current(Player p) {
        String t = yml.getString(p.getUniqueId() + ".selected");
        return t != null && unlocked(p).contains(t) ? t : null;
    }

    private void command(Player p, String[] a) {
        List<String> have = unlocked(p);
        if (a.length >= 1 && a[0].equalsIgnoreCase("off")) {
            yml.set(p.getUniqueId() + ".selected", null);
            save();
            apply(p);
            EGPPlugin.msg(p, "Title hidden.", NamedTextColor.GRAY);
            return;
        }
        if (a.length >= 2 && a[0].equalsIgnoreCase("set")) {
            String want = Util.join(a, 1);
            for (String t : have) {
                if (t.equalsIgnoreCase(want)) {
                    yml.set(p.getUniqueId() + ".selected", t);
                    save();
                    apply(p);
                    EGPPlugin.msg(p, "Your title is now [" + t + "].", NamedTextColor.GOLD);
                    return;
                }
            }
            EGPPlugin.msg(p, "You haven't unlocked that one.", NamedTextColor.RED);
            return;
        }
        EGPPlugin.msg(p, "Titles (/titles set <title>, /titles off):", NamedTextColor.GOLD);
        for (String t : howTo.keySet()) {
            EGPPlugin.msg(p, (have.contains(t) ? " [x] " : " [ ] ") + t + " - " + howTo.get(t), have.contains(t) ? NamedTextColor.GREEN : NamedTextColor.GRAY);
        }
        for (String t : yml.getStringList(p.getUniqueId() + ".granted")) EGPPlugin.msg(p, " [x] " + t + " - special", NamedTextColor.LIGHT_PURPLE);
    }

    void apply(Player p) {
        String t = current(p);
        p.playerListName(t == null ? null : Component.text("[" + t + "] ", NamedTextColor.GOLD).append(Component.text(p.getName())));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        apply(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        String t = yml.getString(e.getPlayer().getUniqueId() + ".selected");
        if (t == null) return;
        Component tag = Component.text("[" + t + "] ", NamedTextColor.GOLD);
        e.renderer((source, name, message, viewer) -> tag.append(Component.text("<")).append(name).append(Component.text("> ")).append(message));
    }

    void save() {
        Util.save(plugin, yml, "titles.yml");
    }

    String unused() {
        return Bukkit.getName();
    }
}
