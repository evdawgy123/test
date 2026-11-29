package com.evdawgy.screencast;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class ScreenCastPlugin extends JavaPlugin implements Listener {
    private final Map<String, Screen> screens = new LinkedHashMap<>();
    private final ExecutorService converter = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ScreenCast-Converter");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private AudioSync audio;
    private File videosDir, cacheDir;
    private long tick;

    @Override
    public void onEnable() {
        System.setProperty("java.awt.headless", "true");
        // FFmpeg's native libraries unpack here instead of the (often read-only) home folder.
        File natives = new File(getDataFolder(), "natives");
        natives.mkdirs();
        System.setProperty("org.bytedeco.javacpp.cachedir", natives.getAbsolutePath());

        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        videosDir = new File(getDataFolder(), "videos");
        cacheDir = new File(getDataFolder(), "cache");
        videosDir.mkdirs();
        cacheDir.mkdirs();

        audio = new AudioSync(this);
        loadScreens();
        getServer().getPluginManager().registerEvents(this, this);
        converter.submit(Palette::init);
        MapPackets.init(getLogger());

        Bukkit.getScheduler().runTaskTimer(this, this::tickAll, 1L, 1L);
        getLogger().info("ScreenCast ready. Put video files in " + videosDir.getPath()
                + (audio.available() ? "" : " (OpenAudioMc not found - videos will be silent)"));
    }

    @Override
    public void onDisable() {
        for (Screen s : screens.values()) stopPlayback(s, false);
        converter.shutdownNow();
        saveScreens();
    }

    // ------------------------------------------------------------------ ticking

    private void tickAll() {
        tick++;
        for (Screen s : screens.values()) {
            Playback pb = s.playback;
            if (pb == null) continue;
            if (pb.sender != null) {
                if (tick % 10 == 0 || tick < 3) pb.sender.viewers = viewersOf(s);
                if (pb.finished || !MapPackets.ok) {
                    byte[] lastFrame = pb.sender.latest;
                    if (lastFrame != null) s.showFrame(lastFrame);
                    if (pb.finished) {
                        stopPlayback(s, false);
                        continue;
                    }
                }
            } else {
                byte[] frame = pb.poll();
                if (frame != null) {
                    s.showFrame(frame);
                    // Push straight to nearby players instead of waiting for vanilla's slow item-frame updates.
                    for (Player p : viewersOf(s)) for (int id : s.mapIds) {
                        org.bukkit.map.MapView v = Bukkit.getMap(id);
                        if (v != null) p.sendMap(v);
                    }
                }
                if (pb.finished) {
                    stopPlayback(s, false);
                    continue;
                }
            }
            if (tick % 20 == 0) audio.update(s);
        }
    }

    private List<Player> viewersOf(Screen s) {
        double r = getConfig().getDouble("view-distance", 64);
        org.bukkit.Location c = s.center();
        List<Player> out = new ArrayList<>();
        for (Player p : s.world.getPlayers()) if (p.getLocation().distanceSquared(c) <= r * r) out.add(p);
        return out;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        audio.forget(e.getPlayer());
    }

    private void stopPlayback(Screen s, boolean clear) {
        Playback pb = s.playback;
        if (pb == null) return;
        pb.stop();
        audio.stop(s, pb);
        s.playback = null;
        if (clear) s.clear();
    }

    // ------------------------------------------------------------------ storage

    private File screensFile() {
        return new File(getDataFolder(), "screens.yml");
    }

    private void loadScreens() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(screensFile());
        for (String name : yml.getKeys(false)) {
            ConfigurationSection sec = yml.getConfigurationSection(name);
            if (sec == null) continue;
            Screen s = Screen.load(name, sec);
            if (s != null) screens.put(name.toLowerCase(), s);
        }
    }

    private void saveScreens() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Screen s : screens.values()) s.save(yml.createSection(s.name));
        try {
            yml.save(screensFile());
        } catch (IOException e) {
            getLogger().warning("Couldn't save screens.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ commands

    private void msg(CommandSender s, String text, NamedTextColor color) {
        s.sendMessage(Component.text(text, color));
    }

    /** Sends a message from any thread (hops to the main thread). */
    private Consumer<String> async(CommandSender s) {
        return text -> Bukkit.getScheduler().runTask(this, () -> msg(s, "[ScreenCast] " + text, NamedTextColor.GRAY));
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        if (args.length == 0) {
            help(sender);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create" -> create(sender, args);
            case "resize" -> resize(sender, args);
            case "remove" -> remove(sender, args);
            case "list" -> {
                if (screens.isEmpty()) msg(sender, "No screens yet. Look at a wall and use /screen create <name> <width> <height>.", NamedTextColor.GRAY);
                for (Screen s : screens.values()) {
                    msg(sender, " - " + s.name + ": " + s.width + "x" + s.height + " at " + s.ox + " " + s.oy + " " + s.oz
                            + (s.playback != null ? " (playing)" : ""), NamedTextColor.AQUA);
                }
            }
            case "files" -> {
                String[] files = videosDir.list();
                if (files == null || files.length == 0) {
                    msg(sender, "No files. Upload videos to plugins/ScreenCast/videos.", NamedTextColor.GRAY);
                } else {
                    for (String f : files) msg(sender, " - " + f, NamedTextColor.AQUA);
                }
            }
            case "play" -> play(sender, args);
            case "stop" -> {
                Screen s = args.length > 1 ? screens.get(args[1].toLowerCase()) : null;
                if (s == null) {
                    msg(sender, "Usage: /screen stop <name>", NamedTextColor.YELLOW);
                    return true;
                }
                stopPlayback(s, true);
                msg(sender, "Stopped " + s.name + ".", NamedTextColor.YELLOW);
            }
            default -> help(sender);
        }
        return true;
    }

    private void help(CommandSender s) {
        msg(s, "ScreenCast commands:", NamedTextColor.GOLD);
        msg(s, "/screen create <name> <width> <height>  - look at a wall; it grows right and down from that block", NamedTextColor.GRAY);
        msg(s, "/screen resize <name> <width> <height>", NamedTextColor.GRAY);
        msg(s, "/screen play <name> <link | file:<filename>> [audio source]", NamedTextColor.GRAY);
        msg(s, "/screen stop <name>   /screen remove <name>   /screen list   /screen files", NamedTextColor.GRAY);
    }

    private int[] size(CommandSender sender, String w, String h) {
        try {
            int width = Integer.parseInt(w), height = Integer.parseInt(h);
            int maxW = getConfig().getInt("max-width", 10), maxH = getConfig().getInt("max-height", 6);
            if (width < 1 || height < 1 || width > maxW || height > maxH) {
                msg(sender, "Size must be 1-" + maxW + " wide and 1-" + maxH + " tall.", NamedTextColor.RED);
                return null;
            }
            return new int[]{width, height};
        } catch (NumberFormatException e) {
            msg(sender, "Width and height must be numbers.", NamedTextColor.RED);
            return null;
        }
    }

    private void create(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            msg(sender, "Run this in game while looking at a wall.", NamedTextColor.RED);
            return;
        }
        if (args.length < 4) {
            msg(sender, "Usage: /screen create <name> <width> <height>", NamedTextColor.YELLOW);
            return;
        }
        String name = args[1];
        if (screens.containsKey(name.toLowerCase())) {
            msg(sender, "A screen called " + name + " already exists.", NamedTextColor.RED);
            return;
        }
        int[] wh = size(sender, args[2], args[3]);
        if (wh == null) return;
        Block target = p.getTargetBlockExact(16);
        BlockFace face = p.getTargetBlockFace(16);
        if (target == null || face == null || face == BlockFace.UP || face == BlockFace.DOWN) {
            msg(sender, "Look at the side of a wall block (within 16 blocks).", NamedTextColor.RED);
            return;
        }
        Block start = target.getRelative(face);
        Screen s = new Screen(name, p.getWorld(), start.getX(), start.getY(), start.getZ(), face, wh[0], wh[1]);
        String err = s.build();
        if (err != null) {
            msg(sender, err + " The screen grows to the right and downward from the block you look at.", NamedTextColor.RED);
            return;
        }
        screens.put(name.toLowerCase(), s);
        saveScreens();
        msg(sender, "Created screen " + name + " (" + wh[0] + "x" + wh[1] + "). Play something: /screen play "
                + name + " <link>", NamedTextColor.GREEN);
    }

    private void resize(CommandSender sender, String[] args) {
        if (args.length < 4) {
            msg(sender, "Usage: /screen resize <name> <width> <height>", NamedTextColor.YELLOW);
            return;
        }
        Screen old = screens.get(args[1].toLowerCase());
        if (old == null) {
            msg(sender, "No screen called " + args[1] + ".", NamedTextColor.RED);
            return;
        }
        int[] wh = size(sender, args[2], args[3]);
        if (wh == null) return;
        stopPlayback(old, false);
        old.destroy();
        Screen s = new Screen(old.name, old.world, old.ox, old.oy, old.oz, old.facing, wh[0], wh[1]);
        String err = s.build();
        if (err != null) {
            // put the old size back
            Screen back = new Screen(old.name, old.world, old.ox, old.oy, old.oz, old.facing, old.width, old.height);
            back.build();
            screens.put(old.name.toLowerCase(), back);
            saveScreens();
            msg(sender, err + " Kept the old size.", NamedTextColor.RED);
            return;
        }
        screens.put(old.name.toLowerCase(), s);
        saveScreens();
        msg(sender, "Resized " + s.name + " to " + wh[0] + "x" + wh[1] + ". Videos are re-converted for the new size on next play.",
                NamedTextColor.GREEN);
    }

    private void remove(CommandSender sender, String[] args) {
        Screen s = args.length > 1 ? screens.remove(args[1].toLowerCase()) : null;
        if (s == null) {
            msg(sender, "Usage: /screen remove <name>", NamedTextColor.YELLOW);
            return;
        }
        stopPlayback(s, false);
        s.destroy();
        saveScreens();
        msg(sender, "Removed " + s.name + ".", NamedTextColor.YELLOW);
    }

    private void play(CommandSender sender, String[] args) {
        if (args.length < 3) {
            msg(sender, "Usage: /screen play <name> <link | file:<filename>> [audio source]", NamedTextColor.YELLOW);
            return;
        }
        Screen s = screens.get(args[1].toLowerCase());
        if (s == null) {
            msg(sender, "No screen called " + args[1] + ".", NamedTextColor.RED);
            return;
        }
        String source = args[2];
        boolean isFile = source.toLowerCase().startsWith("file:");
        String audioSource = args.length > 3 ? args[3] : (isFile ? null : VideoConverter.directLink(source));
        if (isFile && audioSource == null && audio.available()) {
            msg(sender, "Tip: files have no audio link. Upload the sound at account.openaudiomc.net/my-files "
                    + "and add it, e.g. /screen play " + s.name + " " + source + " files:mysound.mp3", NamedTextColor.GRAY);
        }

        int fps = Math.max(1, getConfig().getInt("fps", 8));
        boolean dither = getConfig().getBoolean("dithering", false);
        int w = s.pixelWidth(), h = s.pixelHeight();
        File cached = new File(cacheDir, VideoConverter.hash(source + "|" + w + "x" + h + "|" + fps + "|" + dither) + ".scv");
        Consumer<String> progress = async(sender);

        if (cached.isFile()) {
            startPlayback(sender, s, cached, audioSource);
            return;
        }
        msg(sender, "Preparing video for " + s.name + " (first play only, then it's cached)...", NamedTextColor.YELLOW);
        converter.submit(() -> {
            try {
                File input;
                if (isFile) {
                    input = new File(videosDir, source.substring(5));
                    if (!input.isFile()) throw new IOException("No file called " + input.getName() + " in plugins/ScreenCast/videos.");
                } else {
                    String link = VideoConverter.directLink(source);
                    long max = getConfig().getLong("max-download-mb", 500) << 20;
                    input = VideoConverter.download(link, new File(cacheDir, VideoConverter.hash(link) + ".video"), max, progress);
                }
                VideoConverter.convert(input, cached, w, h, fps, dither, progress);
                if (!isFile) {
                    // keep the cache small: the converted copy is all we need
                    //noinspection ResultOfMethodCallIgnored
                    input.delete();
                }
                Bukkit.getScheduler().runTask(this, () -> startPlayback(sender, s, cached, audioSource));
            } catch (Throwable t) {
                getLogger().warning("Conversion failed: " + t);
                progress.accept("Couldn't prepare that video: " + t.getMessage());
            }
        });
    }

    private void startPlayback(CommandSender sender, Screen s, File cached, String audioSource) {
        if (!screens.containsValue(s)) return; // removed while converting
        stopPlayback(s, false);
        try {
            Playback pb = new Playback(cached, audioSource, s.name, getConfig().getBoolean("loop", false));
            s.playback = pb;
            pb.start();
            if (MapPackets.ok) {
                pb.sender = new FrameSender(s, pb);
                pb.sender.viewers = viewersOf(s);
                pb.senderThread = new Thread(pb.sender, "ScreenCast-send-" + s.name);
                pb.senderThread.setDaemon(true);
                pb.senderThread.start();
            }
            audio.update(s);
            msg(sender, "Playing on " + s.name + "." + (audioSource == null ? " (no audio)" : ""), NamedTextColor.GREEN);
        } catch (IOException e) {
            msg(sender, "Couldn't play: " + e.getMessage(), NamedTextColor.RED);
        }
    }
}
