package com.evdawgy.vrpuppet;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.Locale;

/**
 * A VR player's real body is hidden from non-VR players (they see the puppet instead), and Minecraft then
 * refuses to target them by name. This makes /tp and /teleport work on them anyway.
 */
public final class HiddenFixes implements Listener {
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String[] a = e.getMessage().trim().split("\\s+");
        if (a.length < 2 || a.length > 3) return;
        String cmd = a[0].toLowerCase(Locale.ROOT);
        if (!cmd.equals("/tp") && !cmd.equals("/teleport") && !cmd.equals("/minecraft:tp") && !cmd.equals("/minecraft:teleport")) return;
        Player sender = e.getPlayer();
        if (!sender.hasPermission("minecraft.command.teleport")) return;
        Player who = a.length == 3 ? Bukkit.getPlayerExact(a[1]) : sender;
        Player to = Bukkit.getPlayerExact(a[a.length - 1]);
        if (who == null || to == null) return;
        // Only step in when one of them is hidden from the sender; otherwise vanilla handles it.
        if (sender.canSee(to) && sender.canSee(who)) return;
        e.setCancelled(true);
        who.teleport(to);
        sender.sendMessage("Teleported " + who.getName() + " to " + to.getName());
    }
}
