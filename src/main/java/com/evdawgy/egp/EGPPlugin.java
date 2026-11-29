package com.evdawgy.egp;

import com.evdawgy.egp.themepark.ThemePark;
import com.evdawgy.egp.vr.VRPuppet;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.*;

/** Evdawgy's Great Plugin: one plugin, switchable modules. */
public final class EGPPlugin extends JavaPlugin {
    public static EGPPlugin INSTANCE;

    interface Cmd {
        void run(Player p, String[] args);
    }

    private final Map<String, Cmd> cmds = new HashMap<>();
    private final Map<String, Module> moduleCmds = new HashMap<>();
    private final List<Module> modules = new ArrayList<>();

    Coins coins;
    Blocks blocks;
    Homes homes;
    Party party;
    MapArt mapArt;
    Phone phone;
    Social social;
    Mail mail;
    Furniture furniture;
    Economy economy;
    Jobs jobs;
    Memories memories;
    Graves graves;
    PhotoMode photo;
    Arcade arcade;
    Titles titles;
    Pets pets;
    Seasons seasons;
    Holidays holidays;
    Vehicles vehicles;
    Gestures gestures;
    Music music;
    Dimensions dimensions;
    DimItems dimItems;
    Bosses bosses;

    @Override
    public void onEnable() {
        INSTANCE = this;
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        Items.init(this);

        coins = new Coins(this);
        blocks = new Blocks(this);
        listen(blocks);
        listen(new Core(this));

        if (on("homes")) listen(homes = new Homes(this));
        if (on("party")) {
            listen(party = new Party(this));
            every(20, party::tick);
        }
        if (on("mapart")) {
            mapArt = new MapArt(this);
            mapArt.loadAll();
            cmd("mapart", mapArt::command);
            org.bukkit.NamespacedKey mk = new org.bukkit.NamespacedKey(this, "easy_maps");
            org.bukkit.inventory.ShapelessRecipe maps = new org.bukkit.inventory.ShapelessRecipe(mk, new org.bukkit.inventory.ItemStack(org.bukkit.Material.MAP, 4));
            maps.addIngredient(4, org.bukkit.Material.PAPER);
            maps.addIngredient(org.bukkit.Material.REDSTONE);
            Bukkit.removeRecipe(mk);
            Bukkit.addRecipe(maps);
            Items.RECIPES.add(mk);
            Items.RECIPE_HELP.add("Empty Map x4: 4 paper + 1 redstone (any shape)");
        }
        if (on("friends")) listen(social = new Social(this));
        if (on("mail")) listen(mail = new Mail(this));
        if (on("furniture") || on("arcade")) listen(furniture = new Furniture(this));
        if (on("economy")) {
            listen(economy = new Economy(this));
            listen(jobs = new Jobs(this));
        }
        if (on("memories")) listen(memories = new Memories(this));
        if (on("graves")) listen(graves = new Graves(this));
        if (on("photo")) listen(photo = new PhotoMode(this));
        if (on("arcade")) listen(arcade = new Arcade(this));
        if (on("titles")) listen(titles = new Titles(this));
        if (on("pets")) listen(pets = new Pets(this));
        if (on("seasons")) listen(seasons = new Seasons(this));
        if (on("holidays")) listen(holidays = new Holidays(this));
        if (on("vehicles")) listen(vehicles = new Vehicles(this));
        if (on("vr")) {
            listen(gestures = new Gestures(this));
            module(new VRPuppet(this), "vrpuppet");
        }
        if (on("themepark")) module(new ThemePark(this), "coaster", "ride", "tickets");
        if (on("media")) {
            listen(music = new Music(this));
        }
        if (on("dimensions")) {
            try {
                listen(bosses = new Bosses(this));
                listen(dimItems = new DimItems(this));
                listen(dimensions = new Dimensions(this));
            } catch (Throwable t) {
                getLogger().severe("Dimensions failed to start: " + t);
                t.printStackTrace();
            }
        }
        if (on("phone")) {
            Items.registerPhone();
            listen(phone = new Phone(this));
        }
        for (Player p : Bukkit.getOnlinePlayers()) p.discoverRecipes(Items.RECIPES);
        getLogger().info("Evdawgy's Great Plugin enabled.");
    }

    private void module(Module m, String... commands) {
        try {
            m.onEnable();
            modules.add(m);
            for (String c : commands) moduleCmds.put(c, m);
        } catch (Throwable t) {
            getLogger().severe("Module " + m.getClass().getSimpleName() + " failed to start: " + t);
            t.printStackTrace();
        }
    }

