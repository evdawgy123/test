package com.evdawgy.egp.themepark;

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
import com.evdawgy.egp.EGPPlugin;
import com.evdawgy.egp.Module;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class ThemePark extends Module {
    public ThemePark(EGPPlugin host) {
        super(host, "themepark.yml", "ThemePark");
    }

    final Map<String, Coaster> coasters = new LinkedHashMap<>();
    NamespacedKey coasterKey, genKey;
    private CoasterListener listener;
    FlatRides flat;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrate("coasters.yml", "coasters.yml");
        getConfig().options().copyDefaults(true);
        saveConfig();
        ThemeItems.KEY = new NamespacedKey(host, "tp_item");
        coasterKey = new NamespacedKey(host, "coaster");
        genKey = new NamespacedKey(host, "gen");

        for (ShapedRecipe r : ThemeItems.recipes(this)) {
            Bukkit.addRecipe(r);
            ThemeItems.RECIPES.add(r.getKey());
        }
        loadCoasters();
        listener = new CoasterListener(this);
        getServer().getPluginManager().registerEvents(listener, host);
        Bukkit.getScheduler().runTaskTimer(host, listener::tick, 1L, 1L);
        flat = new FlatRides(this);
        getServer().getPluginManager().registerEvents(flat, host);
        Bukkit.getScheduler().runTaskTimer(host, flat::tick, 1L, 1L);
        for (Player p : Bukkit.getOnlinePlayers()) p.discoverRecipes(ThemeItems.RECIPES);
    }

    @Override
    public void onDisable() {
        for (Coaster c : coasters.values()) if (c.train != null) c.train.remove();
        if (flat != null) flat.shutdown();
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

    static int safeInt(String s) {
        try {
            return Math.max(0, Math.min(64, Integer.parseInt(s)));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ tickets

    private void tickets(Player p, String[] args) {
        long cost = getConfig().getLong("tickets.buy-price", 3);
        if (args.length >= 2 && args[0].equalsIgnoreCase("buy")) {
            int n;
            try {
                n = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                n = 0;
            }
            if (n < 1 || n > 64) {
                p.sendMessage(Component.text("Buy 1 to 64 at a time.", NamedTextColor.RED));
                return;
            }
            if (!com.evdawgy.egp.Api.takeCoins(p, n * cost)) return;
            for (org.bukkit.inventory.ItemStack left : p.getInventory().addItem(ThemeItems.create(ThemeItems.Kind.TICKET, n)).values()) {
                p.getWorld().dropItem(p.getLocation(), left);
            }
            p.sendMessage(Component.text("Bought " + n + " ticket(s) for " + n * cost + " coins.", NamedTextColor.GREEN));
            return;
        }
        p.sendMessage(Component.text("Tickets cost " + cost + " coins each: /tickets buy <n>. Or craft 4 from paper + a gold nugget.", NamedTextColor.YELLOW));
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Run this in game.");
            return true;
        }
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (cmd.equals("ride")) {
            flat.command(p, args);
            return true;
        }
        if (cmd.equals("tickets")) {
            tickets(p, args);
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
            p.sendMessage(Component.text(" Lift Hill Motor: iron piston iron / iron redstone iron", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Booster: gold piston gold / gold redstone-block gold", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Brake: smooth stone, sticky piston, smooth stone / smooth stone, redstone, smooth stone", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Ride Ticket x4: paper + gold nugget", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Carousel Kit: 3 wool / fence saddle fence / planks redstone planks", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Drop Tower Kit: iron block, redstone block, iron block / iron block, minecart, iron block / iron block, piston, iron block", NamedTextColor.GRAY));
            p.sendMessage(Component.text(" Tip: power the block under a station with redstone to launch it.", NamedTextColor.GRAY));
            return true;
        }
        if (sub.equals("give")) {
            if (!p.hasPermission("themepark.admin")) {
                p.sendMessage(Component.text("Admins only.", NamedTextColor.RED));
                return true;
            }
            ThemeItems.Kind kind = null;
            if (args.length > 1) for (ThemeItems.Kind k : ThemeItems.Kind.values()) if (k.id.equalsIgnoreCase(args[1])) kind = k;
            if (kind == null) {
                StringBuilder b = new StringBuilder();
                for (ThemeItems.Kind k : ThemeItems.Kind.values()) b.append(b.isEmpty() ? "" : ", ").append(k.id);
                p.sendMessage(Component.text("/coaster give <item> [amount]. Items: " + b, NamedTextColor.YELLOW));
                return true;
            }
            int n = args.length > 2 ? Math.max(1, safeInt(args[2])) : 1;
            for (org.bukkit.inventory.ItemStack left : p.getInventory().addItem(ThemeItems.create(kind, n)).values()) {
                p.getWorld().dropItem(p.getLocation(), left);
            }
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
            case "price" -> {
                if (!c.canEdit(p) || args.length < 2) {
                    p.sendMessage(Component.text("Usage: /coaster price <tickets> (owner only, 0 = free)", NamedTextColor.YELLOW));
                    return true;
                }
                c.price = safeInt(args[1]);
                saveCoasters();
                p.sendMessage(Component.text(c.name + " now costs " + c.price + " ticket(s).", NamedTextColor.GREEN));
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
                p.sendMessage(Component.text(" Owner: " + owner.getName() + " | Price: " + c.price + " ticket(s) | In line: " + c.queue.size() + " | Cars: " + c.cars
                        + " | Track: " + (c.spline == null ? "not built" : Math.round(c.spline.length) + " blocks"), NamedTextColor.GRAY));
            }
        }
        return true;
    }
}
