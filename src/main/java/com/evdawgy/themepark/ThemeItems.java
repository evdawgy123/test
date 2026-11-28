package com.evdawgy.themepark;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Every ThemePark item is a tagged paper item wearing a vanilla model, so it can't be placed or used
 * as a vanilla block. Each has a crafting recipe that shows up in the recipe book.
 */
final class ThemeItems {
    enum Kind {
        COASTER_TRACK("coaster_track", "Coaster Track", "minecraft:rail", NamedTextColor.GRAY,
                "Laid by a Track Planner. 1 piece per block of track."),
        TRACK_PLANNER("track_planner", "Track Planner", "minecraft:blaze_rod", NamedTextColor.GOLD,
                "Right-click a coaster station to start or finish planning.",
                "Right-click: add point  |  Sneak + right-click: undo"),
        COASTER_STATION("coaster_station", "Coaster Station", "minecraft:smooth_stone", NamedTextColor.AQUA,
                "Right-click the top of a block to build a station.",
                "The track leaves the way you are facing."),
        COASTER_CAR("coaster_car", "Coaster Car", "minecraft:red_concrete", NamedTextColor.RED,
                "Right-click a coaster station to add a car to its train.");

        final String id, name, model;
        final NamedTextColor color;
        final String[] lore;

        Kind(String id, String name, String model, NamedTextColor color, String... lore) {
            this.id = id;
            this.name = name;
            this.model = model;
            this.color = color;
            this.lore = lore;
        }
    }

    static NamespacedKey KEY;
    static final List<NamespacedKey> RECIPES = new ArrayList<>();

    private ThemeItems() {}

    static ItemStack create(Kind kind, int amount) {
        ItemStack stack = new ItemStack(Material.PAPER, amount);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(kind.name, kind.color).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        for (String line : kind.lore) {
            lore.add(Component.text(line, NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
        }
        lore.add(Component.text("ThemePark", NamedTextColor.DARK_PURPLE).decoration(TextDecoration.ITALIC, true));
        meta.lore(lore);
        meta.setItemModel(NamespacedKey.fromString(kind.model));
        if (kind == Kind.TRACK_PLANNER) meta.setMaxStackSize(1);
        meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, kind.id);
        stack.setItemMeta(meta);
        return stack;
    }

    @Nullable
    static Kind kindOf(@Nullable ItemStack stack) {
        if (stack == null || stack.getType() != Material.PAPER || !stack.hasItemMeta()) return null;
        String id = stack.getItemMeta().getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        if (id == null) return null;
        for (Kind k : Kind.values()) if (k.id.equals(id)) return k;
        return null;
    }

    static List<ShapedRecipe> recipes(ThemeParkPlugin plugin) {
        List<ShapedRecipe> list = new ArrayList<>();

        ShapedRecipe track = new ShapedRecipe(new NamespacedKey(plugin, "coaster_track"), create(Kind.COASTER_TRACK, 16));
        track.shape("IRI", "ISI", "IRI");
        track.setIngredient('I', Material.IRON_INGOT);
        track.setIngredient('R', Material.RAIL);
        track.setIngredient('S', Material.STICK);
        list.add(track);

        ShapedRecipe planner = new ShapedRecipe(new NamespacedKey(plugin, "track_planner"), create(Kind.TRACK_PLANNER, 1));
        planner.shape(" C ", " R ", " S ");
        planner.setIngredient('C', Material.COMPASS);
        planner.setIngredient('R', Material.REDSTONE);
        planner.setIngredient('S', Material.STICK);
        list.add(planner);

        ShapedRecipe station = new ShapedRecipe(new NamespacedKey(plugin, "coaster_station"), create(Kind.COASTER_STATION, 1));
        station.shape(" B ", "RRR", "SSS");
        station.setIngredient('B', Material.STONE_BUTTON);
        station.setIngredient('R', Material.RAIL);
        station.setIngredient('S', Material.SMOOTH_STONE);
        list.add(station);

        ShapedRecipe car = new ShapedRecipe(new NamespacedKey(plugin, "coaster_car"), create(Kind.COASTER_CAR, 1));
        car.shape("W W", "IMI");
        car.setIngredient('W', new RecipeChoice.MaterialChoice(Tag.WOOL));
        car.setIngredient('I', Material.IRON_INGOT);
        car.setIngredient('M', Material.MINECART);
        list.add(car);

        return list;
    }
}
