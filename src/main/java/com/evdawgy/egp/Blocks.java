package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;

/**
 * Remembers special placed blocks (mailboxes, doorbells, shops, guestbooks, time capsules, radios, jukeboxes
 * with custom discs) and routes clicks/breaks to their module.
 */
final class Blocks implements Listener {
    private final EGPPlugin plugin;
    private YamlConfiguration yml;
    private boolean dirty;
    final NamespacedKey labelKey;

    /** custom item id -> block type it creates when placed */
    final Map<String, String> placeable = new HashMap<>();
    /** type -> right-click handler */
    final Map<String, BiConsumer<PlayerInteractEvent, ConfigurationSection>> clicks = new HashMap<>();
    /** type -> "may this player break it?" (null = owner/admin only) */
    final Map<String, BiPredicate<Player, ConfigurationSection>> canBreak = new HashMap<>();
    /** type -> called after the block is broken/removed */
    final Map<String, BiConsumer<Block, ConfigurationSection>> broken = new HashMap<>();
    /** type -> called after placed */
    final Map<String, BiConsumer<Player, ConfigurationSection>> placed = new HashMap<>();
    private final Map<String, String> pendingDrop = new HashMap<>();

    Blocks(EGPPlugin plugin) {
        this.plugin = plugin;
        this.labelKey = new NamespacedKey(plugin, "label");
        yml = Util.load(plugin, "blocks.yml");
        plugin.every(20 * 30, this::save);
    }

    ConfigurationSection get(Block b) {
        return yml.getConfigurationSection(Util.key(b));
    }

    ConfigurationSection create(Block b, String type, UUID owner) {
        ConfigurationSection s = yml.createSection(Util.key(b));
        s.set("type", type);
        if (owner != null) s.set("owner", owner.toString());
        s.set("placed", Util.today());
        dirty();
        return s;
    }

    void remove(Block b) {
        yml.set(Util.key(b), null);
        removeLabel(b);
        dirty();
    }

    List<ConfigurationSection> all(String type) {
        List<ConfigurationSection> out = new ArrayList<>();
        for (String k : yml.getKeys(false)) {
            ConfigurationSection s = yml.getConfigurationSection(k);
            if (s != null && type.equals(s.getString("type"))) out.add(s);
        }
        return out;
    }

    static Block blockOf(ConfigurationSection s) {
        return Util.block(s.getName());
    }

    static UUID owner(ConfigurationSection s) {
        String o = s.getString("owner");
        return o == null ? null : UUID.fromString(o);
    }

    static boolean isOwner(Player p, ConfigurationSection s) {
        return p.getUniqueId().equals(owner(s)) || p.hasPermission("egp.admin");
    }

    void dirty() {
        dirty = true;
    }

    void save() {
        if (!dirty) return;
        Util.save(plugin, yml, "blocks.yml");
        dirty = false;
    }

    // ------------------------------------------------------------------ floating labels

    void label(Block b, Component text) {
        removeLabel(b);
        Location at = b.getLocation().add(0.5, 1.35, 0.5);
        b.getWorld().spawn(at, TextDisplay.class, t -> {
            t.text(text);
            t.setBillboard(Display.Billboard.CENTER);
            t.setViewRange(0.4f);
            t.setPersistent(true);
            t.getPersistentDataContainer().set(labelKey, PersistentDataType.STRING, Util.key(b));
        });
    }

    void removeLabel(Block b) {
        String k = Util.key(b);
        for (Entity e : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 1.3, 0.5), 1, 1.5, 1)) {
            if (k.equals(e.getPersistentDataContainer().get(labelKey, PersistentDataType.STRING))) e.remove();
        }
    }

    // ------------------------------------------------------------------ events

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        String id = Items.id(e.getItemInHand());
        String type = id == null ? null : placeable.get(id);
        if (type == null) return;
        ConfigurationSection s = create(e.getBlockPlaced(), type, e.getPlayer().getUniqueId());
        s.set("item", id);
        BiConsumer<Player, ConfigurationSection> h = placed.get(type);
        if (h != null) h.accept(e.getPlayer(), s);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        ConfigurationSection s = get(e.getBlock());
        if (s == null) return;
        String type = s.getString("type", "");
        BiPredicate<Player, ConfigurationSection> rule = canBreak.get(type);
        boolean ok = rule != null ? rule.test(e.getPlayer(), s) : (owner(s) == null || isOwner(e.getPlayer(), s));
        if (!ok) {
            e.setCancelled(true);
            return;
        }
        String item = s.getString("item");
        if (item != null) pendingDrop.put(Util.key(e.getBlock()), item);
        BiConsumer<Block, ConfigurationSection> h = broken.get(type);
        if (h != null) h.accept(e.getBlock(), s);
        remove(e.getBlock());
    }

    /** Give back the custom item instead of the plain vanilla block. */
    @EventHandler
    public void onDrop(BlockDropItemEvent e) {
        String id = pendingDrop.remove(Util.key(e.getBlock()));
        if (id == null) return;
        org.bukkit.Material base = Items.DEFS.get(id).base();
        for (Item it : e.getItems()) {
            if (it.getItemStack().getType() == base) {
                it.setItemStack(Items.make(id, 1));
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> get(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> get(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (get(e.getBlock()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent e) {
        for (Block b : e.getBlocks()) if (get(b) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonPull(BlockPistonRetractEvent e) {
        for (Block b : e.getBlocks()) if (get(b) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        ConfigurationSection s = get(e.getClickedBlock());
        if (s == null) return;
        BiConsumer<PlayerInteractEvent, ConfigurationSection> h = clicks.get(s.getString("type", ""));
        if (h == null) return;
        // If the main-hand click was handled, don't let the off hand open the block too.
        if (e.getHand() != EquipmentSlot.HAND) {
            e.setCancelled(true);
            return;
        }
        h.accept(e, s);
    }

    @EventHandler
    public void onLabelLoad(org.bukkit.event.world.EntitiesLoadEvent e) {
        for (Entity ent : e.getEntities()) {
            String k = ent.getPersistentDataContainer().get(labelKey, PersistentDataType.STRING);
            if (k != null && yml.getConfigurationSection(k) == null) ent.remove();
        }
    }
}
