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
        Menu m = new Menu("Phone", 4);
        int[] slot = {10};
        java.util.function.BiConsumer<ItemStack, Consumer<ClickType>> app = (icon, action) -> {
            if (slot[0] % 9 == 8) slot[0] += 2;
            m.button(slot[0]++, icon, action);
        };
        if (plugin.homes != null) {
            app.accept(icon(Material.RED_BED, "Homes", NamedTextColor.RED, "Teleport to your homes"), c -> openHomes(p));
            app.accept(icon(Material.PLAYER_HEAD, "Friends", NamedTextColor.AQUA, "Teleport to friends or bring them to you"), c -> openFriends(p));
            app.accept(icon(Material.RECOVERY_COMPASS, "Back", NamedTextColor.YELLOW, "Return to before your last teleport/death"), c -> run(p, "back"));
            app.accept(icon(Material.COMPASS, "Spawn", NamedTextColor.GREEN, "Teleport to spawn"), c -> run(p, "spawn"));
        }
        if (plugin.party != null) {
            List<String> members = plugin.party.members(p);
            app.accept(icon(Material.EXPERIENCE_BOTTLE, "Party", NamedTextColor.LIGHT_PURPLE,
                    members.isEmpty() ? "Nobody nearby - stand near friends for bonus XP" : "With: " + String.join(", ", members),
                    "Bonus XP: +" + Math.round(plugin.party.bonus(p) * 100) + "%"), c -> { });
        }
        app.accept(icon(Material.GOLD_NUGGET, "Wallet", NamedTextColor.GOLD, "You have " + plugin.coins.get(p.getUniqueId()) + " coins",
                "Click: richest players"), c -> run(p, "coins top"));
        if (plugin.jobs != null) {
            List<String> jobs = plugin.jobs.jobsOf(p);
            app.accept(icon(Material.IRON_PICKAXE, "Jobs", NamedTextColor.GOLD, "Yours: " + (jobs.isEmpty() ? "none" : String.join(", ", jobs)),
                    "Click to see all jobs"), c -> openJobs(p));
        }
        if (plugin.economy != null) {
            app.accept(icon(Material.WRITABLE_BOOK, "Favors Board", NamedTextColor.AQUA, "Help friends for coins"), c -> run(p, "favor"));
            app.accept(icon(Material.SKELETON_SKULL, "Bounties", NamedTextColor.RED, "Who's wanted"), c -> run(p, "bounty"));
        }
        if (plugin.mail != null) {
            app.accept(icon(Material.PAPER, "Mail", NamedTextColor.YELLOW, plugin.mail.inbox(p.getUniqueId()).size() + " thing(s) in your mailbox",
                    "/mail <player> <message> sends a letter"), c -> run(p, "mail"));
        }
        if (plugin.memories != null) {
            app.accept(icon(Material.GOLDEN_HELMET, "Hall of Fame", NamedTextColor.GOLD, "Server leaderboards"), c -> run(p, "halloffame"));
            app.accept(icon(Material.CLOCK, "Timeline", NamedTextColor.WHITE, "The server's history"), c -> run(p, "timeline"));
            app.accept(icon(Material.POPPY, "Friendships", NamedTextColor.LIGHT_PURPLE, "Time together, hugs, gifts"), c -> run(p, "friendstats"));
        }
        if (plugin.pets != null) app.accept(icon(Material.LEAD, "Pet", NamedTextColor.GOLD, "Click: call your pet"), c -> run(p, "pet call"));
        if (plugin.titles != null) app.accept(icon(Material.NAME_TAG, "Titles", NamedTextColor.GOLD, "Unlock and pick a title"), c -> run(p, "titles"));
        if (plugin.seasons != null) app.accept(icon(Material.OAK_SAPLING, "Season: " + plugin.seasons.current(), NamedTextColor.GREEN,
                plugin.seasons.effect(), plugin.seasons.daysLeft() + " day(s) left"), c -> { });
        if (plugin.photo != null) app.accept(icon(Material.SPYGLASS, "Photo Mode", NamedTextColor.AQUA, "Free camera for screenshots"), c -> {
            p.closeInventory();
            plugin.photo.toggle(p);
        });
        if (plugin.mapArt != null) {
            app.accept(icon(Material.FILLED_MAP, "Map Art", NamedTextColor.GOLD, "/mapart <image link> <width> <height>",
                    "Costs width x height empty maps"), c -> {
                p.closeInventory();
                EGPPlugin.msg(p, "Make map art: /mapart <image link> <width> <height> (uses width x height empty maps).", NamedTextColor.GOLD);
            });
        }
        app.accept(icon(Material.CRAFTING_TABLE, "Recipes", NamedTextColor.WHITE, "How to craft everything"), c -> {
            p.closeInventory();
            for (String h : Items.RECIPE_HELP) EGPPlugin.msg(p, h, NamedTextColor.GRAY);
            EGPPlugin.msg(p, "Theme park parts: /coaster recipes", NamedTextColor.GRAY);
        });
        p.openInventory(m.inv);
    }

    private void run(Player p, String command) {
        p.closeInventory();
        p.performCommand(command);
    }

    private void openJobs(Player p) {
        Menu m = new Menu("Phone > Jobs", 2);
        List<String> mine = plugin.jobs.jobsOf(p);
        int slot = 0;
        for (String job : Jobs.JOBS) {
            boolean has = mine.contains(job);
            m.button(slot++, icon(has ? Material.LIME_DYE : Material.GRAY_DYE, Util.pretty(job), has ? NamedTextColor.GREEN : NamedTextColor.GRAY,
                    has ? "Click to quit" : "Click to join"), c -> run(p, "jobs " + (has ? "leave " : "join ") + job));
        }
        m.button(9, icon(Material.ARROW, "Back", NamedTextColor.GRAY), c -> openHome(p));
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
}
