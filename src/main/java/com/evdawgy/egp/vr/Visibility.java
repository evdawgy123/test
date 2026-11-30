package com.evdawgy.egp.vr;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Who sees what:
 *  - Non-VR viewers see the puppet, and the real VR player is hidden from them.
 *  - VR viewers (Vivecraft already shows them VR bodies) and the VR player themself see the
 *    real player, never the puppet.
 *  - A test puppet (/vrpuppet test) is visible to everyone, including its owner.
 */
public final class Visibility {
    private final VRPuppet plugin;

    Visibility(VRPuppet plugin) {
        this.plugin = plugin;
    }

    boolean shouldSeePuppet(Player viewer, Puppet puppet, boolean testPuppet) {
        if (testPuppet) return true;
        return !viewer.getUniqueId().equals(puppet.owner()) && !VSEData.isVR(viewer);
    }

    /** Called right after a puppet spawns so nobody sees it for even one frame by mistake. */
    void hideFromViewersWhoShouldNotSee(Puppet puppet) {
        boolean test = plugin.isTestPuppet(puppet);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!shouldSeePuppet(viewer, puppet, test)) {
                for (Entity e : puppet.entities()) viewer.hideEntity(plugin.host, e);
            }
        }
    }

    /** Re-applies every rule. Cheap enough to run a few times a second. */
    void refresh() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            boolean viewerIsVR = VSEData.isVR(viewer);
            // Real VR players: hidden from non-VR viewers only while they have a puppet.
            for (Player vr : Bukkit.getOnlinePlayers()) {
                if (vr == viewer) continue;
                boolean hide = !viewerIsVR && plugin.hasLivePuppet(vr);
                if (hide && viewer.canSee(vr)) viewer.hidePlayer(plugin.host, vr);
                // Keep hidden VR players in the tab list so friends can still see they're online.
                if (hide && !viewer.isListed(vr)) viewer.listPlayer(vr);
                if (!hide && !viewer.canSee(vr)) viewer.showPlayer(plugin.host, vr);
            }
            for (Puppet puppet : plugin.allPuppets()) {
                boolean see = shouldSeePuppet(viewer, puppet, plugin.isTestPuppet(puppet));
                for (Entity e : puppet.entities()) {
                    boolean canSee = viewer.canSee(e);
                    if (see && !canSee) viewer.showEntity(plugin.host, e);
                    if (!see && canSee) viewer.hideEntity(plugin.host, e);
                }
            }
        }
    }

    /** Undo everything (plugin disable). */
    void showAll() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other != viewer && !viewer.canSee(other)) viewer.showPlayer(plugin.host, other);
            }
        }
    }
}
