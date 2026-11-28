package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/**
 * Radios and custom music discs. Audio plays through OpenAudioMc (players need the OpenAudioMc web client open).
 * Radio: place it, look at it, /radio <stream link>. Discs: hold a Blank Disc, /disc burn <link> <name>, put it in any jukebox.
 */
final class Music implements Listener {
    private final EGPPlugin plugin;
    private final NamespacedKey urlKey;
    /** block key -> players currently hearing it */
    private final Map<String, Set<UUID>> listeners = new HashMap<>();

    Music(EGPPlugin plugin) {
        this.plugin = plugin;
        urlKey = new NamespacedKey(plugin, "disc_url");
        Items.block("radio", Material.JUKEBOX, "Radio", NamedTextColor.AQUA, "Place it, look at it: /radio <stream link>");
        Items.recipe("radio", 1, new String[]{"IRI", "IJI"}, "iron around redstone (top) and a jukebox (bottom)",
                'I', Material.IRON_INGOT, 'R', Material.REDSTONE, 'J', Material.JUKEBOX);
        Items.def("blank_disc", "Blank Disc", NamedTextColor.AQUA, "minecraft:music_disc_11", 16, "Hold it: /disc burn <audio link> <name>");
        Items.def("custom_disc", "Music Disc", NamedTextColor.AQUA, "minecraft:music_disc_cat", 1, "Put it in a jukebox");
        Items.recipe("blank_disc", 2, new String[]{"FFF", "FRF", "FFF"}, "flint around redstone", 'F', Material.FLINT, 'R', Material.REDSTONE);
        plugin.blocks.placeable.put("radio", "radio");
        plugin.blocks.placed.put("radio", (p, s) -> {
            plugin.blocks.label(Blocks.blockOf(s), Component.text("Radio (off)", NamedTextColor.AQUA));
            EGPPlugin.msg(p, "Look at the radio and type /radio <stream or mp3 link>.", NamedTextColor.GREEN);
        });
        plugin.blocks.clicks.put("radio", (e, s) -> {
            e.setCancelled(true);
            EGPPlugin.msg(e.getPlayer(), s.contains("url") ? "Playing: " + s.getString("url") : "This radio is off.", NamedTextColor.AQUA);
        });
        plugin.blocks.broken.put("radio", (b, s) -> stopAll(Util.key(b)));
        plugin.blocks.clicks.put("jukebox", this::ejectDisc);
        plugin.blocks.canBreak.put("jukebox", (p, s) -> true);
        plugin.blocks.broken.put("jukebox", (b, s) -> {
            stopAll(Util.key(b));
            ItemStack disc = Util.item(s.getString("disc", ""));
            if (disc != null) b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), disc);
        });
        plugin.cmd("radio", this::radio);
        plugin.cmd("disc", this::disc);
        plugin.every(40, this::tick);
    }

    private boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("OpenAudioMc");
    }

    private static void run(String cmd) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
    }

    private static String id(String blockKey) {
        return "egp" + Integer.toHexString(blockKey.hashCode());
    }

    // ------------------------------------------------------------------ commands

    private void radio(Player p, String[] a) {
        Block b = Util.target(p);
        ConfigurationSection s = b == null ? null : plugin.blocks.get(b);
        if (s == null || !"radio".equals(s.getString("type"))) {
            EGPPlugin.msg(p, "Look at your Radio: /radio <stream link> or /radio off", NamedTextColor.YELLOW);
            return;
        }
        if (!Blocks.isOwner(p, s)) {
            EGPPlugin.msg(p, "That's not your radio.", NamedTextColor.RED);
            return;
        }
        if (!available()) EGPPlugin.msg(p, "Note: OpenAudioMc isn't installed, so nobody will hear it.", NamedTextColor.RED);
        stopAll(Util.key(b));
        if (a.length == 0 || a[0].equalsIgnoreCase("off")) {
            s.set("url", null);
            plugin.blocks.label(b, Component.text("Radio (off)", NamedTextColor.AQUA));
            EGPPlugin.msg(p, "Radio off.", NamedTextColor.GRAY);
        } else {
            s.set("url", a[0]);
            s.set("started", System.currentTimeMillis());
            plugin.blocks.label(b, Component.text("Radio (on)", NamedTextColor.AQUA));
            EGPPlugin.msg(p, "Radio on. People nearby with the OpenAudioMc client open will hear it.", NamedTextColor.GREEN);
        }
        plugin.blocks.dirty();
    }

    private void disc(Player p, String[] a) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (a.length < 3 || !a[0].equalsIgnoreCase("burn") || !Items.is(hand, "blank_disc")) {
            EGPPlugin.msg(p, "Hold a Blank Disc: /disc burn <direct audio link (mp3)> <song name>", NamedTextColor.YELLOW);
            return;
        }
        ItemStack disc = Items.make("custom_disc", 1);
        ItemMeta m = disc.getItemMeta();
        String name = Util.join(a, 2);
        m.displayName(Util.text("Music Disc: " + name, NamedTextColor.AQUA));
        m.lore(List.of(Util.text("Burned by " + p.getName(), NamedTextColor.GRAY), Util.text("Put it in a jukebox", NamedTextColor.GRAY)));
        m.getPersistentDataContainer().set(urlKey, PersistentDataType.STRING, a[1]);
        disc.setItemMeta(m);
        hand.setAmount(hand.getAmount() - 1);
        Util.give(p, disc);
        EGPPlugin.msg(p, "Burned \"" + name + "\"!", NamedTextColor.GREEN);
    }

    // ------------------------------------------------------------------ jukebox discs

    @EventHandler(priority = EventPriority.HIGH)
    public void onInsert(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block b = e.getClickedBlock();
        if (b == null || b.getType() != Material.JUKEBOX || !Items.is(e.getItem(), "custom_disc")) return;
        if (plugin.blocks.get(b) != null) return; // radios, or already has a disc
        e.setCancelled(true);
        if (b.getState() instanceof org.bukkit.block.Jukebox j && j.hasRecord()) return;
        Player p = e.getPlayer();
        ItemStack disc = e.getItem().clone();
        disc.setAmount(1);
        e.getItem().setAmount(e.getItem().getAmount() - 1);
        ConfigurationSection s = plugin.blocks.create(b, "jukebox", null);
        s.set("disc", Util.b64(disc));
        s.set("url", disc.getItemMeta().getPersistentDataContainer().get(urlKey, PersistentDataType.STRING));
        s.set("started", System.currentTimeMillis());
        s.set("once", true);
        plugin.blocks.label(b, Component.text("Now playing: " + Util.name(disc).replace("Music Disc: ", ""), NamedTextColor.AQUA));
        if (!available()) EGPPlugin.msg(p, "OpenAudioMc isn't installed, so nobody will hear it.", NamedTextColor.RED);
    }

    private void ejectDisc(PlayerInteractEvent e, ConfigurationSection s) {
        e.setCancelled(true);
        Block b = e.getClickedBlock();
        stopAll(Util.key(b));
        ItemStack disc = Util.item(s.getString("disc", ""));
        plugin.blocks.remove(b);
        if (disc != null) Util.give(e.getPlayer(), disc);
    }

    // ------------------------------------------------------------------ playback

    private void stopAll(String key) {
        Set<UUID> set = listeners.remove(key);
        if (set == null || !available()) return;
        for (UUID u : set) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) run("oa stop " + p.getName() + " " + id(key));
        }
    }

    private void tick() {
        if (!available()) return;
        int radius = plugin.getConfig().getInt("media.radio-radius", 24);
        List<ConfigurationSection> sources = new ArrayList<>(plugin.blocks.all("radio"));
        sources.addAll(plugin.blocks.all("jukebox"));
        for (ConfigurationSection s : sources) {
            String url = s.getString("url");
            if (url == null) continue;
            Block b = Blocks.blockOf(s);
            if (b == null) continue;
            String key = s.getName();
            Set<UUID> set = listeners.computeIfAbsent(key, k -> new HashSet<>());
            Location c = b.getLocation().add(0.5, 0.5, 0.5);
            boolean loop = !s.getBoolean("once");
            long elapsed = System.currentTimeMillis() - s.getLong("started");
            for (Player p : Bukkit.getOnlinePlayers()) {
                boolean near = p.getWorld().equals(b.getWorld()) && p.getLocation().distanceSquared(c) <= radius * radius;
                if (near && set.add(p.getUniqueId())) {
                    run("oa play " + p.getName() + " " + url + " {\"id\":\"" + id(key) + "\",\"startAtMillis\":" + (loop ? 0 : elapsed)
                            + ",\"fadeTime\":800,\"loop\":" + loop + "}");
                } else if (!near && set.remove(p.getUniqueId())) {
                    run("oa stop " + p.getName() + " " + id(key));
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        for (Set<UUID> s : listeners.values()) s.remove(e.getPlayer().getUniqueId());
    }
}