    @Override
    public void onDisable() {
        for (Module m : modules) {
            try {
                m.onDisable();
            } catch (Throwable t) {
                getLogger().warning("Module shutdown error: " + t);
            }
        }
        if (bosses != null) bosses.shutdown();
        if (dimensions != null) dimensions.save();
        if (photo != null) photo.restoreAll();
        if (social != null) social.cleanup();
        if (vehicles != null) vehicles.save();
        if (homes != null) homes.save();
        if (memories != null) memories.save();
        if (economy != null) economy.save();
        if (mail != null) mail.save();
        if (titles != null) titles.save();
        if (arcade != null) arcade.save();
        if (graves != null) graves.save();
        blocks.save();
        coins.save();
        Items.unregisterRecipes();
    }

    boolean on(String module) {
        return getConfig().getBoolean("modules." + module, true);
    }

    void cmd(String name, Cmd c) {
        cmds.put(name, c);
    }

    void listen(Listener l) {
        getServer().getPluginManager().registerEvents(l, this);
    }

    void every(long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskTimer(this, r, ticks, ticks);
    }

    static void msg(CommandSender s, String text, NamedTextColor color) {
        s.sendMessage(Component.text(text, color));
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        Module m = moduleCmds.get(name);
        if (m != null) return m.onCommand(sender, command, label, args);
        if (name.equals("egp")) {
            admin(sender, args);
            return true;
        }
        if (!(sender instanceof Player p)) {
            msg(sender, "Players only.", NamedTextColor.RED);
            return true;
        }
        Cmd c = cmds.get(name);
        if (c == null) {
            msg(p, "That feature is turned off on this server.", NamedTextColor.RED);
            return true;
        }
        try {
            c.run(p, args);
        } catch (Exception e) {
            msg(p, "Something went wrong: " + e.getMessage(), NamedTextColor.RED);
            getLogger().warning("/" + name + " error: " + e);
            e.printStackTrace();
        }
        return true;
    }

    private void admin(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                reloadConfig();
                for (Module m : modules) m.reloadConfig();
                msg(sender, "Config reloaded (turning modules on/off needs a restart).", NamedTextColor.GREEN);
            }
            case "give" -> {
                if (!(sender instanceof Player p)) return;
                if (args.length < 2 || !Items.DEFS.containsKey(args[1])) {
                    msg(sender, "Items: " + String.join(", ", Items.DEFS.keySet()), NamedTextColor.YELLOW);
                    return;
                }
                int n = args.length > 2 ? (int) Util.parseLong(args[2], 1) : 1;
                Util.give(p, Items.make(args[1], Math.max(1, n)));
            }
            case "givephone" -> {
                if (sender instanceof Player p && phone != null) Util.give(p, Items.phone());
            }
            case "coins" -> {
                if (args.length < 3) {
                    msg(sender, "/egp coins <player> <amount> (negative takes)", NamedTextColor.YELLOW);
                    return;
                }
                OfflinePlayer t = Bukkit.getOfflinePlayerIfCached(args[1]);
                if (t == null) {
                    msg(sender, "Unknown player.", NamedTextColor.RED);
                    return;
                }
                coins.add(t.getUniqueId(), Util.parseLong(args[2], 0));
                msg(sender, t.getName() + " now has " + coins.get(t.getUniqueId()) + " coins.", NamedTextColor.GREEN);
            }
            case "title" -> {
                if (titles == null || args.length < 3) {
                    msg(sender, "/egp title <player> <title text>", NamedTextColor.YELLOW);
                    return;
                }
                OfflinePlayer t = Bukkit.getOfflinePlayerIfCached(args[1]);
                if (t == null) return;
                titles.grant(t.getUniqueId(), Util.join(args, 2));
                msg(sender, "Gave " + t.getName() + " the title " + Util.join(args, 2), NamedTextColor.GREEN);
            }
            case "recipes" -> {
                for (String h : Items.RECIPE_HELP) msg(sender, h, NamedTextColor.GRAY);
            }
            default -> msg(sender, "Evdawgy's Great Plugin " + getPluginMeta().getVersion()
                    + " - /egp reload | give <item> [n] | givephone | coins <player> <n> | title <player> <text> | recipes", NamedTextColor.GOLD);
        }
    }
}
