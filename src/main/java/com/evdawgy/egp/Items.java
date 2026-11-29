package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/**
 * Custom items. Most are tagged paper wearing a vanilla model (so they can't be used as the vanilla item);
 * block-like ones (mailbox, shop...) are the real block with a tag so they can be placed.
 */
final class Items {
    record Def(String id, Material base, String name, NamedTextColor color, String model, int stack, String[] lore) {}

    static NamespacedKey KEY;
    static EGPPlugin plugin;
    static final Map<String, Def> DEFS = new LinkedHashMap<>();
    static final List<NamespacedKey> RECIPES = new ArrayList<>();
    static final List<String> RECIPE_HELP = new ArrayList<>();
    /** Extra changes applied when an item is made (armor colours, stats...). */
    static final Map<String, java.util.function.Consumer<ItemMeta>> META = new HashMap<>();

    private Items() {}

    static void init(EGPPlugin p) {
        plugin = p;
        KEY = new NamespacedKey(p, "item");
    }

    /** A paper-based item that looks like {@code model}. */
    static void def(String id, String name, NamedTextColor color, String model, int stack, String... lore) {
        DEFS.put(id, new Def(id, Material.PAPER, name, color, model, stack, lore));
    }

    /** Any base material, optionally wearing another item's look. */
    static void full(String id, Material base, String model, String name, NamedTextColor color, int stack, String... lore) {
        DEFS.put(id, new Def(id, base, name, color, model, stack, lore));
    }

    /** A real, placeable block item. */
    static void block(String id, Material base, String name, NamedTextColor color, String... lore) {
        DEFS.put(id, new Def(id, base, name, color, null, 64, lore));
    }

    static ItemStack make(String id, int amount) {
        Def d = DEFS.get(id);
        if (d == null) throw new IllegalArgumentException("Unknown item " + id);
        ItemStack s = new ItemStack(d.base, amount);
        ItemMeta meta = s.getItemMeta();
        meta.displayName(Util.text(d.name, d.color));
        List<Component> lore = new ArrayList<>();
        for (String l : d.lore) lore.add(Util.text(l, NamedTextColor.GRAY));
        lore.add(Util.text("Evdawgy's Great Plugin", NamedTextColor.DARK_PURPLE));
        meta.lore(lore);
        if (d.model != null) meta.setItemModel(NamespacedKey.fromString(d.model));
        if (d.stack != 64) meta.setMaxStackSize(d.stack);
        meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, d.id);
        java.util.function.Consumer<ItemMeta> extra = META.get(d.id);
        if (extra != null) extra.accept(meta);
        s.setItemMeta(meta);
        return s;
    }

    static String id(ItemStack s) {
        if (s == null || s.getType().isAir() || !s.hasItemMeta()) return null;
        return s.getItemMeta().getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
    }

    static boolean is(ItemStack s, String id) {
        return id.equals(id(s));
    }

    static boolean isCustom(ItemStack s) {
        return id(s) != null;
    }

    static int count(Player p, String id) {
        int n = 0;
        for (ItemStack s : p.getInventory().getContents()) if (is(s, id)) n += s.getAmount();
        return n;
    }

    static boolean take(Player p, String id, int amount) {
        if (p.getGameMode() == org.bukkit.GameMode.CREATIVE) return true;
        if (count(p, id) < amount) return false;
        for (ItemStack s : p.getInventory().getContents()) {
            if (amount <= 0) break;
            if (!is(s, id)) continue;
            int t = Math.min(amount, s.getAmount());
            s.setAmount(s.getAmount() - t);
            amount -= t;
        }
        return true;
    }

    /** Shaped recipe. Ingredients: char then Material, Tag&lt;Material&gt; or a custom item id. */
    @SuppressWarnings("unchecked")
    static void recipe(String id, int amount, String[] shape, String help, Object... ing) {
        NamespacedKey key = new NamespacedKey(plugin, id);
        ShapedRecipe r = new ShapedRecipe(key, make(id, amount));
        r.shape(shape);
        for (int i = 0; i < ing.length; i += 2) {
            char c = (Character) ing[i];
            Object o = ing[i + 1];
            if (o instanceof Material m) r.setIngredient(c, m);
            else if (o instanceof Tag<?> t) r.setIngredient(c, new RecipeChoice.MaterialChoice((Tag<Material>) t));
            else if (o instanceof String custom) r.setIngredient(c, new RecipeChoice.ExactChoice(make(custom, 1)));
        }
        Bukkit.removeRecipe(key);
        Bukkit.addRecipe(r);
        RECIPES.add(key);
        RECIPE_HELP.add(DEFS.get(id).name + ": " + help);
    }

    static void unregisterRecipes() {
        for (NamespacedKey k : RECIPES) Bukkit.removeRecipe(k);
        RECIPES.clear();
    }

    // Phone ------------------------------------------------------------------

    static void registerPhone() {
        def("phone", "Phone", NamedTextColor.AQUA, "minecraft:recovery_compass", 1, "Right-click to open your apps");
        recipe("phone", 1, new String[]{"CGC", "CRC", "CCC"}, "copper ingots around a glass pane (top) and redstone (middle)",
                'C', Material.COPPER_INGOT, 'G', Material.GLASS_PANE, 'R', Material.REDSTONE);
    }

    static ItemStack phone() {
        return make("phone", 1);
    }

    static boolean isPhone(ItemStack s) {
        return is(s, "phone");
    }

    static boolean hasPhone(Player p) {
        return p.getGameMode() == org.bukkit.GameMode.CREATIVE || count(p, "phone") > 0;
    }
}
