package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

/** Evdawgy's Great Plugin: one plugin, switchable modules. */
public final class EGPPlugin extends JavaPlugin {
    Homes homes;
    Party party;
    MapArt mapArt;
    Phone phone;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        Items.init(this);

        if (on("homes")) {
            homes = new Homes(this);
            getServer().getPluginManager().registerEvents(homes, this);
        }
        if (on("party")) {
            party = new Party(this);
            getServer().getPluginManager().registerEvents(party, this);
            Bukkit.getScheduler().runTaskTimer(this, party::tick, 20L, 20L);
        }
        if (on("mapart")) {
            mapArt = new MapArt(this);
            mapArt.loadAll();
        }
        if (on("phone")) {
            phone = new Phone(this);
            getServer().getPluginManager().registerEvents(phone, this);
            Items.registerPhoneRecipe(this);
        }
        getLogger().info("Evdawgy's Great Plugin enabled.");
    }

    @Override
    public void onDisable() {
        if (homes != null) homes.save();
        Items.unregisterRecipes();
    }

    boolean on(String module) {
        return getConfig().getBoolean("modules." + module, true);
    }

    static void msg(CommandSender s, String text, NamedTextColor color) {
        s.sendMessage(Component.text(text, color));
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        String name = command.getName().toLowerCase();
        if (name.equals("egp")) {
            String sub = args.length == 0 ? "" : args[0].toLowerCase();
            if (sub.equals("reload")) {
                reloadConfig();
                msg(sender, "Config reloaded (module on/off changes need a restart).", NamedTextColor.GREEN);
            } else if (sub.equals("givephone") && sender instanceof Player p) {
                p.getInventory().addItem(Items.phone());
                msg(sender, "Here's a Phone.", NamedTextColor.GREEN);
            } else {
                msg(sender, "Evdawgy's Great Plugin " + getPluginMeta().getVersion() + " - /egp reload, /egp givephone", NamedTextColor.GOLD);
            }
            return true;
        }
        if (!(sender instanceof Player p)) {
            msg(sender, "Players only.", NamedTextColor.RED);
            return true;
        }
        switch (name) {
            case "mapart" -> {
                if (mapArt == null) return off(p);
                mapArt.command(p, args);
            }
            case "phone" -> {
                if (phone == null) return off(p);
                if (!Items.hasPhone(p)) {
                    msg(p, "You need a Phone. Craft one: copper ingots around a glass pane and redstone (check your recipe book).", NamedTextColor.YELLOW);
                } else {
                    phone.openHome(p);
                }
            }
            default -> {
                if (homes == null) return off(p);
                homes.command(p, name, args);
            }
        }
        return true;
    }

    private boolean off(Player p) {
        msg(p, "That feature is turned off on this server.", NamedTextColor.RED);
        return true;
    }
}
