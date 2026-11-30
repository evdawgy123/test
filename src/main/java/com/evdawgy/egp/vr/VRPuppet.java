package com.evdawgy.egp.vr;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import com.evdawgy.egp.EGPPlugin;
import com.evdawgy.egp.Module;
import org.jetbrains.annotations.NotNull;

import java.util.*;

public final class VRPuppet extends Module implements Listener {
    public VRPuppet(EGPPlugin host) {
        super(host, "vr.yml", "VRPuppet");
    }

    /** Puppets for players currently in VR, keyed by the VR player. */
    private final Map<UUID, Puppet> vrPuppets = new HashMap<>();
    /** Test puppets (/vrpuppet test), keyed by the player who made them. */
    private final Map<UUID, Puppet> testPuppets = new HashMap<>();
    private final Map<UUID, Location> testAnchors = new HashMap<>();
    /** Calibration copies: several test puppets side by side, each trying a different correction. */
    private final List<Puppet> calibPuppets = new ArrayList<>();
    private final List<Location> calibAnchors = new ArrayList<>();
    private UUID calibOwner;

    /** {offsetX, offsetZ, armUp(0/1)} for calibration options 1..8 */
    private static final float[][] CALIB = {
            {0f, 0f, 0}, {0f, 0f, 1}, {0.5f, 0.5f, 0}, {0.5f, 0.5f, 1},
            {-0.5f, -0.5f, 0}, {-0.5f, -0.5f, 1}, {0.5f, -0.5f, 0}, {-0.5f, 0.5f, 0}};

