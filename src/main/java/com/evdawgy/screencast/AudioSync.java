package com.evdawgy.screencast;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Plays a screen's audio through OpenAudioMc for players near it, louder when closer.
 * Uses OpenAudioMc's own commands (/oa play, /oa patch, /oa stop) so no API version issues.
 */
final class AudioSync {
    private final ScreenCastPlugin plugin;
    /** screen name -> (player -> last volume sent) */
    private final Map<String, Map<UUID, Integer>> listening = new HashMap<>();

    AudioSync(ScreenCastPlugin plugin) {
        this.plugin = plugin;
    }

    boolean available() {
        Plugin oa = Bukkit.getPluginManager().getPlugin("OpenAudioMc");
        return oa != null && oa.isEnabled();
    }

    void update(Screen screen) {
        Playback pb = screen.playback;
        if (pb == null || pb.audioSource == null || !available()) return;
        Map<UUID, Integer> map = listening.computeIfAbsent(screen.name, k -> new HashMap<>());
        Location c = screen.center();
        int radius = plugin.getConfig().getInt("audio-radius", 32);
        int minVol = plugin.getConfig().getInt("audio-min-volume", 15);

        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean near = p.getWorld().equals(screen.world) && p.getLocation().distance(c) <= radius;
            Integer last = map.get(p.getUniqueId());
            if (near) {
                double d = p.getLocation().distance(c);
                int vol = (int) Math.round(minVol + (100 - minVol) * (1.0 - d / radius));
                if (last == null) {
                    run("oa play " + p.getName() + " " + pb.audioSource + " {\"id\":\"" + pb.audioId
                            + "\",\"startAtMillis\":" + pb.elapsedMillis() + ",\"volume\":" + vol
                            + ",\"fadeTime\":500,\"loop\":" + pb.loop + "}");
                    map.put(p.getUniqueId(), vol);
                } else if (Math.abs(last - vol) >= 5) {
                    run("oa patch " + p.getName() + " " + pb.audioId + " {\"volume\":" + vol + "}");
                    map.put(p.getUniqueId(), vol);
                }
            } else if (last != null) {
                run("oa stop " + p.getName() + " " + pb.audioId);
                map.remove(p.getUniqueId());
            }
        }
    }

    void stop(Screen screen, Playback pb) {
        Map<UUID, Integer> map = listening.remove(screen.name);
        if (map == null || pb == null || !available()) return;
        for (UUID id : map.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) run("oa stop " + p.getName() + " " + pb.audioId);
        }
    }

    void forget(Player p) {
        for (Map<UUID, Integer> m : listening.values()) m.remove(p.getUniqueId());
    }

    private void run(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }
}
