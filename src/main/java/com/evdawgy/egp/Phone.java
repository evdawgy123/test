package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.function.Consumer;

/** The Phone: a menu of apps. Right-click the Phone item (or /phone). */
final class Phone implements Listener {
    private final EGPPlugin plugin;

    Phone(EGPPlugin plugin) {
        this.plugin = plugin;
    }

    /** A menu whose buttons run code when clicked. */
    private static final class Menu implements InventoryHolder {
        final Inventory inv;
        final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();

        Menu(String title, int rows) {
            inv = Bukkit.createInventory(this, rows * 9, Component.text(title));
        }

        void button(int slot, ItemStack icon, Consumer<ClickType> action) {
            inv.setItem(slot, icon);
            actions.put(slot, action);
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inv;
        }
    }

    private static ItemStack icon(Material m, String name, NamedTextColor color, String... lore) {
        ItemStack s = new ItemStack(m);
        ItemMeta meta = s.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        for (String line : lore) l.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        meta.lore(l);
        s.setItemMeta(meta);
        return s;
    }

    // ------------------------------------------------------------------ screens

    void openHome(Player p) {
        Menu m = new Menu("Phone", 3);
        if (plugin.homes != null) {
            m.button(10, icon(Material.RED_BED, "Homes", NamedTextColor.RED, "Teleport to your homes"), c -> openHomes(p));
            m.button(11, icon(Material.PLAYER_HEAD, "Friends", NamedTextColor.AQUA, "Teleport to friends or bring them to you"), c -> openFriends(p));
            m.button(15, icon(Material.RECOVERY_COMPASS, "Back", NamedTextColor.YELLOW, "Return to before your last teleport/death"),
                    c -> { p.closeInventory(); plugin.homes.command(p, "back", new String[0]); });
            m.button(16, icon(Material.COMPASS, "Spawn", NamedTextColor.GREEN, "Teleport to spawn"),
                    c -> { p.closeInventory(); plugin.homes.command(p, "spawn", new String[0]); });
        }
        if (plugin.party != null) {
            List<String> members = plugin.party.members(p);
            m.button(12, icon(Material.EXPERIENCE_BOTTLE, "Party", NamedTextColor.LIGHT_PURPLE,
                    members.isEmpty() ? "Nobody nearby - stand near friends for bonus XP"
                            : "With: " + String.join(", ", members),
                    "Bonus XP: +" + Math.round(plugin.party.bonus(p) * 100) + "%"), c -> { });
        }
        if (plugin.mapArt != null) {
            m.button(13, icon(Material.FILLED_MAP, "Map Art", NamedTextColor.GOLD,
                    "/mapart <image link> <width> <height>", "Costs width x height empty maps"), c -> {
                p.closeInventory();
                EGPPlugin.msg(p, "Make map art: /mapart <image link> <width> <height> (uses width x height empty maps).", NamedTextColor.GOLD);
            });
        }
        p.openInventory(m.inv);
    }

    private void openHomes(Player p) {
        Map<String, Location> homes = plugin.homes.homesOf(p);
        Menu m = new Menu("Phone > Homes", 3);
        int slot = 0;
        for (Map.Entry<String, Location> e : homes.entrySet()) {
            Location l = e.getValue();
            String name = e.getKey();
            m.button(slot++, icon(Material.LIGHT_BLUE_BED, name, NamedTextColor.AQUA,
                    l.getWorld() == null ? "?" : l.getWorld().getName() + " " + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ(),
                    "Click: teleport  |  Shift-click: delete"), c -> {
                p.closeInventory();
                if (c.isShiftClick()) plugin.homes.command(p, "delhome", new String[]{name});
                else plugin.homes.command(p, "home", new String[]{name});
            });
        }
        m.button(22, icon(Material.LIME_BED, "Set home here", NamedTextColor.GREEN,
                "Saves this spot as \"home" + (homes.size() + 1) + "\"", "(or use /sethome <name>)"), c -> {
            p.closeInventory();
            String name = homes.isEmpty() ? "home" : "home" + (homes.size() + 1);
            plugin.homes.setHome(p, name);
        });
        m.button(18, icon(Material.ARROW, "Back", NamedTextColor.GRAY), c -> openHome(p));
        p.openInventory(m.inv);
    }

    private void openFriends(Player p) {
        Menu m = new Menu("Phone > Friends", 4);
        int slot = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o == p || slot >= 27) continue;
            ItemStack head = icon(Material.PLAYER_HEAD, o.getName(), NamedTextColor.AQUA,
                    "Left-click: ask to teleport to them", "Right-click: ask them to come to you");
            SkullMeta sm = (SkullMeta) head.getItemMeta();
            sm.setOwningPlayer(o);
            head.setItemMeta(sm);
            m.button(slot++, head, c -> {
                p.closeInventory();
                plugin.homes.request(p, o, c.isRightClick());
            });
        }
        if (slot == 0) m.button(13, icon(Material.BARRIER, "Nobody else is online", NamedTextColor.GRAY), c -> { });
        m.button(27, icon(Material.ARROW, "Back", NamedTextColor.GRAY), c -> openHome(p));
        p.openInventory(m.inv);
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!Items.isPhone(e.getItem())) return;
        e.setCancelled(true);
        openHome(e.getPlayer());
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getInventory()) return;
        Consumer<ClickType> action = m.actions.get(e.getSlot());
        if (action != null) action.accept(e.getClick());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipes(Items.RECIPES);
    }

    /** Phones are paper underneath - keep them out of vanilla paper recipes. */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        boolean custom = false;
        for (ItemStack s : e.getInventory().getMatrix()) if (Items.isCustom(s)) custom = true;
        if (!custom) return;
        Recipe r = e.getRecipe();
        if (!(r instanceof org.bukkit.Keyed k) || !k.getKey().getNamespace().equals(plugin.getName().toLowerCase(Locale.ROOT))) {
            e.getInventory().setResult(null);
        }
    }
}