    private PuppetConfig config;
    private Visibility visibility;
    private long tick;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // Add any settings that are new in this version to an existing config.yml.
        getConfig().options().copyDefaults(true);
        saveConfig();
        config = new PuppetConfig(getConfig());
        visibility = new Visibility(this);
        getServer().getPluginManager().registerEvents(this, host);
        getServer().getPluginManager().registerEvents(new HiddenFixes(), host);
        if (getServer().getPluginManager().getPlugin(VSEData.VSE_PLUGIN) == null) {
            getLogger().warning("Vivecraft-Spigot-Extension is not installed - VR players can't be detected. "
                    + "/vrpuppet test still works.");
        }
        Bukkit.getScheduler().runTaskTimer(host, this::tickAll, 1L, 1L);
    }

    @Override
    public void onDisable() {
        vrPuppets.values().forEach(Puppet::remove);
        testPuppets.values().forEach(Puppet::remove);
        clearCalibration();
        vrPuppets.clear();
        testPuppets.clear();
        if (visibility != null) visibility.showAll();
    }

    PuppetConfig cfg() {
        return config;
    }

    Visibility visibility() {
        return visibility;
    }

    boolean isTestPuppet(Puppet p) {
        return testPuppets.containsValue(p) || calibPuppets.contains(p);
    }

    boolean hasLivePuppet(Player p) {
        Puppet puppet = vrPuppets.get(p.getUniqueId());
        return puppet != null && puppet.isSpawned();
    }

    Collection<Puppet> allPuppets() {
        List<Puppet> all = new ArrayList<>(vrPuppets.values());
        all.addAll(testPuppets.values());
        all.addAll(calibPuppets);
        return all;
    }

    private void tickAll() {
        tick++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            Pose pose = player.isDead() ? null : PoseSources.fromVR(player);
            if (pose != null) {
                vrPuppets.computeIfAbsent(id, k -> new Puppet(this, player)).update(player, pose);
            } else {
                Puppet old = vrPuppets.remove(id);
                if (old != null) old.remove();
            }

            Location anchor = testAnchors.get(id);
            if (anchor != null) {
                Puppet test = testPuppets.computeIfAbsent(id, k -> new Puppet(this, player));
                test.update(player, PoseSources.test(player, anchor, tick));
            }
        }
        if (calibOwner != null) {
            Player owner = Bukkit.getPlayer(calibOwner);
            if (owner == null) {
                clearCalibration();
            } else {
                for (int i = 0; i < calibPuppets.size(); i++) {
                    calibPuppets.get(i).update(owner, PoseSources.test(owner, calibAnchors.get(i), tick));
                }
            }
        }
        if (tick % 5 == 0) visibility.refresh();
    }

    private void clearCalibration() {
        calibPuppets.forEach(Puppet::remove);
        calibPuppets.clear();
        calibAnchors.clear();
        calibOwner = null;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTaskLater(host, visibility::refresh, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Puppet p = vrPuppets.remove(id);
        if (p != null) p.remove();
        Puppet t = testPuppets.remove(id);
        if (t != null) t.remove();
        testAnchors.remove(id);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "test" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Run this in game.");
                    return true;
                }
                UUID id = player.getUniqueId();
                if (testAnchors.remove(id) != null) {
                    Puppet t = testPuppets.remove(id);
                    if (t != null) t.remove();
                    player.sendMessage(Component.text("Test puppet removed.", NamedTextColor.YELLOW));
                } else {
                    // Stand the copy 3 blocks in front of the player, facing them.
                    Location eye = player.getLocation();
                    Location anchor = eye.clone().add(PoseSources.dir(eye.getYaw(), 0).multiply(3));
                    anchor.setYaw(PoseSources.wrap(eye.getYaw() + 180f));
                    anchor.setPitch(0);
                    testAnchors.put(id, anchor);
                    player.sendMessage(Component.text("Test puppet spawned. Its head copies your look, its right arm "
                            + "points where you look and its left arm waves. Run /vrpuppet test again to remove it.",
                            NamedTextColor.GREEN));
                }
            }
            case "calibrate" -> {
                if (!(sender instanceof Player player)) return true;
                if (calibOwner != null) {
                    clearCalibration();
                    player.sendMessage(Component.text("Calibration copies removed.", NamedTextColor.YELLOW));
                    return true;
                }
                calibOwner = player.getUniqueId();
                Location base = player.getLocation();
                float yaw = base.getYaw();
                org.bukkit.util.Vector fwd = PoseSources.dir(yaw, 0);
                org.bukkit.util.Vector side = new org.bukkit.util.Vector(-fwd.getZ(), 0, fwd.getX());
                for (int i = 0; i < CALIB.length; i++) {
                    Location a = base.clone().add(fwd.clone().multiply(5)).add(side.clone().multiply((i - 3.5) * 2.0));
                    a.setYaw(PoseSources.wrap(yaw + 180f));
                    a.setPitch(0);
                    Puppet p = new Puppet(this, player);
                    p.offsetOverride = new org.joml.Vector3f(CALIB[i][0], 0, CALIB[i][1]);
                    p.armUpOverride = CALIB[i][2] > 0.5f;
                    p.label = String.valueOf(i + 1);
                    calibPuppets.add(p);
                    calibAnchors.add(a);
                }
                player.sendMessage(Component.text("8 numbered copies spawned 5 blocks ahead. Look straight at them, "
                        + "find the one whose head sits on its neck and whose right arm points at you from the "
                        + "shoulder, then run /vrpuppet pick <number>.", NamedTextColor.GREEN));
            }
            case "pick" -> {
                int n;
                try {
                    n = Integer.parseInt(args.length > 1 ? args[1] : "");
                } catch (NumberFormatException e) {
                    n = -1;
                }
                if (n < 1 || n > CALIB.length) {
                    sender.sendMessage(Component.text("Usage: /vrpuppet pick <1-8>", NamedTextColor.YELLOW));
                    return true;
                }
                float[] c = CALIB[n - 1];
                getConfig().set("model-offset-x", (double) c[0]);
                getConfig().set("model-offset-y", 0.0);
                getConfig().set("model-offset-z", (double) c[1]);
                getConfig().set("arm-model-points-up", c[2] > 0.5f);
                saveConfig();
                config = new PuppetConfig(getConfig());
                clearCalibration();
                vrPuppets.values().forEach(Puppet::remove);
                testPuppets.values().forEach(Puppet::remove);
                sender.sendMessage(Component.text("Saved option " + n + ". Try /vrpuppet test.", NamedTextColor.GREEN));
            }
            case "headoffset" -> {
                if (args.length < 4) {
                    sender.sendMessage(Component.text("Usage: /vrpuppet headoffset <x> <y> <z>  (blocks: x = right, y = up, z = forward)",
                            NamedTextColor.YELLOW));
                    return true;
                }
                try {
                    getConfig().set("head-offset-x", Double.parseDouble(args[1]));
                    getConfig().set("head-offset-y", Double.parseDouble(args[2]));
                    getConfig().set("head-offset-z", Double.parseDouble(args[3]));
                } catch (NumberFormatException e) {
                    sender.sendMessage(Component.text("x y z must be numbers, e.g. /vrpuppet headoffset 0 -0.3 0",
                            NamedTextColor.RED));
                    return true;
                }
                saveConfig();
                config = new PuppetConfig(getConfig());
                sender.sendMessage(Component.text("Head offset set to " + args[1] + " " + args[2] + " " + args[3]
                        + " (saved, applies live).", NamedTextColor.GREEN));
            }
            case "set" -> {
                if (args.length < 3) {
                    sender.sendMessage(Component.text("Usage: /vrpuppet set <config-key> <value>  e.g. /vrpuppet set extra-head-roll-degrees 0",
                            NamedTextColor.YELLOW));
                    return true;
                }
                String key = args[1];
                if (!getConfig().contains(key)) {
                    sender.sendMessage(Component.text("Unknown key. Keys: " + String.join(", ", getConfig().getKeys(false)),
                            NamedTextColor.RED));
                    return true;
                }
                String raw = args[2];
                Object value;
                if (raw.equalsIgnoreCase("true") || raw.equalsIgnoreCase("false")) {
                    value = Boolean.parseBoolean(raw);
                } else {
                    try {
                        value = Double.parseDouble(raw);
                    } catch (NumberFormatException e) {
                        sender.sendMessage(Component.text("Value must be a number or true/false.", NamedTextColor.RED));
                        return true;
                    }
                }
                getConfig().set(key, value);
                saveConfig();
                config = new PuppetConfig(getConfig());
                vrPuppets.values().forEach(Puppet::remove);
                testPuppets.values().forEach(Puppet::remove);
                sender.sendMessage(Component.text("Set " + key + " = " + raw + " (saved).", NamedTextColor.GREEN));
            }
            case "reload" -> {
                reloadConfig();
                config = new PuppetConfig(getConfig());
                vrPuppets.values().forEach(Puppet::remove);
                testPuppets.values().forEach(Puppet::remove);
                sender.sendMessage(Component.text("VRPuppet config reloaded.", NamedTextColor.GREEN));
            }
            default -> {
                sender.sendMessage(Component.text("VRPuppet: " + vrPuppets.size() + " VR player(s) shown as puppets, "
                        + testPuppets.size() + " test puppet(s).", NamedTextColor.AQUA));
                for (Player p : Bukkit.getOnlinePlayers()) {
                    sender.sendMessage(Component.text(" - " + p.getName() + ": " + (VSEData.isVR(p) ? "VR" : "not VR"),
                            NamedTextColor.GRAY));
                }
            }
        }
        return true;
    }
}
