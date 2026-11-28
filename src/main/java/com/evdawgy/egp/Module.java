package com.evdawgy.egp;

import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.logging.Logger;

/**
 * Base for the bigger modules that used to be their own plugins (ThemePark, VRPuppet, ScreenCast).
 * Each keeps its own settings file inside the EGP folder.
 */
public abstract class Module {
    public final EGPPlugin host;
    private final String file;
    private final String oldPlugin;
    private YamlConfiguration cfg;

    protected Module(EGPPlugin host, String file, String oldPlugin) {
        this.host = host;
        this.file = file;
        this.oldPlugin = oldPlugin;
    }

    public abstract void onEnable();

    public void onDisable() {}

    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return false;
    }

    /** Copies a data file over from the old stand-alone plugin's folder, once. */
    protected void migrate(String oldName, String newName) {
        File to = new File(host.getDataFolder(), newName);
        File from = new File(host.getDataFolder().getParentFile(), oldPlugin + File.separator + oldName);
        if (to.exists() || !from.exists()) return;
        try {
            host.getDataFolder().mkdirs();
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
            getLogger().info("Copied " + oldName + " from the old " + oldPlugin + " plugin.");
        } catch (Exception e) {
            getLogger().warning("Couldn't copy old " + oldName + ": " + e.getMessage());
        }
    }

    public void saveDefaultConfig() {
        migrate("config.yml", file);
        File f = new File(host.getDataFolder(), file);
        if (!f.exists()) host.saveResource(file, false);
    }

    public FileConfiguration getConfig() {
        if (cfg == null) reloadConfig();
        return cfg;
    }

    public void reloadConfig() {
        cfg = YamlConfiguration.loadConfiguration(new File(host.getDataFolder(), file));
        InputStream in = host.getResource(file);
        if (in != null) cfg.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
    }

    public void saveConfig() {
        try {
            getConfig().save(new File(host.getDataFolder(), file));
        } catch (Exception e) {
            getLogger().warning("Couldn't save " + file + ": " + e.getMessage());
        }
    }

    public Logger getLogger() {
        return host.getLogger();
    }

    public File getDataFolder() {
        return host.getDataFolder();
    }

    public Server getServer() {
        return Bukkit.getServer();
    }

    public String getName() {
        return host.getName();
    }
}
