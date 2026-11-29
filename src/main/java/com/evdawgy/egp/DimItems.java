package com.evdawgy.egp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.*;

/** Every dimension's items: gem, armor set (with a set bonus), tools, special gadgets, foods, key, boss sigil, compass. */
final class DimItems implements Listener {
    record Dim(String id, String title, NamedTextColor color, Color armorColor, String gem, String gemModel, String set, Material keyPart) {}

    static final List<Dim> DIMS = List.of(
            new Dim("sky", "Hollow Sky", NamedTextColor.AQUA, Color.fromRGB(0x8fd3ff), "Storm Shard", "minecraft:echo_shard", "Stormsteel", Material.FEATHER),
            new Dim("sunken", "Sunken Kingdom", NamedTextColor.DARK_AQUA, Color.fromRGB(0x1f9e98), "Pearlcoral", "minecraft:prismarine_crystals", "Tidal", Material.PRISMARINE_SHARD),
            new Dim("clockwork", "Clockwork Wastes", NamedTextColor.GOLD, Color.fromRGB(0xc58b3a), "Brass Chunk", "minecraft:raw_gold", "Brass", Material.COPPER_INGOT),
            new Dim("fungal", "Fungal Deep", NamedTextColor.RED, Color.fromRGB(0xb3262b), "Mycelium Crystal", "minecraft:emerald", "Glowcap", Material.RED_MUSHROOM),
            new Dim("frozen", "Frozen Echo", NamedTextColor.WHITE, Color.fromRGB(0xdff6ff), "Aurora Crystal", "minecraft:amethyst_shard", "Glacier", Material.SNOWBALL),
            new Dim("dream", "Dreamscape", NamedTextColor.LIGHT_PURPLE, Color.fromRGB(0xff9ad5), "Stardust", "minecraft:glowstone_dust", "Dream", Material.AMETHYST_SHARD));

    static final String[] PIECES = {"helmet", "chestplate", "leggings", "boots"};
    private static final String[] SET_BONUS = {"Full set: no fall or lightning damage", "Full set: swim fast, breathe underwater",
            "Full set: Haste", "Full set: night vision", "Full set: fire immunity", "Full set: double jump"};

    private final EGPPlugin plugin;
    private final NamespacedKey tagKey, useKey;
    private final Map<String, Long> cool = new HashMap<>();
    private final Set<UUID> doubleJump = new HashSet<>();
    private final Map<UUID, Integer> jetFuel = new HashMap<>();
    private boolean chain;

    DimItems(EGPPlugin plugin) {
        this.plugin = plugin;
        tagKey = new NamespacedKey(plugin, "dim_proj");
        useKey = new NamespacedKey(plugin, "dim_use");
        for (int i = 0; i < DIMS.size(); i++) register(DIMS.get(i), i);
        specials();
        plugin.every(2, this::fastTick);
        plugin.every(20, this::slowTick);
        plugin.cmd("sell", this::sell);
    }

    static Dim dim(String id) {
        for (Dim d : DIMS) if (d.id.equals(id)) return d;
        return null;
    }

    // ------------------------------------------------------------------ registration

