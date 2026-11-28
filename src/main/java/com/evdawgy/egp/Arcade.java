package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.util.*;

/** Arcade machines: Whack-a-Mole (high scores) and Slots (bet coins). */
final class Arcade implements Listener {
    private final EGPPlugin plugin;
    private final YamlConfiguration yml;
    private final Random rng = new Random();

    private abstract static class Screen implements InventoryHolder {
        Inventory inv;
        BukkitTask task;

        @Override
        public @NotNull Inventory getInventory() {
            return inv;
        }

        boolean cancelOnClose;

        abstract void click(Player p, int slot);

        void tick() {}
    }

    Arcade(EGPPlugin plugin) {
        this.plugin = plugin;
        yml = Util.load(plugin, "arcade.yml");
        Items.def("arcade", "Arcade Machine", NamedTextColor.LIGHT_PURPLE, "minecraft:jukebox", 64, "Right-click a floor to place.", "Owner: punch to pick up");
        Items.recipe("arcade", 1, new String[]{"GGG", "RNR", "PPP"}, "glass panes, redstone-note block-redstone, planks",
                'G', Material.GLASS_PANE, 'R', Material.REDSTONE, 'N', Material.NOTE_BLOCK, 'P', Tag.PLANKS);
        plugin.furniture.kinds.put("arcade", new Furniture.Kind("arcade", List.of(
                new Furniture.Part(Material.BLACK_CONCRETE, 0.05f, 0, 0.1f, 0.9f, 1.8f, 0.8f),
                new Furniture.Part(Material.SEA_LANTERN, 0.15f, 1.05f, 0.88f, 0.7f, 0.5f, 0.04f),
                new Furniture.Part(Material.RED_CONCRETE, 0.25f, 0.85f, 0.9f, 0.12f, 0.08f, 0.12f),
                new Furniture.Part(Material.LIME_CONCRETE, 0.6f, 0.85f, 0.9f, 0.12f, 0.08f, 0.12f),
                new Furniture.Part(Material.PURPLE_CONCRETE, 0.05f, 1.6f, 0.9f, 0.9f, 0.2f, 0.02f)), 0, 1.9f));
        plugin.furniture.clickHandlers.put("arcade", (p, i) -> menu(p));
        plugin.cmd("arcade", (p, a) -> {
            if (p.hasPermission("egp.admin")) menu(p);
            else EGPPlugin.msg(p, "Find an Arcade Machine and right-click it!", NamedTextColor.YELLOW);
        });
    }

    Map<String, Long> scores() {
        Map<String, Long> out = new HashMap<>();
        for (String k : yml.getKeys(false)) out.put(Bukkit.getOfflinePlayer(UUID.fromString(k)).getName(), yml.getLong(k));
        return out;
    }

    void save() {
        Util.save(plugin, yml, "arcade.yml");
    }

    // ------------------------------------------------------------------ menu

    private void menu(Player p) {
        long cost = plugin.getConfig().getLong("arcade.slots-cost", 5);
        Screen s = new Screen() {
            @Override
            void click(Player pl, int slot) {
                if (slot == 11) mole(pl);
                if (slot == 15) slots(pl);
            }
        };
        s.inv = Bukkit.createInventory(s, 27, Component.text("Arcade"));
        s.inv.setItem(11, Util.icon(Material.GREEN_WOOL, "Whack-a-Mole", NamedTextColor.GREEN, "Click the moles! 30 seconds.",
                "Your best: " + yml.getLong(p.getUniqueId().toString())));
        s.inv.setItem(15, Util.icon(Material.GOLD_BLOCK, "Slots", NamedTextColor.GOLD, cost + " coins a spin",
                "3 of a kind: 10x, 2 of a kind: 2x"));
        p.openInventory(s.inv);
    }

    // ------------------------------------------------------------------ whack-a-mole

