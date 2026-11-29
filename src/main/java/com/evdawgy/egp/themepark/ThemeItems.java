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
        COASTER_TRACK("coaster_track", "Coaster Track", "minecraft:rail", 64, "Used up by the Track Planner, 1 per block of track."),
        TRACK_PLANNER("track_planner", "Track Planner", "minecraft:blaze_rod", 1, "Right-click a station to plan its track.",
                "Right-click: start/pause drawing | Sneak + right-click: undo"),
        COASTER_STATION("coaster_station", "Ride Station", "minecraft:smooth_stone", 64, "Right-click the top of a block to build a station.",
                "The track leaves the way you are facing."),
        END_STATION("end_station", "End Station", "minecraft:smooth_stone_slab", 1, "While planning: right-click a block to end the ride there.",
                "Riders get off; the train goes back on its own."),
        COASTER_CAR("coaster_car", "Coaster Car", "minecraft:red_concrete", 64, "Right-click a station: makes it a steel Roller Coaster."),
        WOODEN_CAR("wooden_car", "Wooden Coaster Car", "minecraft:oak_planks", 64, "Right-click a station: makes it a Wooden Coaster."),
        LOG_BOAT("log_boat", "Log Boat", "minecraft:oak_boat", 64, "Right-click a station: makes it a Log Flume (big splashes!)."),
        MINE_CAR("mine_car", "Mine Train Car", "minecraft:minecart", 64, "Right-click a station: makes it a Mine Train."),
        SLIDE_MAT("slide_mat", "Slide Mat", "minecraft:blue_carpet", 64, "Right-click a station: makes it a Water Slide."),
        DARK_CAR("dark_car", "Dark Ride Car", "minecraft:black_concrete", 64, "Right-click a station: makes it a slow Dark Ride.",
                "Add Scare Markers along the track."),
        GONDOLA("gondola", "Sky Ride Gondola", "minecraft:light_blue_stained_glass", 64, "Right-click a station: makes it a Sky Ride",
                "(cable cars hanging under the track)."),
        LIFT_MOTOR("lift_motor", "Lift Hill Motor", "minecraft:detector_rail", 64, "Right-click built track: pulls trains up 8 blocks of it."),
        BOOSTER("booster", "Booster", "minecraft:powered_rail", 64, "Right-click built track: speeds trains up along 8 blocks."),
        BRAKE("brake", "Brake", "minecraft:activator_rail", 64, "Right-click built track: slows trains down along 8 blocks."),
        SCARE_MARKER("scare_marker", "Scare Marker", "minecraft:carved_pumpkin", 64, "Right-click built track to add a scare there.",
                "Sneak + right-click to change which scare."),
        LOOP("loop", "Loop", "minecraft:slime_ball", 1, "While planning: right-click to add a vertical loop ahead.", "Sneak to mirror. Reusable."),
        CORKSCREW("corkscrew", "Corkscrew", "minecraft:string", 1, "While planning: right-click to add a corkscrew ahead.", "Sneak to mirror. Reusable."),
        HELIX("helix", "Helix", "minecraft:ladder", 1, "While planning: a spiral turn going down.", "Sneak to turn left. Reusable."),
        CAMELBACK("camelback", "Camelback Hill", "minecraft:feather", 1, "While planning: an airtime hill.", "Reusable."),
        BIG_DROP("big_drop", "Big Drop", "minecraft:gravel", 1, "While planning: a lift hill and a big drop.", "Reusable."),
        BANKED_TURN("banked_turn", "Turn", "minecraft:stick", 1, "While planning: a smooth 90 degree turn.", "Sneak to turn left. Reusable."),
        LAUNCH_SECTION("launch_section", "Launch Section", "minecraft:piston", 1, "While planning: a straight that launches the train.", "Reusable."),
        TICKET("ticket", "Ride Ticket", "minecraft:paper", 64, "Rides with a price take tickets. /tickets buy <n> or craft them."),
        CAROUSEL_KIT("carousel_kit", "Carousel Kit", "minecraft:saddle", 64, "Right-click flat ground (7x7) to build a carousel."),
        DROP_TOWER_KIT("drop_tower_kit", "Drop Tower Kit", "minecraft:iron_bars", 64, "Right-click the ground to build a 15-block drop tower."),
        LAUNCH_TOWER_KIT("launch_tower_kit", "Launch Tower Kit", "minecraft:firework_rocket", 64, "Right-click the ground: shoots riders up a tower."),
        TEACUPS_KIT("teacups_kit", "Teacups Kit", "minecraft:flower_pot", 64, "Right-click flat ground (9x9) to build spinning teacups."),
        SWING_KIT("swing_kit", "Swing Ride Kit", "minecraft:lead", 64, "Right-click flat ground (13x13) to build a swing ride."),
        FERRIS_KIT("ferris_kit", "Ferris Wheel Kit", "minecraft:clock", 64, "Right-click the ground. Faces the way you look (needs 17 tall)."),
        PIRATE_KIT("pirate_kit", "Pirate Ship Kit", "minecraft:oak_boat", 64, "Right-click the ground. Faces the way you look.");

        final String id, name, model;
        final int stack;
        final String[] lore;

        Kind(String id, String name, String model, int stack, String... lore) {
            this.id = id;
            this.name = name;
            this.model = model;
            this.stack = stack;
            this.lore = lore;
        }

        boolean flatRide() {
            return id.endsWith("_kit");
        }
    }

    static NamespacedKey KEY, SCARE;
    static final List<NamespacedKey> RECIPES = new ArrayList<>();

    private ThemeItems() {}

    static ItemStack create(Kind kind, int amount) {
        ItemStack stack = new ItemStack(Material.PAPER, amount);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(kind.name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        for (String line : kind.lore) lore.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("ThemePark", NamedTextColor.DARK_PURPLE).decoration(TextDecoration.ITALIC, true));
        meta.lore(lore);
        meta.setItemModel(NamespacedKey.fromString(kind.model));
        if (kind.stack != 64) meta.setMaxStackSize(kind.stack);
        meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, kind.id);
        stack.setItemMeta(meta);
        if (kind == Kind.SCARE_MARKER) setScare(stack, 0);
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

    static int scareOf(ItemStack s) {
        return Math.floorMod(s.getItemMeta().getPersistentDataContainer().getOrDefault(SCARE, PersistentDataType.INTEGER, 0), Coaster.SCARES.length);
    }

    private static void setScare(ItemStack s, int mode) {
        ItemMeta m = s.getItemMeta();
        m.getPersistentDataContainer().set(SCARE, PersistentDataType.INTEGER, mode);
        m.displayName(Component.text("Scare Marker: " + Coaster.SCARES[mode], NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        s.setItemMeta(m);
    }

    static void cycleScare(ItemStack s) {
        setScare(s, (scareOf(s) + 1) % Coaster.SCARES.length);
    }

    private static ShapedRecipe r(ThemePark plugin, Kind kind, int amount, String... shape) {
        ShapedRecipe r = new ShapedRecipe(new NamespacedKey(plugin.host, kind.id), create(kind, amount));
        r.shape(shape);
        return r;
    }

    @SuppressWarnings("unchecked")
    private static ShapedRecipe ing(ShapedRecipe r, Object... pairs) {
        for (int i = 0; i < pairs.length; i += 2) {
            char c = (Character) pairs[i];
            Object o = pairs[i + 1];
            if (o instanceof Material m) r.setIngredient(c, m);
            else if (o instanceof Tag<?> t) r.setIngredient(c, new RecipeChoice.MaterialChoice((Tag<Material>) t));
            else if (o instanceof Kind k) r.setIngredient(c, new RecipeChoice.ExactChoice(create(k, 1)));
        }
        return r;
    }

    static List<ShapedRecipe> recipes(ThemePark p) {
        List<ShapedRecipe> l = new ArrayList<>();
        Kind T = Kind.COASTER_TRACK;
        l.add(ing(r(p, Kind.COASTER_TRACK, 16, "IRI", "ISI", "IRI"), 'I', Material.IRON_INGOT, 'R', Material.RAIL, 'S', Material.STICK));
        l.add(ing(r(p, Kind.TRACK_PLANNER, 1, " C ", " R ", " S "), 'C', Material.COMPASS, 'R', Material.REDSTONE, 'S', Material.STICK));
        l.add(ing(r(p, Kind.COASTER_STATION, 1, " B ", "RRR", "SSS"), 'B', Material.STONE_BUTTON, 'R', Material.RAIL, 'S', Material.SMOOTH_STONE));
        l.add(ing(r(p, Kind.END_STATION, 1, "B B", "SSS"), 'B', Material.STONE_BUTTON, 'S', Material.SMOOTH_STONE));
        l.add(ing(r(p, Kind.COASTER_CAR, 1, "W W", "IMI"), 'W', Tag.WOOL, 'I', Material.IRON_INGOT, 'M', Material.MINECART));
        l.add(ing(r(p, Kind.WOODEN_CAR, 1, "P P", "PMP"), 'P', Tag.PLANKS, 'M', Material.MINECART));
        l.add(ing(r(p, Kind.LOG_BOAT, 1, "LBL"), 'L', Tag.LOGS, 'B', Tag.ITEMS_BOATS));
        l.add(ing(r(p, Kind.MINE_CAR, 1, "C C", "IMI"), 'C', Material.COAL, 'I', Material.IRON_INGOT, 'M', Material.MINECART));
        l.add(ing(r(p, Kind.SLIDE_MAT, 2, "WWW", "SSS"), 'W', Tag.WOOL_CARPETS, 'S', Material.SLIME_BALL));
        l.add(ing(r(p, Kind.DARK_CAR, 1, "B B", "IMI"), 'B', Material.BLACK_WOOL, 'I', Material.IRON_INGOT, 'M', Material.MINECART));
        l.add(ing(r(p, Kind.GONDOLA, 1, " I ", "GMG", "GGG"), 'I', Material.IRON_INGOT, 'G', Material.GLASS, 'M', Material.MINECART));
        l.add(ing(r(p, Kind.LIFT_MOTOR, 1, "IPI", "IRI"), 'I', Material.IRON_INGOT, 'P', Material.PISTON, 'R', Material.REDSTONE));
        l.add(ing(r(p, Kind.BOOSTER, 1, "GPG", "GRG"), 'G', Material.GOLD_INGOT, 'P', Material.PISTON, 'R', Material.REDSTONE_BLOCK));
        l.add(ing(r(p, Kind.BRAKE, 1, "SPS", "SRS"), 'S', Material.SMOOTH_STONE, 'P', Material.STICKY_PISTON, 'R', Material.REDSTONE));
        l.add(ing(r(p, Kind.SCARE_MARKER, 2, " P ", "RBR"), 'P', Material.CARVED_PUMPKIN, 'R', Material.REDSTONE, 'B', Material.BONE));
        l.add(ing(r(p, Kind.LOOP, 1, "TTT", "TXT", "TTT"), 'T', T, 'X', Material.SLIME_BALL));
        l.add(ing(r(p, Kind.CORKSCREW, 1, "TTT", "TXT", "TTT"), 'T', T, 'X', Material.STRING));
        l.add(ing(r(p, Kind.HELIX, 1, "TTT", "TXT", "TTT"), 'T', T, 'X', Material.LADDER));
        l.add(ing(r(p, Kind.CAMELBACK, 1, "TTT", "TXT", "TTT"), 'T', T, 'X', Material.FEATHER));
        l.add(ing(r(p, Kind.BIG_DROP, 1, "TTT", "TXT", "TTT"), 'T', T, 'X', Material.GRAVEL));
        l.add(ing(r(p, Kind.BANKED_TURN, 1, "TTT", "TXT", "TTT"), 'T', T, 'X', Material.STICK));
        l.add(ing(r(p, Kind.LAUNCH_SECTION, 1, "TTT", "TXT", "TTT"), 'T', T, 'X', Material.PISTON));
        l.add(ing(r(p, Kind.TICKET, 4, "PG"), 'P', Material.PAPER, 'G', Material.GOLD_NUGGET));
        l.add(ing(r(p, Kind.CAROUSEL_KIT, 1, "WWW", "FSF", "PRP"), 'W', Tag.WOOL, 'F', Tag.WOODEN_FENCES, 'S', Material.SADDLE, 'P', Tag.PLANKS, 'R', Material.REDSTONE));
        l.add(ing(r(p, Kind.DROP_TOWER_KIT, 1, "IRI", "IMI", "IPI"), 'I', Material.IRON_BLOCK, 'R', Material.REDSTONE_BLOCK, 'M', Material.MINECART, 'P', Material.PISTON));
        l.add(ing(r(p, Kind.LAUNCH_TOWER_KIT, 1, "IFI", "IMI", "IPI"), 'I', Material.IRON_BLOCK, 'F', Material.FIREWORK_ROCKET, 'M', Material.MINECART, 'P', Material.PISTON));
        l.add(ing(r(p, Kind.TEACUPS_KIT, 1, "TTT", "PRP", "SSS"), 'T', Tag.TERRACOTTA, 'P', Material.FLOWER_POT, 'R', Material.REDSTONE, 'S', Tag.WOODEN_SLABS));
        l.add(ing(r(p, Kind.SWING_KIT, 1, "WWW", "LIL", "SRS"), 'W', Tag.WOOL, 'L', Material.LEAD, 'I', Material.IRON_BLOCK, 'S', Tag.WOODEN_SLABS, 'R', Material.REDSTONE));
        l.add(ing(r(p, Kind.FERRIS_KIT, 1, "III", "IRI", "MMM"), 'I', Material.IRON_INGOT, 'R', Material.REDSTONE_BLOCK, 'M', Material.MINECART));
        l.add(ing(r(p, Kind.PIRATE_KIT, 1, "WWW", "BIB", "PRP"), 'W', Tag.WOOL, 'B', Tag.ITEMS_BOATS, 'I', Material.IRON_BLOCK, 'P', Tag.PLANKS, 'R', Material.REDSTONE));
        return l;
    }
}