    private void register(Dim d, int index) {
        String p = d.id + "_";
        Items.def(p + "gem", d.gem, d.color, d.gemModel, 64, "Found in the " + d.title + ". Sells for coins (/sell).");
        Items.def(p + "key", d.title + " Key", d.color, "minecraft:trial_key", 16,
                "Build a portal frame (like a nether portal) out of " + Util.pretty(Dimensions.frame(d.id).name()),
                "then right-click the frame with this key.");
        Items.recipe(p + "key", 1, new String[]{" X ", "XEX", " X "}, "4 " + Util.pretty(d.keyPart.name()) + " around an ender pearl",
                'X', d.keyPart, 'E', Material.ENDER_PEARL);
        Items.def(p + "sigil", d.title + " Boss Sigil", d.color, "minecraft:heart_of_the_sea", 16,
                "Right-click the altar in the " + d.title + "'s arena to summon its boss.");
        Items.recipe(p + "sigil", 1, new String[]{"GGG", "GBG", "GGG"}, "8 " + d.gem + " around a gold block",
                'G', p + "gem", 'B', Material.GOLD_BLOCK);
        Items.full(p + "compass", Material.COMPASS, null, d.title + " Compass", d.color, 1, "Right-click in the " + d.title + ": points to the boss arena.");
        Items.recipe(p + "compass", 1, new String[]{" G ", "GCG", " G "}, "4 " + d.gem + " around a compass", 'G', p + "gem", 'C', Material.COMPASS);
        Items.def(p + "trophy", d.title + " Trophy", d.color, "minecraft:nether_star", 64, "Proof you beat the " + d.title + " boss. Sells for lots of coins.");

        int[] armor = {3, 8, 6, 3};
        Material[] base = {Material.LEATHER_HELMET, Material.LEATHER_CHESTPLATE, Material.LEATHER_LEGGINGS, Material.LEATHER_BOOTS};
        EquipmentSlotGroup[] slots = {EquipmentSlotGroup.HEAD, EquipmentSlotGroup.CHEST, EquipmentSlotGroup.LEGS, EquipmentSlotGroup.FEET};
        String[][] shapes = {{"GGG", "G G"}, {"G G", "GGG", "GGG"}, {"GGG", "G G", "G G"}, {"G G", "G G"}};
        for (int i = 0; i < 4; i++) {
            String id = p + PIECES[i];
            Items.full(id, base[i], null, d.set + " " + Util.pretty(PIECES[i]), d.color, 64, SET_BONUS[index]);
            int armorV = armor[i], slotIdx = i;
            Items.META.put(id, m -> {
                if (m instanceof LeatherArmorMeta lm) lm.setColor(d.armorColor);
                m.addAttributeModifier(Attribute.ARMOR, new AttributeModifier(new NamespacedKey(plugin, id + "_armor"), armorV,
                        AttributeModifier.Operation.ADD_NUMBER, slots[slotIdx]));
                m.addAttributeModifier(Attribute.ARMOR_TOUGHNESS, new AttributeModifier(new NamespacedKey(plugin, id + "_tough"), 2,
                        AttributeModifier.Operation.ADD_NUMBER, slots[slotIdx]));
                if (m instanceof Damageable dm) dm.setMaxDamage(new int[]{400, 580, 540, 470}[slotIdx]);
            });
            Items.recipe(id, 1, shapes[i], "the normal armor shape with " + d.gem, 'G', p + "gem");
        }
        Items.full(p + "sword", Material.DIAMOND_SWORD, null, d.set + " Sword", d.color, 64, "Stronger than diamond.");
        Items.META.put(p + "sword", m -> {
            m.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(new NamespacedKey(plugin, p + "sword_dmg"), 8,
                    AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
            m.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(new NamespacedKey(plugin, p + "sword_spd"), -2.4,
                    AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
            if (m instanceof Damageable dm) dm.setMaxDamage(2000);
        });
        Items.recipe(p + "sword", 1, new String[]{"G", "G", "S"}, "2 " + d.gem + " over a stick", 'G', p + "gem", 'S', Material.STICK);
        Items.full(p + "pickaxe", Material.DIAMOND_PICKAXE, null, d.set + " Pickaxe", d.color, 64,
                d.id.equals("clockwork") ? "Mines 3x3 (sneak for 1 block)" : "Mines like diamond, lasts longer.");
        Items.META.put(p + "pickaxe", m -> {
            if (m instanceof Damageable dm) dm.setMaxDamage(2000);
        });
        Items.recipe(p + "pickaxe", 1, new String[]{"GGG", " S ", " S "}, "3 " + d.gem + " over 2 sticks", 'G', p + "gem", 'S', Material.STICK);
    }

    private void specials() {
        // Hollow Sky
        Items.def("sky_glider", "Cloud Glider", NamedTextColor.AQUA, "minecraft:phantom_membrane", 1, "Hold it while falling to glide.");
        Items.recipe("sky_glider", 1, new String[]{"GGG", "MSM"}, "3 Storm Shards over membrane, stick, membrane",
                'G', "sky_gem", 'M', Material.PHANTOM_MEMBRANE, 'S', Material.STICK);
        Items.def("sky_hook", "Skyhook", NamedTextColor.AQUA, "minecraft:fishing_rod", 1, "Right-click a block up to 32 away to fly to it.");
        Items.recipe("sky_hook", 1, new String[]{"  G", " L ", "S  "}, "Storm Shard, lead, stick (diagonal)",
                'G', "sky_gem", 'L', Material.LEAD, 'S', Material.STICK);
        Items.full("sky_bow", Material.BOW, null, "Thunder Bow", NamedTextColor.AQUA, 64, "Arrows call down lightning.");
        Items.recipe("sky_bow", 1, new String[]{" GS", "G S", " GS"}, "a bow shape with Storm Shards", 'G', "sky_gem", 'S', Material.STRING);
        Items.full("sky_berry", Material.APPLE, "minecraft:sweet_berries", "Cloudberries", NamedTextColor.AQUA, 64, "Jump Boost II for 1 minute.");
        Items.recipe("sky_berry", 4, new String[]{"GA"}, "Storm Shard + apple", 'G', "sky_gem", 'A', Material.APPLE);
        Items.full("sky_bread", Material.BREAD, null, "Sky Bread", NamedTextColor.AQUA, 64, "Slow Falling for 30 seconds.");
        Items.recipe("sky_bread", 3, new String[]{"WGW"}, "wheat, Storm Shard, wheat", 'W', Material.WHEAT, 'G', "sky_gem");

        // Sunken Kingdom
        Items.full("sunken_diver", Material.TURTLE_HELMET, null, "Diver's Helmet", NamedTextColor.DARK_AQUA, 64, "Breathe and see underwater.");
        Items.recipe("sunken_diver", 1, new String[]{"GGG", "GPG"}, "Pearlcoral and a glass pane", 'G', "sunken_gem", 'P', Material.GLASS_PANE);
        Items.def("sunken_rifle", "Trident Rifle", NamedTextColor.DARK_AQUA, "minecraft:trident", 1, "Right-click to fire a fast bolt.");
        Items.recipe("sunken_rifle", 1, new String[]{"GGG", " IS"}, "3 Pearlcoral over iron and string", 'G', "sunken_gem", 'I', Material.IRON_INGOT, 'S', Material.STRING);
        Items.def("sunken_charm", "Bubble Charm", NamedTextColor.DARK_AQUA, "minecraft:heart_of_the_sea", 16, "Keep it in your inventory: saves you from drowning once.");
        Items.recipe("sunken_charm", 1, new String[]{" G ", "GKG", " G "}, "4 Pearlcoral around kelp", 'G', "sunken_gem", 'K', Material.KELP);
        Items.full("sunken_wrap", Material.DRIED_KELP, null, "Kelp Wrap", NamedTextColor.DARK_AQUA, 64, "Water Breathing for 1 minute.");
        Items.recipe("sunken_wrap", 4, new String[]{"KGK"}, "dried kelp, Pearlcoral, dried kelp", 'K', Material.DRIED_KELP, 'G', "sunken_gem");
        Items.full("sunken_soup", Material.BEETROOT_SOUP, "minecraft:rabbit_stew", "Pearl Soup", NamedTextColor.DARK_AQUA, 64, "Regeneration for 10 seconds.");
        Items.recipe("sunken_soup", 1, new String[]{"G", "F", "B"}, "Pearlcoral, cod, bowl", 'G', "sunken_gem", 'F', Material.COD, 'B', Material.BOWL);

        // Clockwork Wastes
        Items.def("clockwork_gauntlet", "Gear Gauntlet", NamedTextColor.GOLD, "minecraft:netherite_scrap", 1, "Hold it: your hits send mobs flying.");
        Items.recipe("clockwork_gauntlet", 1, new String[]{"GPG", "GIG"}, "Brass, piston, iron", 'G', "clockwork_gem", 'P', Material.PISTON, 'I', Material.IRON_INGOT);
        Items.full("clockwork_jetpack", Material.LEATHER_CHESTPLATE, "minecraft:elytra", "Jetpack", NamedTextColor.GOLD, 64,
                "Wear it. Hold jump in the air to fly up.", "Burns coal or charcoal from your inventory.");
        Items.META.put("clockwork_jetpack", m -> {
            if (m instanceof LeatherArmorMeta lm) lm.setColor(Color.fromRGB(0xc58b3a));
        });
        Items.recipe("clockwork_jetpack", 1, new String[]{"GFG", "GCG", "R R"}, "Brass, furnace, Brass / Brass, chest, Brass / redstone _ redstone",
                'G', "clockwork_gem", 'F', Material.FURNACE, 'C', Material.CHEST, 'R', Material.REDSTONE);
        Items.def("clockwork_cannon", "Steam Cannon", NamedTextColor.GOLD, "minecraft:spyglass", 1, "Right-click to fire a blast of steam.");
        Items.recipe("clockwork_cannon", 1, new String[]{"GGG", "BTG"}, "Brass, bucket, TNT", 'G', "clockwork_gem", 'B', Material.BUCKET, 'T', Material.TNT);
        Items.full("clockwork_coffee", Material.HONEY_BOTTLE, "minecraft:potion", "Copper Coffee", NamedTextColor.GOLD, 16, "Speed II for 1 minute.");
        Items.recipe("clockwork_coffee", 2, new String[]{"CGC", " B "}, "cocoa, Brass, cocoa over a glass bottle",
                'C', Material.COCOA_BEANS, 'G', "clockwork_gem", 'B', Material.GLASS_BOTTLE);
        Items.full("clockwork_biscuit", Material.COOKIE, null, "Gear Biscuit", NamedTextColor.GOLD, 64, "Haste II for 1 minute.");
        Items.recipe("clockwork_biscuit", 6, new String[]{"WGW"}, "wheat, Brass, wheat", 'W', Material.WHEAT, 'G', "clockwork_gem");

        // Fungal Deep
        Items.def("fungal_bomb", "Spore Bomb", NamedTextColor.RED, "minecraft:red_mushroom", 16, "Throw it: leaves a poison cloud.");
        Items.recipe("fungal_bomb", 4, new String[]{"MGM"}, "red mushroom, Mycelium Crystal, red mushroom",
                'M', Material.RED_MUSHROOM, 'G', "fungal_gem");
        Items.full("fungal_boots", Material.LEATHER_BOOTS, null, "Bounce Boots", NamedTextColor.RED, 64, "No fall damage, big jumps.");
        Items.META.put("fungal_boots", m -> {
            if (m instanceof LeatherArmorMeta lm) lm.setColor(Color.fromRGB(0xff5c5c));
        });
        Items.recipe("fungal_boots", 1, new String[]{"G G", "S S"}, "Mycelium Crystals over slime balls", 'G', "fungal_gem", 'S', Material.SLIME_BALL);
        Items.def("fungal_staff", "Mushroom Staff", NamedTextColor.RED, "minecraft:blaze_rod", 1, "Right-click: 2 Shroomlings fight for you (30s).");
        Items.recipe("fungal_staff", 1, new String[]{"  G", " S ", "S  "}, "Mycelium Crystal on 2 sticks (diagonal)", 'G', "fungal_gem", 'S', Material.STICK);
        Items.full("fungal_stew", Material.MUSHROOM_STEW, "minecraft:suspicious_stew", "Glow Stew", NamedTextColor.RED, 64, "Night Vision for 2 minutes.");
        Items.recipe("fungal_stew", 1, new String[]{"G", "M", "B"}, "Mycelium Crystal, brown mushroom, bowl", 'G', "fungal_gem", 'M', Material.BROWN_MUSHROOM, 'B', Material.BOWL);
        Items.full("fungal_pie", Material.PUMPKIN_PIE, null, "Spore Pie", NamedTextColor.RED, 64, "Regeneration for 10 seconds.");
        Items.recipe("fungal_pie", 2, new String[]{"MGM", "SES"}, "mushrooms, Mycelium Crystal / sugar, egg, sugar",
                'M', Material.BROWN_MUSHROOM, 'G', "fungal_gem", 'S', Material.SUGAR, 'E', Material.EGG);

        // Frozen Echo
        Items.full("frozen_skates", Material.LEATHER_BOOTS, null, "Ice Skates", NamedTextColor.WHITE, 64, "Super speed on ice.");
        Items.META.put("frozen_skates", m -> {
            if (m instanceof LeatherArmorMeta lm) lm.setColor(Color.fromRGB(0xbfe9ff));
        });
        Items.recipe("frozen_skates", 1, new String[]{"G G", "I I"}, "Aurora Crystals over iron", 'G', "frozen_gem", 'I', Material.IRON_INGOT);
        Items.full("frozen_blade", Material.DIAMOND_SWORD, null, "Frost Blade", NamedTextColor.WHITE, 64, "Hits freeze and slow.");
        Items.recipe("frozen_blade", 1, new String[]{"G", "I", "S"}, "Aurora Crystal, blue ice, stick", 'G', "frozen_gem", 'I', Material.BLUE_ICE, 'S', Material.STICK);
        Items.def("frozen_globe", "Snow Globe", NamedTextColor.WHITE, "minecraft:snowball", 1, "Right-click: teleport to your bed or spawn. Once a day.");
        Items.recipe("frozen_globe", 1, new String[]{"GGG", "GSG", "GGG"}, "glass around an Aurora Crystal", 'G', Material.GLASS, 'S', "frozen_gem");
        Items.full("frozen_berry", Material.APPLE, "minecraft:glow_berries", "Frost Berries", NamedTextColor.WHITE, 64, "Fire Resistance for 1 minute.");
        Items.recipe("frozen_berry", 4, new String[]{"GB"}, "Aurora Crystal + sweet berries", 'G', "frozen_gem", 'B', Material.SWEET_BERRIES);
        Items.full("frozen_cocoa", Material.HONEY_BOTTLE, "minecraft:potion", "Hot Cocoa", NamedTextColor.WHITE, 16, "Warms you up: removes Slowness, heals a bit.");
        Items.recipe("frozen_cocoa", 2, new String[]{"CGC", " B "}, "cocoa, Aurora Crystal, cocoa over a glass bottle",
                'C', Material.COCOA_BEANS, 'G', "frozen_gem", 'B', Material.GLASS_BOTTLE);

        // Dreamscape
        Items.def("dream_hammer", "Pillow Hammer", NamedTextColor.LIGHT_PURPLE, "minecraft:mace", 1, "Hits bounce mobs into the air.");
        Items.recipe("dream_hammer", 1, new String[]{"WWW", "WGW", " S "}, "wool around Stardust, stick", 'W', Tag.WOOL, 'G', "dream_gem", 'S', Material.STICK);
        Items.def("dream_catcher", "Dream Catcher", NamedTextColor.LIGHT_PURPLE, "minecraft:cobweb", 1, "Keep it with you: pulls in items from 10 blocks away.");
        Items.recipe("dream_catcher", 1, new String[]{"SGS", "GFG", "SGS"}, "string and Stardust around a feather",
                'S', Material.STRING, 'G', "dream_gem", 'F', Material.FEATHER);
        Items.full("dream_horn", Material.PAPER, "minecraft:goat_horn", "Lullaby Horn", NamedTextColor.LIGHT_PURPLE, 1, "Right-click: nearby mobs fall asleep for 6 seconds.");
        Items.recipe("dream_horn", 1, new String[]{"G  ", " B ", "  G"}, "Stardust, bone, Stardust (diagonal)", 'G', "dream_gem", 'B', Material.BONE);
        Items.full("dream_candy", Material.COOKIE, "minecraft:pink_dye", "Cotton Candy", NamedTextColor.LIGHT_PURPLE, 64, "Speed and Jump Boost for 1 minute.");
        Items.recipe("dream_candy", 4, new String[]{"SGS"}, "sugar, Stardust, sugar", 'S', Material.SUGAR, 'G', "dream_gem");
        Items.full("dream_cheese", Material.BREAD, "minecraft:honeycomb", "Moon Cheese", NamedTextColor.LIGHT_PURPLE, 64, "Float up for 3 seconds. Wheee!");
        Items.recipe("dream_cheese", 2, new String[]{"MGM"}, "milk bucket, Stardust, milk bucket", 'M', Material.MILK_BUCKET, 'G', "dream_gem");
    }

    // ------------------------------------------------------------------ helpers

    private boolean cooldown(Player p, String what, long ms) {
        String k = p.getUniqueId() + what;
        long now = System.currentTimeMillis();
        if (now - cool.getOrDefault(k, 0L) < ms) return false;
        cool.put(k, now);
        return true;
    }

    private static String held(Player p) {
        String id = Items.id(p.getInventory().getItemInMainHand());
        return id != null ? id : Items.id(p.getInventory().getItemInOffHand());
    }

    /** Which dimension's full armor set the player is wearing, or null. */
    static String fullSet(Player p) {
        ItemStack[] a = p.getInventory().getArmorContents();
        String dim = null;
        for (int i = 0; i < 4; i++) {
            String id = Items.id(a[3 - i]);
            if (id == null || !id.endsWith("_" + PIECES[i])) return null;
            String d = id.substring(0, id.length() - PIECES[i].length() - 1);
            if (dim != null && !dim.equals(d)) return null;
            dim = d;
        }
        return dim;
    }

    private static boolean wearing(Player p, String id) {
        for (ItemStack s : p.getInventory().getArmorContents()) if (Items.is(s, id)) return true;
        return false;
    }

    private static void effect(Player p, PotionEffectType t, int ticks, int amp) {
        p.addPotionEffect(new PotionEffect(t, ticks, amp, true, false, true));
    }

    // ------------------------------------------------------------------ ticking

    private void fastTick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR) continue;
            String h = held(p);
            Vector v = p.getVelocity();
            if ("sky_glider".equals(h) && !p.isOnGround() && !p.isFlying() && !p.isGliding() && v.getY() < -0.15) {
                Vector look = p.getLocation().getDirection().setY(0);
                if (look.lengthSquared() > 0) look.normalize();
                p.setVelocity(look.multiply(0.55).setY(Math.max(v.getY(), -0.12)));
                p.setFallDistance(0);
            }
            if (wearing(p, "clockwork_jetpack") && !p.isOnGround() && p.getCurrentInput().isJump()) {
                if (useFuel(p)) {
                    p.setVelocity(v.setY(Math.min(0.55, v.getY() + 0.16)));
                    p.setFallDistance(0);
                    p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation().add(0, 0.6, 0), 3, 0.1, 0.05, 0.1, 0.01);
                }
            }
            if (Items.count(p, "dream_catcher") > 0 && p.getTicksLived() % 10 == 0) {
                for (Item it : p.getWorld().getEntitiesByClass(Item.class)) {
                    if (it.getLocation().distanceSquared(p.getLocation()) > 100 || it.getPickupDelay() > 10) continue;
                    it.setVelocity(p.getLocation().add(0, 0.5, 0).toVector().subtract(it.getLocation().toVector()).normalize().multiply(0.45));
                }
            }
            if (doubleJump.contains(p.getUniqueId()) && p.isOnGround() && !p.getAllowFlight()) p.setAllowFlight(true);
        }
    }

    private boolean useFuel(Player p) {
        int f = jetFuel.getOrDefault(p.getUniqueId(), 0);
        if (f > 0 || p.getGameMode() == GameMode.CREATIVE) {
            jetFuel.put(p.getUniqueId(), Math.max(0, f - 2));
            return true;
        }
        for (Material m : new Material[]{Material.COAL, Material.CHARCOAL}) {
            if (p.getInventory().containsAtLeast(new ItemStack(m), 1)) {
                p.getInventory().removeItem(new ItemStack(m, 1));
                jetFuel.put(p.getUniqueId(), 20 * 15);
                return true;
            }
        }
        p.sendActionBar(Util.text("Jetpack out of fuel - carry coal or charcoal.", NamedTextColor.RED));
        return false;
    }

    private void slowTick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String set = fullSet(p);
            if ("sunken".equals(set) && p.isInWater()) {
                effect(p, PotionEffectType.DOLPHINS_GRACE, 40, 0);
                effect(p, PotionEffectType.WATER_BREATHING, 40, 0);
            }
            if ("clockwork".equals(set)) effect(p, PotionEffectType.HASTE, 40, 0);
            if ("fungal".equals(set)) effect(p, PotionEffectType.NIGHT_VISION, 260, 0);
            if ("frozen".equals(set)) effect(p, PotionEffectType.FIRE_RESISTANCE, 40, 0);
            boolean dj = "dream".equals(set) && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
            if (dj) doubleJump.add(p.getUniqueId());
            else if (doubleJump.remove(p.getUniqueId()) && p.getGameMode() != GameMode.CREATIVE) {
                p.setAllowFlight(false);
                p.setFlying(false);
            }
            if (wearing(p, "sunken_diver") && p.isInWater()) {
                effect(p, PotionEffectType.WATER_BREATHING, 40, 0);
                effect(p, PotionEffectType.CONDUIT_POWER, 40, 0);
            }
            if (wearing(p, "fungal_boots")) effect(p, PotionEffectType.JUMP_BOOST, 40, 2);
            if (wearing(p, "frozen_skates")) {
                Material under = p.getLocation().subtract(0, 0.2, 0).getBlock().getType();
                if (under == Material.ICE || under == Material.PACKED_ICE || under == Material.BLUE_ICE || under == Material.FROSTED_ICE) {
                    effect(p, PotionEffectType.SPEED, 30, 3);
                }
            }
        }
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onDoubleJump(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        if (!doubleJump.contains(p.getUniqueId()) || !e.isFlying()) return;
        e.setCancelled(true);
        p.setAllowFlight(false);
        p.setFlying(false);
        p.setVelocity(p.getLocation().getDirection().multiply(0.4).setY(0.85));
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation(), 12, 0.3, 0.1, 0.3, 0.02);
        p.playSound(p, Sound.ENTITY_BREEZE_JUMP, 0.7f, 1.4f);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        String set = fullSet(p);
        EntityDamageEvent.DamageCause c = e.getCause();
        if (c == EntityDamageEvent.DamageCause.FALL && ("sky".equals(set) || wearing(p, "fungal_boots") || "sky_glider".equals(held(p)))) e.setCancelled(true);
        if (c == EntityDamageEvent.DamageCause.LIGHTNING && "sky".equals(set)) e.setCancelled(true);
        if (c == EntityDamageEvent.DamageCause.DROWNING && e.getFinalDamage() >= p.getHealth() && Items.take(p, "sunken_charm", 1)) {
            e.setCancelled(true);
            p.setRemainingAir(p.getMaximumAir());
            effect(p, PotionEffectType.WATER_BREATHING, 20 * 60, 0);
            p.getWorld().spawnParticle(Particle.BUBBLE_POP, p.getLocation().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.05);
            p.sendActionBar(Util.text("Your Bubble Charm saved you!", NamedTextColor.DARK_AQUA));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity victim)) return;
        String h = Items.id(p.getInventory().getItemInMainHand());
        if (h == null) h = Items.id(p.getInventory().getItemInOffHand());
        if (h == null) return;
        Vector away = victim.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
        if (away.lengthSquared() > 0) away.normalize();
        switch (h) {
            case "clockwork_gauntlet" -> Bukkit.getScheduler().runTask(plugin, () -> victim.setVelocity(away.multiply(2.2).setY(0.6)));
            case "dream_hammer" -> Bukkit.getScheduler().runTask(plugin, () -> victim.setVelocity(new Vector(0, 1.3, 0)));
            case "frozen_blade" -> {
                victim.setFreezeTicks(Math.max(victim.getFreezeTicks(), 160));
                victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
            }
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        String id = Items.id(e.getItem());
        if (id == null) return;
        Player p = e.getPlayer();
        switch (id) {
            case "sky_hook" -> {
                e.setCancelled(true);
                if (!cooldown(p, id, 1500)) return;
                RayTraceResult hit = p.rayTraceBlocks(32);
                if (hit == null) {
                    p.sendActionBar(Util.text("Nothing to hook onto.", NamedTextColor.GRAY));
                    return;
                }
                Vector to = hit.getHitPosition().subtract(p.getEyeLocation().toVector());
                double dist = to.length();
                p.setVelocity(to.normalize().multiply(Math.min(2.6, 0.6 + dist * 0.09)).add(new Vector(0, 0.35, 0)));
                p.setFallDistance(0);
                p.playSound(p, Sound.ENTITY_FISHING_BOBBER_THROW, 1f, 0.7f);
                for (double d = 0; d < dist; d += 0.8) {
                    Location l = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(d));
                    p.getWorld().spawnParticle(Particle.CRIT, l, 1, 0, 0, 0, 0);
                }
            }
            case "sunken_rifle" -> {
                e.setCancelled(true);
                if (!cooldown(p, id, 900)) return;
                Arrow a = p.launchProjectile(Arrow.class, p.getEyeLocation().getDirection().multiply(3.6));
                a.setDamage(4.5);
                a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                a.setGravity(false);
                Bukkit.getScheduler().runTaskLater(plugin, a::remove, 60L);
                p.playSound(p, Sound.ITEM_TRIDENT_THROW, 1f, 1.6f);
            }
            case "clockwork_cannon" -> {
                e.setCancelled(true);
                if (!cooldown(p, id, 1500)) return;
                p.launchProjectile(WindCharge.class, p.getEyeLocation().getDirection().multiply(1.6));
                p.playSound(p, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 0.6f);
            }
            case "fungal_bomb" -> {
                e.setCancelled(true);
                if (!cooldown(p, id, 800)) return;
                Snowball s = p.launchProjectile(Snowball.class);
                s.setItem(new ItemStack(Material.RED_MUSHROOM));
                s.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, "spore");
                if (p.getGameMode() != GameMode.CREATIVE) e.getItem().setAmount(e.getItem().getAmount() - 1);
            }
            case "fungal_staff" -> {
                e.setCancelled(true);
                if (!cooldown(p, id, 30000)) {
                    p.sendActionBar(Util.text("The staff is recharging.", NamedTextColor.GRAY));
                    return;
                }
                for (int i = 0; i < 2; i++) {
                    Wolf w = p.getWorld().spawn(p.getLocation().add(i == 0 ? 1 : -1, 0, 0), Wolf.class, wf -> {
                        wf.setOwner(p);
                        wf.setTamed(true);
                        wf.customName(Util.text("Shroomling", NamedTextColor.RED));
                        wf.setPersistent(false);
                        wf.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, "minion");
                    });
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        w.getWorld().spawnParticle(Particle.SPORE_BLOSSOM_AIR, w.getLocation(), 20, 0.3, 0.3, 0.3, 0);
                        w.remove();
                    }, 600L);
                }
                p.playSound(p, Sound.BLOCK_FUNGUS_PLACE, 1f, 0.8f);
            }
            case "frozen_globe" -> {
                e.setCancelled(true);
                String today = Util.today();
                if (today.equals(p.getPersistentDataContainer().get(useKey, PersistentDataType.STRING))) {
                    p.sendActionBar(Util.text("The Snow Globe recharges tomorrow.", NamedTextColor.GRAY));
                    return;
                }
                p.getPersistentDataContainer().set(useKey, PersistentDataType.STRING, today);
                Location to = p.getRespawnLocation();
                if (to == null) to = Bukkit.getWorlds().get(0).getSpawnLocation();
                p.getWorld().spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1, 0), 60, 0.5, 1, 0.5, 0.05);
                p.teleportAsync(to);
                p.playSound(to, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
            }
            case "dream_horn" -> {
                e.setCancelled(true);
                if (!cooldown(p, id, 20000)) {
                    p.sendActionBar(Util.text("The horn needs a rest.", NamedTextColor.GRAY));
                    return;
                }
                p.getWorld().playSound(p.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_7, 1f, 1.2f);
                for (Mob m : p.getWorld().getNearbyEntitiesByType(Mob.class, p.getLocation(), 12)) {
                    if (!m.hasAI() || m.getPersistentDataContainer().has(Bosses.BOSS)) continue;
                    m.setAI(false);
                    m.getWorld().spawnParticle(Particle.NOTE, m.getEyeLocation().add(0, 0.6, 0), 4, 0.3, 0.2, 0.3, 0);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (m.isValid()) m.setAI(true);
                    }, 120L);
                }
            }
            case "sky_compass", "sunken_compass", "clockwork_compass", "fungal_compass", "frozen_compass", "dream_compass" -> {
                e.setCancelled(true);
                String dimId = id.substring(0, id.indexOf('_'));
                Location arena = plugin.dimensions == null ? null : plugin.dimensions.arena(dimId);
                if (arena == null || !arena.getWorld().equals(p.getWorld())) {
                    p.sendActionBar(Util.text("This compass only works in the " + dim(dimId).title + ".", NamedTextColor.GRAY));
                    return;
                }
                CompassMeta m = (CompassMeta) e.getItem().getItemMeta();
                m.setLodestone(arena);
                m.setLodestoneTracked(false);
                e.getItem().setItemMeta(m);
                p.sendActionBar(Util.text("Boss arena: " + Math.round(arena.distance(p.getLocation())) + " blocks away.", dim(dimId).color));
            }
            default -> { }
        }
    }

    @EventHandler
    public void onShoot(EntityShootBowEvent e) {
        if (Items.is(e.getBow(), "sky_bow")) e.getProjectile().getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, "thunder");
    }

    @EventHandler
    public void onLand(ProjectileHitEvent e) {
        String tag = e.getEntity().getPersistentDataContainer().get(tagKey, PersistentDataType.STRING);
        if (tag == null) return;
        Location at = e.getHitEntity() != null ? e.getHitEntity().getLocation()
                : e.getHitBlock() != null ? e.getHitBlock().getLocation().add(0.5, 1, 0.5) : e.getEntity().getLocation();
        if (tag.equals("thunder")) {
            at.getWorld().strikeLightning(at);
            e.getEntity().remove();
        } else if (tag.equals("spore")) {
            at.getWorld().spawn(at, AreaEffectCloud.class, c -> {
                c.setRadius(3f);
                c.setDuration(120);
                c.setColor(Color.fromRGB(0x6abf40));
                c.addCustomEffect(new PotionEffect(PotionEffectType.POISON, 80, 0), true);
            });
        }
    }

    @EventHandler
    public void onEat(PlayerItemConsumeEvent e) {
        String id = Items.id(e.getItem());
        if (id == null) return;
        Player p = e.getPlayer();
        switch (id) {
            case "sky_berry" -> effect(p, PotionEffectType.JUMP_BOOST, 1200, 1);
            case "sky_bread" -> effect(p, PotionEffectType.SLOW_FALLING, 600, 0);
            case "sunken_wrap" -> effect(p, PotionEffectType.WATER_BREATHING, 1200, 0);
            case "sunken_soup", "fungal_pie" -> effect(p, PotionEffectType.REGENERATION, 200, 1);
            case "clockwork_coffee" -> effect(p, PotionEffectType.SPEED, 1200, 1);
            case "clockwork_biscuit" -> effect(p, PotionEffectType.HASTE, 1200, 1);
            case "fungal_stew" -> effect(p, PotionEffectType.NIGHT_VISION, 2400, 0);
            case "frozen_berry" -> effect(p, PotionEffectType.FIRE_RESISTANCE, 1200, 0);
            case "frozen_cocoa" -> {
                p.removePotionEffect(PotionEffectType.SLOWNESS);
                p.setFreezeTicks(0);
                effect(p, PotionEffectType.REGENERATION, 120, 1);
            }
            case "dream_candy" -> {
                effect(p, PotionEffectType.SPEED, 1200, 0);
                effect(p, PotionEffectType.JUMP_BOOST, 1200, 0);
            }
            case "dream_cheese" -> effect(p, PotionEffectType.LEVITATION, 60, 0);
            default -> { }
        }
    }

    /** Brass pickaxe mines 3x3. */
    @EventHandler(ignoreCancelled = true)
    public void onMine(BlockBreakEvent e) {
        if (chain) return;
        Player p = e.getPlayer();
        ItemStack tool = p.getInventory().getItemInMainHand();
        if (!Items.is(tool, "clockwork_pickaxe") || p.isSneaking()) return;
        float pitch = p.getLocation().getPitch();
        BlockFace face = Math.abs(pitch) > 45 ? BlockFace.UP : p.getFacing();
        Block c = e.getBlock();
        chain = true;
        try {
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    if (a == 0 && b == 0) continue;
                    Block n = switch (face) {
                        case UP -> c.getRelative(a, 0, b);
                        case NORTH, SOUTH -> c.getRelative(a, b, 0);
                        default -> c.getRelative(0, b, a);
                    };
                    if (n.getType().isAir() || n.isLiquid() || n.getType().getHardness() < 0 || n.getType().getHardness() > 40) continue;
                    BlockBreakEvent ev = new BlockBreakEvent(n, p);
                    Bukkit.getPluginManager().callEvent(ev);
                    if (!ev.isCancelled()) n.breakNaturally(tool, true);
                }
            }
        } finally {
            chain = false;
        }
    }

    // ------------------------------------------------------------------ selling

    long price(String id) {
        if (id == null) return 0;
        if (id.endsWith("_trophy")) return plugin.getConfig().getLong("dimensions.sell.trophy", 400);
        if (id.endsWith("_gem")) return plugin.getConfig().getLong("dimensions.sell.gem", 12);
        return 0;
    }

    private void sell(Player p, String[] a) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        long each = price(Items.id(hand));
        if (each <= 0) {
            EGPPlugin.msg(p, "Hold dimension loot to sell it (gems: " + price("x_gem") + " coins each, trophies: " + price("x_trophy") + ").",
                    NamedTextColor.YELLOW);
            return;
        }
        long total = each * hand.getAmount();
        EGPPlugin.msg(p, "Sold " + hand.getAmount() + "x " + Util.name(hand) + " for " + total + " coins.", NamedTextColor.GOLD);
        p.getInventory().setItemInMainHand(null);
        plugin.coins.add(p.getUniqueId(), total);
    }

    boolean isMinion(Entity e) {
        return "minion".equals(e.getPersistentDataContainer().get(tagKey, PersistentDataType.STRING));
    }
}
