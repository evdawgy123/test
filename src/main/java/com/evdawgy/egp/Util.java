package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/** Small helpers shared by every module. */
final class Util {
    private Util() {}

    static Component text(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    static String plain(Component c) {
        return c == null ? "" : PlainTextComponentSerializer.plainText().serialize(c);
    }

    static ItemStack icon(Material m, String name, NamedTextColor color, String... lore) {
        ItemStack s = new ItemStack(m);
        ItemMeta meta = s.getItemMeta();
        meta.displayName(text(name, color));
        List<Component> l = new ArrayList<>();
        for (String line : lore) l.add(text(line, NamedTextColor.GRAY));
        meta.lore(l);
        s.setItemMeta(meta);
        return s;
    }

    static String b64(ItemStack s) {
        return Base64.getEncoder().encodeToString(s.serializeAsBytes());
    }

    static ItemStack item(String b64) {
        try {
            return ItemStack.deserializeBytes(Base64.getDecoder().decode(b64));
        } catch (Exception e) {
            return null;
        }
    }

    static List<String> b64(List<ItemStack> items) {
        List<String> out = new ArrayList<>();
        for (ItemStack s : items) if (s != null && !s.getType().isAir()) out.add(b64(s));
        return out;
    }

    static List<ItemStack> items(List<String> list) {
        List<ItemStack> out = new ArrayList<>();
        for (String s : list) {
            ItemStack i = item(s);
            if (i != null) out.add(i);
        }
        return out;
    }

    static void give(Player p, ItemStack s) {
        if (s == null || s.getType().isAir()) return;
        for (ItemStack left : p.getInventory().addItem(s).values()) p.getWorld().dropItem(p.getLocation(), left);
    }

    static String key(Block b) {
        return b.getWorld().getName() + ";" + b.getX() + ";" + b.getY() + ";" + b.getZ();
    }

    static Block block(String key) {
        String[] a = key.split(";");
        World w = Bukkit.getWorld(a[0]);
        return w == null ? null : w.getBlockAt(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]));
    }

    static String loc(Location l) {
        return l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ() + ";" + l.getYaw();
    }

    static Location loc(String s) {
        String[] a = s.split(";");
        World w = Bukkit.getWorld(a[0]);
        if (w == null) return null;
        return new Location(w, Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]),
                a.length > 4 ? Float.parseFloat(a[4]) : 0, 0);
    }

    static String name(ItemStack s) {
        if (s.hasItemMeta() && s.getItemMeta().hasDisplayName()) return plain(s.getItemMeta().displayName());
        return pretty(s.getType().name());
    }

    static String pretty(String enumName) {
        String[] w = enumName.toLowerCase(Locale.ROOT).split("_");
        StringBuilder b = new StringBuilder();
        for (String s : w) {
            if (s.isEmpty()) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(Character.toUpperCase(s.charAt(0))).append(s.substring(1));
        }
        return b.toString();
    }

    static Block target(Player p) {
        return p.getTargetBlockExact(6);
    }

    static YamlConfiguration load(EGPPlugin plugin, String file) {
        return YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), file));
    }

    static void save(EGPPlugin plugin, YamlConfiguration yml, String file) {
        try {
            yml.save(new File(plugin.getDataFolder(), file));
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't save " + file + ": " + e.getMessage());
        }
    }

    static String today() {
        return LocalDate.now().toString();
    }

    static Player online(String name) {
        return Bukkit.getPlayerExact(name);
    }

    static long parseLong(String s, long def) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static String join(String[] a, int from) {
        return from >= a.length ? "" : String.join(" ", java.util.Arrays.copyOfRange(a, from, a.length));
    }

    static boolean isAir(ItemStack s) {
        return s == null || s.getType().isAir();
    }
}
