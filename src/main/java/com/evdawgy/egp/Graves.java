package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

/** Graves: your items wait for you where you died. */
final class Graves implements Listener {
    private final EGPPlugin plugin;
    private final YamlConfiguration yml;
    private final NamespacedKey key;

    Graves(EGPPlugin plugin) {
        this.plugin = plugin;
        yml = Util.load(plugin, "graves.yml");
        key = new NamespacedKey(plugin, "grave");
        plugin.cmd("graves", (p, a) -> {
            boolean any = false;
            for (String id : yml.getKeys(false)) {
                if (!p.getUniqueId().toString().equals(yml.getString(id + ".owner"))) continue;
                Location l = Util.loc(yml.getString(id + ".loc"));
                if (l == null) continue;
                any = true;
                EGPPlugin.msg(p, " Grave from " + yml.getString(id + ".date") + " at " + l.getWorld().getName() + " " + l.getBlockX() + " "
                        + l.getBlockY() + " " + l.getBlockZ(), NamedTextColor.GRAY);
            }
            if (!any) EGPPlugin.msg(p, "You have no graves.", NamedTextColor.GRAY);
        });
    }

    void save() {
        Util.save(plugin, yml, "graves.yml");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        if (e.getKeepInventory() || e.getDrops().isEmpty()) return;
        Player p = e.getEntity();
        Location l = p.getLocation().clone();
        World w = l.getWorld();
        if (l.getY() < w.getMinHeight() + 1) l.setY(w.getMinHeight() + 1);
        Block b = l.getBlock();
        for (int i = 0; i < 10 && !b.isPassable(); i++) b = b.getRelative(0, 1, 0);
        Location at = b.getLocation().add(0.5, 0, 0.5);

        String id = UUID.randomUUID().toString().substring(0, 8);
        yml.set(id + ".owner", p.getUniqueId().toString());
        yml.set(id + ".name", p.getName());
        yml.set(id + ".loc", Util.loc(at));
        yml.set(id + ".date", Util.today());
        yml.set(id + ".time", System.currentTimeMillis());
        yml.set(id + ".xp", e.getDroppedExp());
        yml.set(id + ".items", Util.b64(new ArrayList<>(e.getDrops())));
        save();
        e.getDrops().clear();
        e.setDroppedExp(0);
        spawn(id, at, p);
        EGPPlugin.msg(p, "Your items are in your grave at " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ()
                + ". Right-click it to get them back. (/graves)", NamedTextColor.GRAY);
    }

    private void spawn(String id, Location at, Player p) {
        World w = at.getWorld();
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta sm = (SkullMeta) head.getItemMeta();
        sm.setOwningPlayer(p);
        head.setItemMeta(sm);
        w.spawn(at.clone().add(0, 0.25, 0), ItemDisplay.class, d -> {
            d.setItemStack(head);
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.6f, 0.6f, 0.6f), new AxisAngle4f()));
            tag(d, id);
        });
        w.spawn(at.clone().add(0, 0.9, 0), TextDisplay.class, t -> {
            t.text(Component.text("R.I.P. " + p.getName(), NamedTextColor.GRAY));
            t.setBillboard(Display.Billboard.CENTER);
            tag(t, id);
        });
        w.spawn(at, Interaction.class, i -> {
            i.setInteractionWidth(0.8f);
            i.setInteractionHeight(0.8f);
            tag(i, id);
        });
    }

    private void tag(Entity e, String id) {
        e.setPersistent(true);
        e.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
    }

    @EventHandler
    public void onClick(PlayerInteractEntityEvent e) {
        if (!(e.getRightClicked() instanceof Interaction i)) return;
        String id = i.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ConfigurationSection s = yml.getConfigurationSection(id);
        if (s == null) {
            remove(i, id);
            return;
        }
        boolean owner = p.getUniqueId().toString().equals(s.getString("owner"));
        long publicAfter = plugin.getConfig().getLong("graves.public-after-minutes", 30) * 60000;
        boolean open = publicAfter > 0 && System.currentTimeMillis() - s.getLong("time") > publicAfter;
        if (!owner && !open && !p.hasPermission("egp.admin")) {
            EGPPlugin.msg(p, "This is " + s.getString("name") + "'s grave." + (publicAfter > 0 ? " Anyone can open it "
                    + (publicAfter / 60000) + " minutes after they died." : ""), NamedTextColor.GRAY);
            return;
        }
        for (ItemStack it : Util.items(s.getStringList("items"))) Util.give(p, it);
        p.giveExp(s.getInt("xp"));
        p.playSound(p, Sound.BLOCK_ROOTED_DIRT_BREAK, 1f, 1f);
        EGPPlugin.msg(p, "You got everything back from the grave.", NamedTextColor.GREEN);
        yml.set(id, null);
        save();
        remove(i, id);
    }

    private void remove(Entity near, String id) {
        for (Entity ent : near.getWorld().getNearbyEntities(near.getLocation(), 2, 2, 2)) {
            if (id.equals(ent.getPersistentDataContainer().get(key, PersistentDataType.STRING))) ent.remove();
        }
    }

    @EventHandler
    public void onLoad(EntitiesLoadEvent e) {
        for (Entity ent : e.getEntities()) {
            String id = ent.getPersistentDataContainer().get(key, PersistentDataType.STRING);
            if (id != null && !yml.contains(id)) ent.remove();
        }
    }
}
