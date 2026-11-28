package com.evdawgy.vrpuppet;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

/**
 * Reads the VR tracking data that Vivecraft-Spigot-Extension (VSE) attaches to players as metadata.
 * Keys (from the VSE wiki): head.pos / righthand.pos / lefthand.pos are Locations (position + direction),
 * X.rot is a float[4] quaternion (w,x,y,z), plus seated / height / lefthanded.
 */
public final class VSEData {
    public static final String VSE_PLUGIN = "Vivecraft-Spigot-Extension";

    private VSEData() {}

    @Nullable
    public static Object get(Player player, String key) {
        for (MetadataValue value : player.getMetadata(key)) {
            Plugin owner = value.getOwningPlugin();
            if (owner != null && owner.getName().equals(VSE_PLUGIN)) {
                return value.value();
            }
        }
        return null;
    }

    @Nullable
    public static Location location(Player player, String key) {
        Object v = get(player, key);
        return v instanceof Location loc ? loc.clone() : null;
    }

    /** True when VSE has live head tracking for this player, i.e. they are playing in VR. */
    public static boolean isVR(Player player) {
        return location(player, "head.pos") != null;
    }

    public static boolean isSeated(Player player) {
        return Boolean.TRUE.equals(get(player, "seated"));
    }
}
