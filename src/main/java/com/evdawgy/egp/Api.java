package com.evdawgy.egp;

import org.bukkit.entity.Player;

import java.util.UUID;

/** Hooks the merged modules (ThemePark etc.) use to reach the core. */
public final class Api {
    private Api() {}

    private static EGPPlugin p() {
        return EGPPlugin.INSTANCE;
    }

    public static long coins(Player player) {
        return p().coins.get(player.getUniqueId());
    }

    public static boolean takeCoins(Player player, long amount) {
        return p().coins.take(player, amount);
    }

    public static void giveCoins(UUID player, long amount) {
        p().coins.add(player, amount);
    }

    public static void timeline(String text) {
        if (p().memories != null) p().memories.log(text);
    }

    /** True if a recipe asks for specific custom items (so custom items are allowed in it). */
    public static boolean usesExact(org.bukkit.inventory.Recipe r) {
        java.util.Collection<org.bukkit.inventory.RecipeChoice> choices = r instanceof org.bukkit.inventory.ShapedRecipe s
                ? s.getChoiceMap().values() : r instanceof org.bukkit.inventory.ShapelessRecipe l ? l.getChoiceList() : java.util.List.of();
        for (org.bukkit.inventory.RecipeChoice c : choices) if (c instanceof org.bukkit.inventory.RecipeChoice.ExactChoice) return true;
        return false;
    }

    public static void sit(Player player, org.bukkit.Location seat) {
        if (p().social != null) p().social.seat(player, seat);
    }
}
