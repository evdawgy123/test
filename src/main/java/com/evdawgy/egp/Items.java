package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/** Custom items: tagged paper wearing a vanilla model, so they can't be used as vanilla items. */
final class Items {
    static NamespacedKey KEY;
    static final List<NamespacedKey> RECIPES = new ArrayList<>();

    private Items() {}

    static void init(EGPPlugin plugin) {
        KEY = new NamespacedKey(plugin, "item");
    }

    static ItemStack phone() {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text("Phone", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Right-click to open: Homes, Friends, Party, Map Art", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        meta.setItemModel(NamespacedKey.minecraft("recovery_compass"));
        meta.setMaxStackSize(1);
        meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, "phone");
        stack.setItemMeta(meta);
        return stack;
    }

    static boolean isPhone(ItemStack s) {
        if (s == null || s.getType() != Material.PAPER || !s.hasItemMeta()) return false;
        return "phone".equals(s.getItemMeta().getPersistentDataContainer().get(KEY, PersistentDataType.STRING));
    }

    static boolean isCustom(ItemStack s) {
        return s != null && s.getType() == Material.PAPER && s.hasItemMeta()
                && s.getItemMeta().getPersistentDataContainer().has(KEY, PersistentDataType.STRING);
    }

    static boolean hasPhone(Player p) {
        for (ItemStack s : p.getInventory().getContents()) if (isPhone(s)) return true;
        return false;
    }

    static void registerPhoneRecipe(EGPPlugin plugin) {
        ShapedRecipe r = new ShapedRecipe(new NamespacedKey(plugin, "phone"), phone());
        r.shape("CGC", "CRC", "CCC");
        r.setIngredient('C', Material.COPPER_INGOT);
        r.setIngredient('G', Material.GLASS_PANE);
        r.setIngredient('R', Material.REDSTONE);
        Bukkit.addRecipe(r);
        RECIPES.add(r.getKey());
        for (Player p : Bukkit.getOnlinePlayers()) p.discoverRecipes(RECIPES);
    }

    static void unregisterRecipes() {
        for (NamespacedKey k : RECIPES) Bukkit.removeRecipe(k);
        RECIPES.clear();
    }
}
