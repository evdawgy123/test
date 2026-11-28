package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.jetbrains.annotations.NotNull;

import java.util.*;

/** Mailboxes (send items and letters to friends, even offline) and doorbells. */
final class Mail implements Listener {
    private final EGPPlugin plugin;
    private final YamlConfiguration yml;
    private final Map<String, Long> rang = new HashMap<>();
    private final Map<UUID, Box> openInbox = new HashMap<>();

    private static final class Box implements InventoryHolder {
        final Inventory inv;
        final UUID owner;
        final boolean inbox;

        Box(UUID owner, boolean inbox, String title, int size) {
            this.owner = owner;
            this.inbox = inbox;
            inv = Bukkit.createInventory(this, size, Component.text(title));
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inv;
        }
    }

    Mail(EGPPlugin plugin) {
        this.plugin = plugin;
        yml = Util.load(plugin, "mail.yml");

        Items.block("mailbox", Material.BARREL, "Mailbox", NamedTextColor.YELLOW,
                "Place it outside your house.", "Friends drop items in; you open it to collect.");
        Items.recipe("mailbox", 1, new String[]{" I ", "IBI", " F "}, "iron around a barrel, fence below",
                'I', Material.IRON_INGOT, 'B', Material.BARREL, 'F', Tag.WOODEN_FENCES);
        Items.block("doorbell", Material.STONE_BUTTON, "Doorbell", NamedTextColor.YELLOW,
                "Place by your door. Rings you wherever you are.");
        Items.recipe("doorbell", 2, new String[]{"B", "N"}, "a button on top of a note block",
                'B', Tag.BUTTONS, 'N', Material.NOTE_BLOCK);

        Blocks blocks = plugin.blocks;
        blocks.placeable.put("mailbox", "mailbox");
        blocks.placeable.put("doorbell", "doorbell");
        blocks.placed.put("mailbox", (p, s) -> {
            blocks.label(Blocks.blockOf(s), Component.text(p.getName() + "'s Mailbox", NamedTextColor.YELLOW));
            EGPPlugin.msg(p, "Mailbox placed! Friends right-click it to send you items; you right-click it to collect.", NamedTextColor.GREEN);
        });
        blocks.placed.put("doorbell", (p, s) -> EGPPlugin.msg(p, "Doorbell placed. You'll hear it wherever you are.", NamedTextColor.GREEN));
        blocks.clicks.put("mailbox", this::clickMailbox);
        blocks.clicks.put("doorbell", this::ring);

        plugin.cmd("mail", this::command);
    }

    // ------------------------------------------------------------------ storage

    List<ItemStack> inbox(UUID u) {
        return Util.items(yml.getStringList(u.toString()));
    }

    void setInbox(UUID u, List<ItemStack> items) {
        yml.set(u.toString(), Util.b64(items));
    }

    /** Puts items in a player's mailbox. Returns what didn't fit. */
    List<ItemStack> deliver(UUID to, List<ItemStack> items) {
        List<ItemStack> left = new ArrayList<>();
        Box open = openInbox.get(to);
        if (open != null) {
            for (ItemStack s : items) if (!Util.isAir(s)) left.addAll(open.inv.addItem(s).values());
        } else {
            List<ItemStack> box = inbox(to);
            for (ItemStack s : items) {
                if (Util.isAir(s)) continue;
                if (box.size() < 54) box.add(s);
                else left.add(s);
            }
            setInbox(to, box);
            save();
        }
        Player o = Bukkit.getPlayer(to);
        if (o != null && left.size() < items.size()) {
            o.playSound(o, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.6f);
            EGPPlugin.msg(o, "You've got mail!", NamedTextColor.YELLOW);
        }
        return left;
    }

    void save() {
        Util.save(plugin, yml, "mail.yml");
    }

    // ------------------------------------------------------------------ mailbox

