package com.evdawgy.egp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Random;

/**
 * Seasons cycle every few real days. Spring: crops grow faster. Summer: more fish. Autumn: bigger harvests.
 * Winter: crops grow slower.
 */
final class Seasons implements Listener {
    static final String[] NAMES = {"Spring", "Summer", "Autumn", "Winter"};
    private final EGPPlugin plugin;
    private final Random rng = new Random();
    private String last;

    Seasons(EGPPlugin plugin) {
        this.plugin = plugin;
        if (!plugin.getConfig().contains("seasons.start")) {
            plugin.getConfig().set("seasons.start", Util.today());
            plugin.saveConfig();
        }
        last = current();
        plugin.cmd("season", (p, a) -> EGPPlugin.msg(p, "It's " + current() + " (" + daysLeft() + " day(s) left). " + effect(), NamedTextColor.GREEN));
        plugin.every(20 * 60, () -> {
            String now = current();
            if (!now.equals(last)) {
                last = now;
                Bukkit.broadcast(Util.text("The season changed to " + now + "! " + effect(), NamedTextColor.GREEN));
                Api.timeline(now + " began");
            }
        });
    }

    private long days() {
        LocalDate start = LocalDate.parse(plugin.getConfig().getString("seasons.start", Util.today()));
        return ChronoUnit.DAYS.between(start, LocalDate.now());
    }

    private int length() {
        return Math.max(1, plugin.getConfig().getInt("seasons.days-per-season", 7));
    }

    String current() {
        return NAMES[(int) Math.floorMod(days() / length(), 4)];
    }

    long daysLeft() {
        return length() - Math.floorMod(days(), length());
    }

    String effect() {
        return switch (current()) {
            case "Spring" -> "Crops grow faster.";
            case "Summer" -> "Fish bite more - extra catches.";
            case "Autumn" -> "Bigger harvests.";
            default -> "Crops grow slower. Stock up!";
        };
    }

    @EventHandler(ignoreCancelled = true)
    public void onGrow(BlockGrowEvent e) {
        String s = current();
        if (s.equals("Winter") && rng.nextDouble() < 0.5) e.setCancelled(true);
        else if (s.equals("Spring") && rng.nextDouble() < 0.35 && e.getNewState().getBlockData() instanceof Ageable a
                && a.getAge() < a.getMaximumAge()) {
            a.setAge(a.getAge() + 1);
            e.getNewState().setBlockData(a);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHarvest(BlockDropItemEvent e) {
        if (!current().equals("Autumn") || !(e.getBlockState().getBlockData() instanceof Ageable a) || a.getAge() < a.getMaximumAge()) return;
        if (rng.nextDouble() > 0.3) return;
        for (Item it : e.getItems()) {
            ItemStack s = it.getItemStack();
            s.setAmount(Math.min(s.getMaxStackSize(), s.getAmount() + 1));
            it.setItemStack(s);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (current().equals("Summer") && e.getState() == PlayerFishEvent.State.CAUGHT_FISH && e.getCaught() instanceof Item it
                && rng.nextDouble() < 0.25) {
            Util.give(e.getPlayer(), it.getItemStack().clone());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> e.getPlayer().sendActionBar(
                Util.text("Season: " + current() + " - " + effect(), NamedTextColor.GREEN)), 80L);
    }
}