    private void mole(Player p) {
        Screen s = new Screen() {
            int score, ticks;
            final Map<Integer, Integer> moles = new HashMap<>();

            @Override
            void click(Player pl, int slot) {
                if (moles.remove(slot) != null) {
                    score++;
                    inv.setItem(slot, null);
                    pl.playSound(pl, Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.6f);
                } else if (slot >= 0 && slot < 45) {
                    score = Math.max(0, score - 1);
                    pl.playSound(pl, Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.6f);
                }
                inv.setItem(49, Util.icon(Material.CLOCK, "Score: " + score, NamedTextColor.YELLOW));
            }

            @Override
            void tick() {
                ticks += 2;
                moles.replaceAll((k, v) -> v - 2);
                moles.entrySet().removeIf(en -> {
                    if (en.getValue() <= 0) {
                        inv.setItem(en.getKey(), null);
                        return true;
                    }
                    return false;
                });
                int every = Math.max(4, 14 - ticks / 60);
                if (ticks % every == 0) {
                    int slot = rng.nextInt(45);
                    moles.put(slot, 18);
                    inv.setItem(slot, Util.icon(Material.LIME_WOOL, "WHACK!", NamedTextColor.GREEN));
                }
                if (ticks >= 600) finish();
            }

            void finish() {
                task.cancel();
                Player pl = (Player) inv.getViewers().stream().findFirst().orElse(null);
                if (pl == null) return;
                String k = pl.getUniqueId().toString();
                boolean best = score > yml.getLong(k);
                if (best) {
                    yml.set(k, score);
                    save();
                }
                pl.closeInventory();
                EGPPlugin.msg(pl, "Time! Score: " + score + (best ? " - new personal best!" : ""), NamedTextColor.GOLD);
                pl.playSound(pl, best ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
            }
        };
        s.inv = Bukkit.createInventory(s, 54, Component.text("Whack-a-Mole"));
        s.inv.setItem(49, Util.icon(Material.CLOCK, "Score: 0", NamedTextColor.YELLOW));
        p.openInventory(s.inv);
        s.cancelOnClose = true;
        s.task = Bukkit.getScheduler().runTaskTimer(plugin, s::tick, 2L, 2L);
    }

    // ------------------------------------------------------------------ slots

    private static final Material[] REELS = {Material.APPLE, Material.GOLD_INGOT, Material.DIAMOND, Material.EMERALD, Material.COAL};

    private void slots(Player p) {
        long cost = plugin.getConfig().getLong("arcade.slots-cost", 5);
        Screen s = new Screen() {
            boolean spinning;

            @Override
            void click(Player pl, int slot) {
                if (slot != 22 || spinning) return;
                if (!plugin.coins.take(pl, cost)) return;
                spinning = true;
                Material[] result = new Material[3];
                final int[] t = {0};
                task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                    t[0]++;
                    for (int r = 0; r < 3; r++) {
                        if (t[0] < 10 + r * 6) {
                            result[r] = REELS[rng.nextInt(REELS.length)];
                            inv.setItem(11 + r * 2, new ItemStack(result[r]));
                        }
                    }
                    pl.playSound(pl, Sound.BLOCK_NOTE_BLOCK_HAT, 0.5f, 1.5f);
                    if (t[0] >= 22) {
                        task.cancel();
                        spinning = false;
                        long win = 0;
                        if (result[0] == result[1] && result[1] == result[2]) win = cost * 10;
                        else if (result[0] == result[1] || result[1] == result[2] || result[0] == result[2]) win = cost * 2;
                        if (win > 0) {
                            plugin.coins.add(pl.getUniqueId(), win);
                            pl.playSound(pl, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                            EGPPlugin.msg(pl, "You won " + win + " coins!", NamedTextColor.GOLD);
                        } else {
                            EGPPlugin.msg(pl, "No luck.", NamedTextColor.GRAY);
                        }
                    }
                }, 2L, 2L);
            }
        };
        s.inv = Bukkit.createInventory(s, 27, Component.text("Slots - " + cost + " coins"));
        for (int r = 0; r < 3; r++) s.inv.setItem(11 + r * 2, new ItemStack(REELS[r]));
        s.inv.setItem(22, Util.icon(Material.LEVER, "SPIN (" + cost + " coins)", NamedTextColor.GOLD));
        p.openInventory(s.inv);
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Screen s)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() == e.getInventory() && e.getWhoClicked() instanceof Player p) {
            Bukkit.getScheduler().runTask(plugin, () -> s.click(p, e.getSlot()));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Screen) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Screen s && s.cancelOnClose && s.task != null) s.task.cancel();
    }
}