    private void clickMailbox(PlayerInteractEvent e, ConfigurationSection s) {
        e.setCancelled(true);
        Player p = e.getPlayer();
        UUID owner = Blocks.owner(s);
        if (owner == null) return;
        if (p.getUniqueId().equals(owner)) {
            Box box = new Box(owner, true, "Your mail", 54);
            for (ItemStack i : inbox(owner)) box.inv.addItem(i);
            p.openInventory(box.inv);
            openInbox.put(owner, box);
        } else {
            String name = Bukkit.getOfflinePlayer(owner).getName();
            Box box = new Box(owner, false, "Send to " + name + " (close to send)", 27);
            p.openInventory(box.inv);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Box box) || !(e.getPlayer() instanceof Player p)) return;
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack i : box.inv.getContents()) if (!Util.isAir(i)) items.add(i);
        if (box.inbox) {
            openInbox.remove(box.owner, box);
            setInbox(box.owner, items);
            save();
            return;
        }
        if (items.isEmpty()) return;
        List<ItemStack> left = deliver(box.owner, items);
        for (ItemStack i : left) Util.give(p, i);
        String name = Bukkit.getOfflinePlayer(box.owner).getName();
        if (left.isEmpty()) EGPPlugin.msg(p, "Sent " + items.size() + " stack(s) to " + name + ".", NamedTextColor.GREEN);
        else EGPPlugin.msg(p, name + "'s mailbox is full - some items were returned.", NamedTextColor.YELLOW);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        int n = inbox(e.getPlayer().getUniqueId()).size();
        if (n > 0) {
            Bukkit.getScheduler().runTaskLater(plugin, () ->
                    EGPPlugin.msg(e.getPlayer(), "You have " + n + " thing(s) in your mailbox.", NamedTextColor.YELLOW), 60L);
        }
    }

    private void command(Player p, String[] a) {
        if (a.length >= 2) {
            OfflinePlayer to = Bukkit.getOfflinePlayerIfCached(a[0]);
            if (to == null) {
                EGPPlugin.msg(p, "Unknown player.", NamedTextColor.RED);
                return;
            }
            ItemStack letter = new ItemStack(Material.WRITTEN_BOOK);
            BookMeta m = (BookMeta) letter.getItemMeta();
            m.setTitle("Letter from " + p.getName());
            m.setAuthor(p.getName());
            m.addPages(Component.text(Util.join(a, 1)));
            letter.setItemMeta(m);
            if (!deliver(to.getUniqueId(), List.of(letter)).isEmpty()) {
                EGPPlugin.msg(p, to.getName() + "'s mailbox is full.", NamedTextColor.RED);
                return;
            }
            EGPPlugin.msg(p, "Letter sent to " + to.getName() + ".", NamedTextColor.GREEN);
            return;
        }
        if (a.length == 1 && a[0].equalsIgnoreCase("open")) {
            if (plugin.getConfig().getBoolean("mail.open-anywhere", false) || p.hasPermission("egp.admin")) {
                Box box = new Box(p.getUniqueId(), true, "Your mail", 54);
                for (ItemStack i : inbox(p.getUniqueId())) box.inv.addItem(i);
                p.openInventory(box.inv);
                openInbox.put(p.getUniqueId(), box);
            } else {
                EGPPlugin.msg(p, "Open your mail at your Mailbox.", NamedTextColor.YELLOW);
            }
            return;
        }
        EGPPlugin.msg(p, "/mail <player> <message> sends a letter. Items: right-click their Mailbox. You have "
                + inbox(p.getUniqueId()).size() + " thing(s) waiting.", NamedTextColor.YELLOW);
    }

    // ------------------------------------------------------------------ doorbell

    private void ring(PlayerInteractEvent e, ConfigurationSection s) {
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        long now = System.currentTimeMillis();
        String k = Util.key(b);
        if (now - rang.getOrDefault(k, 0L) < 3000) return;
        rang.put(k, now);
        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_BELL_USE, 1f, 1.3f);
        UUID owner = Blocks.owner(s);
        Player o = owner == null ? null : Bukkit.getPlayer(owner);
        if (o == null || o == p) return;
        o.playSound(o, Sound.BLOCK_BELL_USE, 1f, 1.3f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> o.playSound(o, Sound.BLOCK_BELL_USE, 1f, 1.0f), 6L);
        o.showTitle(net.kyori.adventure.title.Title.title(Component.text("Ding dong!", NamedTextColor.YELLOW),
                Component.text(p.getName() + " is at your door", NamedTextColor.WHITE)));
        EGPPlugin.msg(o, p.getName() + " rang your doorbell at " + b.getX() + " " + b.getY() + " " + b.getZ() + ".", NamedTextColor.YELLOW);
        EGPPlugin.msg(p, "Ding dong! " + o.getName() + " was notified.", NamedTextColor.GRAY);
    }
}
