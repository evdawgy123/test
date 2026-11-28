package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/** Pets: put a Pet Collar on an animal and it follows you around. */
final class Pets implements Listener {
    private final EGPPlugin plugin;
    private final NamespacedKey petOwner, myPet, stay;

    Pets(EGPPlugin plugin) {
        this.plugin = plugin;
        petOwner = new NamespacedKey(plugin, "pet_owner");
        myPet = new NamespacedKey(plugin, "my_pet");
        stay = new NamespacedKey(plugin, "pet_stay");
        Items.def("pet_collar", "Pet Collar", NamedTextColor.GOLD, "minecraft:lead", 16, "Right-click an animal to make it your pet.");
        Items.recipe("pet_collar", 1, new String[]{"LGL"}, "leather, gold ingot, leather", 'L', Material.LEATHER, 'G', Material.GOLD_INGOT);
        plugin.cmd("pet", this::command);
        plugin.every(20, this::tick);
    }

    private Mob pet(Player p) {
        String id = p.getPersistentDataContainer().get(myPet, PersistentDataType.STRING);
        if (id == null) return null;
        Entity e = Bukkit.getEntity(UUID.fromString(id));
        return e instanceof Mob m && m.isValid() ? m : null;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCollar(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (!Items.is(hand, "pet_collar")) return;
        e.setCancelled(true);
        if (!(e.getRightClicked() instanceof Animals a) || e.getRightClicked().getPersistentDataContainer().has(petOwner)) {
            EGPPlugin.msg(p, "Pick an animal that isn't someone's pet.", NamedTextColor.RED);
            return;
        }
        if (a instanceof Tameable t && t.isTamed() && !p.equals(t.getOwner())) {
            EGPPlugin.msg(p, "That's someone else's animal.", NamedTextColor.RED);
            return;
        }
        Mob old = pet(p);
        if (old != null) release(old);
        a.getPersistentDataContainer().set(petOwner, PersistentDataType.STRING, p.getUniqueId().toString());
        a.customName(Component.text(p.getName() + "'s pet", NamedTextColor.GOLD));
        a.setCustomNameVisible(true);
        a.setRemoveWhenFarAway(false);
        a.setPersistent(true);
        p.getPersistentDataContainer().set(myPet, PersistentDataType.STRING, a.getUniqueId().toString());
        if (p.getGameMode() != GameMode.CREATIVE) hand.setAmount(hand.getAmount() - 1);
        a.getWorld().spawnParticle(Particle.HEART, a.getLocation().add(0, 1, 0), 6, 0.3, 0.3, 0.3, 0);
        EGPPlugin.msg(p, "You have a new pet! /pet name <name>, /pet stay, /pet follow, /pet call, /pet release", NamedTextColor.GREEN);
    }

    private void release(Mob m) {
        m.getPersistentDataContainer().remove(petOwner);
        m.getPersistentDataContainer().remove(stay);
        m.customName(null);
        m.setCustomNameVisible(false);
    }

    private void command(Player p, String[] a) {
        Mob m = pet(p);
        if (m == null) {
            EGPPlugin.msg(p, "You don't have a pet nearby. Craft a Pet Collar (leather, gold ingot, leather) and use it on an animal.",
                    NamedTextColor.YELLOW);
            return;
        }
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "name" -> {
                if (a.length < 2) return;
                m.customName(Component.text(Util.join(a, 1), NamedTextColor.GOLD));
                EGPPlugin.msg(p, "Renamed.", NamedTextColor.GREEN);
            }
            case "stay" -> {
                m.getPersistentDataContainer().set(stay, PersistentDataType.BYTE, (byte) 1);
                m.getPathfinder().stopPathfinding();
                EGPPlugin.msg(p, "Your pet will stay here.", NamedTextColor.GREEN);
            }
            case "follow" -> {
                m.getPersistentDataContainer().remove(stay);
                EGPPlugin.msg(p, "Your pet will follow you.", NamedTextColor.GREEN);
            }
            case "call" -> {
                m.getPersistentDataContainer().remove(stay);
                m.teleport(p.getLocation());
            }
            case "release" -> {
                release(m);
                p.getPersistentDataContainer().remove(myPet);
                EGPPlugin.msg(p, "Your pet is free.", NamedTextColor.GRAY);
            }
            default -> EGPPlugin.msg(p, "/pet name <name> | stay | follow | call | release", NamedTextColor.YELLOW);
        }
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Mob m = pet(p);
            if (m == null || m.getPersistentDataContainer().has(stay)) continue;
            if (p.getGameMode() == GameMode.SPECTATOR) continue;
            if (!m.getWorld().equals(p.getWorld()) || m.getLocation().distanceSquared(p.getLocation()) > 24 * 24) {
                if (p.isOnGround()) m.teleport(p.getLocation());
            } else if (m.getLocation().distanceSquared(p.getLocation()) > 9) {
                m.getPathfinder().moveTo(p, 1.3);
            }
        }
    }

    boolean isPet(Entity e) {
        return e.getPersistentDataContainer().has(petOwner);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (isPet(e.getEntity()) && e.getCause() != EntityDamageEvent.DamageCause.KILL) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() != null && isPet(e.getTarget())) e.setCancelled(true);
    }
}
