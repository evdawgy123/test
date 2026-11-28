package com.evdawgy.egp.themepark;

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
                "Right-click a coaster station to add a car to its train."),
        LIFT_MOTOR("lift_motor", "Lift Hill Motor", "minecraft:detector_rail", NamedTextColor.DARK_GRAY,
                "Right-click built track: pulls trains up 8 blocks of it."),
        BOOSTER("booster", "Booster", "minecraft:powered_rail", NamedTextColor.GOLD,
                "Right-click built track: speeds trains up along 8 blocks."),
        BRAKE("brake", "Brake", "minecraft:activator_rail", NamedTextColor.RED,
                "Right-click built track: slows trains down along 8 blocks."),
        TICKET("ticket", "Ride Ticket", "minecraft:paper", NamedTextColor.YELLOW,
                "Rides with a price take tickets. /tickets buy <n> or craft them."),
        CAROUSEL_KIT("carousel_kit", "Carousel Kit", "minecraft:saddle", NamedTextColor.LIGHT_PURPLE,
                "Right-click a flat area (9x9) to build a carousel."),
        DROP_TOWER_KIT("drop_tower_kit", "Drop Tower Kit", "minecraft:iron_bars", NamedTextColor.AQUA,
                "Right-click the ground to build a 14-block drop tower.");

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
        if (kind == Kind.TICKET) meta.setItemModel(NamespacedKey.fromString("minecraft:paper"));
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

    static List<ShapedRecipe> recipes(ThemePark plugin) {
        List<ShapedRecipe> list = new ArrayList<>();

        ShapedRecipe track = new ShapedRecipe(new NamespacedKey(plugin.host, "coaster_track"), create(Kind.COASTER_TRACK, 16));
        track.shape("IRI", "ISI", "IRI");
        track.setIngredient('I', Material.IRON_INGOT);
        track.setIngredient('R', Material.RAIL);
        track.setIngredient('S', Material.STICK);
        list.add(track);

        ShapedRecipe planner = new ShapedRecipe(new NamespacedKey(plugin.host, "track_planner"), create(Kind.TRACK_PLANNER, 1));
        planner.shape(" C ", " R ", " S ");
        planner.setIngredient('C', Material.COMPASS);
        planner.setIngredient('R', Material.REDSTONE);
        planner.setIngredient('S', Material.STICK);
        list.add(planner);

        ShapedRecipe station = new ShapedRecipe(new NamespacedKey(plugin.host, "coaster_station"), create(Kind.COASTER_STATION, 1));
        station.shape(" B ", "RRR", "SSS");
        station.setIngredient('B', Material.STONE_BUTTON);
        station.setIngredient('R', Material.RAIL);
        station.setIngredient('S', Material.SMOOTH_STONE);
        list.add(station);

        ShapedRecipe car = new ShapedRecipe(new NamespacedKey(plugin.host, "coaster_car"), create(Kind.COASTER_CAR, 1));
        car.shape("W W", "IMI");
        car.setIngredient('W', new RecipeChoice.MaterialChoice(Tag.WOOL));
        car.setIngredient('I', Material.IRON_INGOT);
        car.setIngredient('M', Material.MINECART);
        list.add(car);

        ShapedRecipe lift = new ShapedRecipe(new NamespacedKey(plugin.host, "lift_motor"), create(Kind.LIFT_MOTOR, 1));
        lift.shape("IPI", "IRI");
        lift.setIngredient('I', Material.IRON_INGOT);
        lift.setIngredient('P', Material.PISTON);
        lift.setIngredient('R', Material.REDSTONE);
        list.add(lift);

        ShapedRecipe boost = new ShapedRecipe(new NamespacedKey(plugin.host, "booster"), create(Kind.BOOSTER, 1));
        boost.shape("GPG", "GRG");
        boost.setIngredient('G', Material.GOLD_INGOT);
        boost.setIngredient('P', Material.PISTON);
        boost.setIngredient('R', Material.REDSTONE_BLOCK);
        list.add(boost);

        ShapedRecipe brake = new ShapedRecipe(new NamespacedKey(plugin.host, "brake"), create(Kind.BRAKE, 1));
        brake.shape("SPS", "SRS");
        brake.setIngredient('S', Material.SMOOTH_STONE);
        brake.setIngredient('P', Material.STICKY_PISTON);
        brake.setIngredient('R', Material.REDSTONE);
        list.add(brake);

        ShapedRecipe ticket = new ShapedRecipe(new NamespacedKey(plugin.host, "ticket"), create(Kind.TICKET, 4));
        ticket.shape("PG");
        ticket.setIngredient('P', Material.PAPER);
        ticket.setIngredient('G', Material.GOLD_NUGGET);
        list.add(ticket);

        ShapedRecipe carousel = new ShapedRecipe(new NamespacedKey(plugin.host, "carousel_kit"), create(Kind.CAROUSEL_KIT, 1));
        carousel.shape("WWW", "FSF", "PRP");
        carousel.setIngredient('W', new RecipeChoice.MaterialChoice(Tag.WOOL));
        carousel.setIngredient('F', new RecipeChoice.MaterialChoice(Tag.WOODEN_FENCES));
        carousel.setIngredient('S', Material.SADDLE);
        carousel.setIngredient('P', new RecipeChoice.MaterialChoice(Tag.PLANKS));
        carousel.setIngredient('R', Material.REDSTONE);
        list.add(carousel);

        ShapedRecipe tower = new ShapedRecipe(new NamespacedKey(plugin.host, "drop_tower_kit"), create(Kind.DROP_TOWER_KIT, 1));
        tower.shape("IRI", "IMI", "IPI");
        tower.setIngredient('I', Material.IRON_BLOCK);
        tower.setIngredient('R', Material.REDSTONE_BLOCK);
        tower.setIngredient('M', Material.MINECART);
        tower.setIngredient('P', Material.PISTON);
        list.add(tower);

        return list;
    }
}
