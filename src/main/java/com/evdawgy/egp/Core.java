package com.evdawgy.egp;

import org.bukkit.Keyed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;

import java.util.Locale;

/** Recipe book unlocks and keeping custom items out of vanilla recipes. */
final class Core implements Listener {
    private final EGPPlugin plugin;

    Core(EGPPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipes(Items.RECIPES);
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        boolean custom = false;
        for (ItemStack s : e.getInventory().getMatrix()) if (Items.isCustom(s)) custom = true;
        if (!custom) return;
        Recipe r = e.getRecipe();
        if (!(r instanceof Keyed k) || !k.getKey().getNamespace().equals(plugin.getName().toLowerCase(Locale.ROOT))) {
            e.getInventory().setResult(null);
        }
    }
}
