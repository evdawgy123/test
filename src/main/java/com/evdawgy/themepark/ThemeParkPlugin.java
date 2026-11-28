package com.evdawgy.themepark;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class ThemeParkPlugin extends JavaPlugin {
    final Map<String, Coaster> coasters = new LinkedHashMap<>();
    NamespacedKey coasterKey, genKey;
    private CoasterListener listener;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        ThemeItems.KEY = new NamespacedKey(this, "item");
        coasterKey = new NamespacedKey(this, "coaster");
        genKey = new NamespacedKey(this, "gen");

        for (ShapedRecipe r : ThemeItems.recipes(this)) {
            Bukkit.addRecipe(r);
            ThemeItems.RECIPES.add(r.getKey());
        }
        loadCoasters();
        listener = new CoasterListener(this);
        getServer().getPluginManager().registerEvents(listener, this);
        Bukkit.getScheduler().runTaskTimer(this, listener::tick, 1L, 1L);
        for (Player p : Bukkit.getOnlinePlayers()) p.discoverRecipes(ThemeItems.RECIPES);
    }

    @Override
    public void onDisable() {
        for (Coaster c : coasters.values()) if (c.train != null) c.train.remove();
        for (NamespacedKey k : ThemeItems.RECIPES) Bukkit.removeRecipe(k);
        saveCoasters();
    }

    // ------------------------------------------------------------------ storage

    private File file() {
        return new File(getDataFolder(), "coasters.yml");
    }

    private void loadCoasters() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file());
        for (String id : yml.getKeys(false)) {
            ConfigurationSection s = yml.getConfigurationSection(id);
            if (s == null) continue;
            Coaster c = Coaster.load(id, s);
            if (c != null) coasters.put(id, c);
        }
    }

    void saveCoasters() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Coaster c : coasters.values()) c.save(yml.createSection(c.id));
        try {
            yml.save(file());
        } catch (IOException e) {
            getLogger().warning("Couldn't save coasters.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Run this in game.");
            return true;
        }
        String sub = args.length == 0 ? "info" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("recipes")) {
            p.discoverRecipes(ThemeItems.RECIPES);
            p.sendMessage(Component.text("ThemePark recipes are in your recipe book (search \"coaster\" or \"track\"):", NamedTextColor.GOLD));
            p.sendMessage(Component.text(" Coaster Track x16: iron/rail/iron, iron/stick/iron, iron/rail/iron", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Track Planner: compass, redstone, stick (top to bottom)", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Coaster Station: button / 3 rails / 3 smooth stone", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Coaster Car: wool _ wool / iron minecart iron", NamedTextColor.GRAY));
            return true;
        }
        Coaster c = listener.nearestCoaster(p, 12);
        if (c == null) {
            p.sendMessage(Component.text("Stand near a coaster station. (/coaster recipes shows how to craft one.)", NamedTextColor.RED));
            return true;
        }
        switch (sub) {
            case "trust", "untrust" -> {
                if (!p.getUniqueId().equals(c.owner) && !p.hasPermission("themepark.admin")) {
                    p.sendMessage(Component.text("Only the owner can change who may edit this coaster.", NamedTextColor.RED));
                    return true;
                }
                if (args.length < 2) {
                    p.sendMessage(Component.text("Usage: /coaster " + sub + " <player>", NamedTextColor.YELLOW));
                    return true;
                }
                OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
                if (sub.equals("trust")) c.trusted.add(target.getUniqueId());
                else c.trusted.remove(target.getUniqueId());
                saveCoasters();
                p.sendMessage(Component.text(args[1] + (sub.equals("trust") ? " can now edit " : " can no longer edit ") + c.name + ".", NamedTextColor.GREEN));
            }
            case "name" -> {
                if (!c.canEdit(p) || args.length < 2) {
                    p.sendMessage(Component.text("Usage: /coaster name <name> (owner or trusted only)", NamedTextColor.YELLOW));
                    return true;
                }
                c.name = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                c.buildVisuals(this);
                saveCoasters();
                p.sendMessage(Component.text("Renamed to " + c.name + ".", NamedTextColor.GREEN));
            }
            default -> {
                OfflinePlayer owner = Bukkit.getOfflinePlayer(c.owner);
                p.sendMessage(Component.text(c.name, NamedTextColor.GOLD));
                p.sendMessage(Component.text(" Owner: " + owner.getName() + " | Cars: " + c.cars
                        + " | Track: " + (c.spline == null ? "not built" : Math.round(c.spline.length) + " blocks"), NamedTextColor.GRAY));
            }
        }
        return true;
    }
}
