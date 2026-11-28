package com.evdawgy.egp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Photo mode: a free camera near where you stand, for screenshots. Use the Camera item or /photo. */
final class PhotoMode implements Listener {
    private record Saved(Location loc, GameMode mode) {}

    private final EGPPlugin plugin;
    private final Map<UUID, Saved> active = new HashMap<>();

    PhotoMode(EGPPlugin plugin) {
        this.plugin = plugin;
        Items.def("camera", "Camera", NamedTextColor.AQUA, "minecraft:spyglass", 1, "Right-click for photo mode (free camera).");
        Items.recipe("camera", 1, new String[]{"IRI", "IGI"}, "iron around redstone (top) and glass (bottom)",
                'I', Material.IRON_INGOT, 'R', Material.REDSTONE, 'G', Material.GLASS);
        plugin.cmd("photo", (p, a) -> {
            if (active.containsKey(p.getUniqueId()) || Items.count(p, "camera") > 0 || p.hasPermission("egp.admin")) toggle(p);
            else EGPPlugin.msg(p, "You need a Camera (iron, redstone and glass).", NamedTextColor.RED);
        });
    }

    void toggle(Player p) {
        Saved s = active.remove(p.getUniqueId());
        if (s != null) {
            restore(p, s);
            return;
        }
        if (p.isInsideVehicle() || !p.isOnGround()) {
            EGPPlugin.msg(p, "Stand on the ground first.", NamedTextColor.RED);
            return;
        }
        active.put(p.getUniqueId(), new Saved(p.getLocation().clone(), p.getGameMode()));
        p.setGameMode(GameMode.SPECTATOR);
        EGPPlugin.msg(p, "Photo mode! Fly around (within " + radius() + " blocks), press F1 to hide your HUD, F2 for a screenshot. /photo to go back.",
                NamedTextColor.AQUA);
    }

    private int radius() {
        return plugin.getConfig().getInt("photo.radius", 48);
    }

    private void restore(Player p, Saved s) {
        p.teleport(s.loc);
        p.setGameMode(s.mode);
        EGPPlugin.msg(p, "Back to normal.", NamedTextColor.GRAY);
    }

    void restoreAll() {
        for (Map.Entry<UUID, Saved> e : active.entrySet()) {
            Player p = org.bukkit.Bukkit.getPlayer(e.getKey());
            if (p != null) restore(p, e.getValue());
        }
        active.clear();
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !Items.is(e.getItem(), "camera")) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        e.setCancelled(true);
        toggle(e.getPlayer());
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Saved s = active.get(e.getPlayer().getUniqueId());
        if (s == null) return;
        if (!e.getTo().getWorld().equals(s.loc.getWorld()) || e.getTo().distanceSquared(s.loc) > (double) radius() * radius()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        if (active.containsKey(e.getPlayer().getUniqueId()) && e.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE) e.setCancelled(true);
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!active.containsKey(e.getPlayer().getUniqueId())) return;
        String m = e.getMessage().toLowerCase();
        if (!m.startsWith("/photo")) {
            e.setCancelled(true);
            EGPPlugin.msg(e.getPlayer(), "Leave photo mode first (/photo).", NamedTextColor.RED);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Saved s = active.remove(e.getPlayer().getUniqueId());
        if (s != null) restore(e.getPlayer(), s);
    }
}
