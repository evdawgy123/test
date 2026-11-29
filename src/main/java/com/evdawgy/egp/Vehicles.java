package com.evdawgy.egp;

import io.papermc.paper.entity.TeleportFlag;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;

import java.util.*;

/** Vehicles: a drivable car and a helicopter. W/S to go, A/D to steer, space to brake (car) or rise (helicopter). */
final class Vehicles implements Listener {
    private final EGPPlugin plugin;
    private final NamespacedKey typeKey, ownerKey, fuelKey, partKey;
    private final Map<UUID, double[]> motion = new HashMap<>(); // pig -> {speed, vy, rotor}

    record Part(Material m, float x, float y, float z, float sx, float sy, float sz, boolean rotor) {}

    private static final List<Part> CAR = List.of(
            new Part(Material.RED_CONCRETE, -0.6f, 0.25f, -1.0f, 1.2f, 0.45f, 2.0f, false),
            new Part(Material.LIGHT_BLUE_STAINED_GLASS, -0.5f, 0.7f, -0.55f, 1.0f, 0.45f, 0.9f, false),
            new Part(Material.BLACK_CONCRETE, -0.68f, 0, -0.8f, 0.16f, 0.4f, 0.4f, false),
            new Part(Material.BLACK_CONCRETE, 0.52f, 0, -0.8f, 0.16f, 0.4f, 0.4f, false),
            new Part(Material.BLACK_CONCRETE, -0.68f, 0, 0.4f, 0.16f, 0.4f, 0.4f, false),
            new Part(Material.BLACK_CONCRETE, 0.52f, 0, 0.4f, 0.16f, 0.4f, 0.4f, false),
            new Part(Material.YELLOW_CONCRETE, -0.5f, 0.35f, 0.98f, 0.25f, 0.15f, 0.04f, false),
            new Part(Material.YELLOW_CONCRETE, 0.25f, 0.35f, 0.98f, 0.25f, 0.15f, 0.04f, false));
    private static final List<Part> HELI = List.of(
            new Part(Material.LIGHT_GRAY_CONCRETE, -0.6f, 0.1f, -0.9f, 1.2f, 1.0f, 1.6f, false),
            new Part(Material.LIGHT_BLUE_STAINED_GLASS, -0.55f, 0.35f, 0.7f, 1.1f, 0.7f, 0.25f, false),
            new Part(Material.IRON_BLOCK, -0.1f, 0.6f, -2.6f, 0.2f, 0.2f, 1.7f, false),
            new Part(Material.BLACK_CONCRETE, -0.6f, 0, -0.7f, 0.1f, 0.08f, 1.4f, false),
            new Part(Material.BLACK_CONCRETE, 0.5f, 0, -0.7f, 0.1f, 0.08f, 1.4f, false),
            new Part(Material.BLACK_CONCRETE, -0.05f, 1.1f, -0.05f, 0.1f, 0.3f, 0.1f, false),
            new Part(Material.BLACK_CONCRETE, -2.0f, 1.4f, -0.1f, 4.0f, 0.04f, 0.2f, true));

    private static final List<Part> BUMPER = List.of(
            new Part(Material.BLACK_CONCRETE, -0.65f, 0, -0.8f, 1.3f, 0.3f, 1.6f, false),
            new Part(Material.RED_CONCRETE, -0.55f, 0.3f, -0.7f, 1.1f, 0.35f, 1.4f, false),
            new Part(Material.IRON_BLOCK, -0.03f, 0.65f, -0.75f, 0.06f, 1.6f, 0.06f, false));
    private static final Material[] BUMPER_COLORS = {Material.RED_CONCRETE, Material.BLUE_CONCRETE, Material.LIME_CONCRETE,
            Material.YELLOW_CONCRETE, Material.ORANGE_CONCRETE, Material.PURPLE_CONCRETE};

    Vehicles(EGPPlugin plugin) {
        this.plugin = plugin;
        typeKey = new NamespacedKey(plugin, "vehicle");
        ownerKey = new NamespacedKey(plugin, "vehicle_owner");
        fuelKey = new NamespacedKey(plugin, "vehicle_fuel");
        partKey = new NamespacedKey(plugin, "vehicle_part");

        Items.def("car", "Car", NamedTextColor.RED, "minecraft:minecart", 1, "Right-click the ground to park it.",
                "W/S drive, A/D steer, space brakes. Burns coal.", "Owner: sneak + punch to pick up");
        Items.recipe("car", 1, new String[]{"IGI", "IMI", "C C"}, "iron around a glass pane and a minecart, coal blocks as wheels",
                'I', Material.IRON_INGOT, 'G', Material.GLASS_PANE, 'M', Material.MINECART, 'C', Material.COAL_BLOCK);
        Items.def("helicopter", "Helicopter", NamedTextColor.GRAY, "minecraft:elytra", 1, "Right-click the ground to land it.",
                "Space up, sneak down, W/S/A/D fly. Burns coal.", "Owner: sneak + punch to pick up");
        Items.recipe("helicopter", 1, new String[]{"III", " R ", "GMG"}, "iron blades, redstone block, glass-minecart-glass",
                'I', Material.IRON_INGOT, 'R', Material.REDSTONE_BLOCK, 'G', Material.GLASS, 'M', Material.MINECART);
        Items.def("bumper_car", "Bumper Car", NamedTextColor.AQUA, "minecraft:slime_block", 16, "Right-click the ground to place.",
                "W/S drive, A/D steer. No fuel needed. Bump your friends!", "Owner: sneak + punch to pick up");
        Items.recipe("bumper_car", 1, new String[]{"S S", "IMI", "III"}, "slime balls on top, iron-minecart-iron, 3 iron",
                'S', Material.SLIME_BALL, 'I', Material.IRON_INGOT, 'M', Material.MINECART);
        plugin.every(1, this::tick);
    }

    void save() {}

    // ------------------------------------------------------------------ spawning

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlace(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        String id = Items.id(e.getItem());
        if (!"car".equals(id) && !"helicopter".equals(id) && !"bumper_car".equals(id)) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (e.getBlockFace() != BlockFace.UP) {
            EGPPlugin.msg(p, "Right-click the top of a block.", NamedTextColor.RED);
            return;
        }
        Block at = e.getClickedBlock().getRelative(BlockFace.UP);
        if (!at.isPassable() || !at.getRelative(BlockFace.UP).isPassable()) {
            EGPPlugin.msg(p, "Not enough room.", NamedTextColor.RED);
            return;
        }
        Location l = at.getLocation().add(0.5, 0, 0.5);
        l.setY(groundAt(l, l.getY() + 1));
        l.setYaw(p.getLocation().getYaw());
        spawn(l, id, p.getUniqueId());
        if (p.getGameMode() != GameMode.CREATIVE) e.getItem().setAmount(e.getItem().getAmount() - 1);
        EGPPlugin.msg(p, "Right-click it to get in. Put coal or charcoal in your inventory for fuel.", NamedTextColor.GREEN);
    }

    private void spawn(Location l, String type, UUID owner) {
        Pig base = l.getWorld().spawn(l, Pig.class, pig -> {
            pig.setAI(false);
            pig.setGravity(false);
            pig.setInvisible(true);
            pig.setSilent(true);
            pig.setInvulnerable(true);
            pig.setCollidable(false);
            pig.setPersistent(true);
            pig.setRemoveWhenFarAway(false);
            pig.setAdult();
            pig.setAgeLock(true);
            PersistentDataContainer pdc = pig.getPersistentDataContainer();
            pdc.set(typeKey, PersistentDataType.STRING, type);
            pdc.set(ownerKey, PersistentDataType.STRING, owner.toString());
        });
        float yaw = l.getYaw();
        Material color = BUMPER_COLORS[new Random().nextInt(BUMPER_COLORS.length)];
        for (Part part : parts(type)) {
            Material m = type.equals("bumper_car") && part.m == Material.RED_CONCRETE ? color : part.m;
            BlockDisplay d = l.getWorld().spawn(l, BlockDisplay.class, bd -> {
                bd.setBlock(m.createBlockData());
                bd.setPersistent(true);
                bd.setInterpolationDuration(2);
                bd.setTeleportDuration(1);
                bd.getPersistentDataContainer().set(partKey, PersistentDataType.STRING, part.rotor ? "rotor" : "body");
            });
            base.addPassenger(d);
            pose(d, part, yaw, 0, base);
        }
    }

    private void pose(BlockDisplay d, Part part, float yaw, float rotor, Pig base) {
        float lift = (float) -plugin.getConfig().getDouble("vehicles.seat-height", 0.875);
        Matrix4f m = new Matrix4f().translate(0, lift, 0).rotateY((float) Math.toRadians(-yaw));
        if (part.rotor) m.rotateY(rotor);
        m.translate(part.x, part.y, part.z).scale(part.sx, part.sy, part.sz);
        d.setTransformationMatrix(m);
        d.setInterpolationDelay(0);
    }

    private static List<Part> parts(String type) {
        return "car".equals(type) ? CAR : "bumper_car".equals(type) ? BUMPER : HELI;
    }

    // ------------------------------------------------------------------ driving

    private String type(Entity e) {
        return e == null ? null : e.getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMount(PlayerInteractEntityEvent e) {
        Entity base = e.getRightClicked().getVehicle() instanceof Pig pig && type(pig) != null ? pig : e.getRightClicked();
        if (type(base) == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        for (Entity r : base.getPassengers()) {
            if (r instanceof Player) {
                EGPPlugin.msg(p, "Someone is already driving.", NamedTextColor.RED);
                return;
            }
        }
        base.addPassenger(p);
        p.sendActionBar(Util.text("helicopter".equals(type(base)) ? "Space up, sneak down (land to get out), W/S/A/D fly"
                : "W/S drive, A/D steer, space brake, sneak to get out", NamedTextColor.GRAY));
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        if (!(e.getEntity() instanceof Player) || !"helicopter".equals(type(e.getDismounted()))) return;
        Entity b = e.getDismounted();
        if (b.getLocation().getY() - groundAt(b.getLocation(), b.getLocation().getY()) > 1.2) {
            e.setCancelled(true);
            ((Player) e.getEntity()).sendActionBar(Util.text("Land first! (hold sneak to go down)", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (type(e.getEntity()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onPunch(PrePlayerAttackEntityEvent e) {
        Entity hit = e.getAttacked();
        Entity base = hit.getVehicle() instanceof Pig pig && type(pig) != null ? pig : hit;
        String type = type(base);
        if (type == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.isSneaking()) return;
        String owner = base.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (!p.getUniqueId().toString().equals(owner) && !p.hasPermission("egp.admin")) {
            EGPPlugin.msg(p, "That's not your " + type + ".", NamedTextColor.RED);
            return;
        }
        for (Entity r : new ArrayList<>(base.getPassengers())) {
            base.removePassenger(r);
            if (!(r instanceof Player)) r.remove();
        }
        base.remove();
        motion.remove(base.getUniqueId());
        if (p.getGameMode() != GameMode.CREATIVE) Util.give(p, Items.make(type, 1));
    }

    /** Top of the ground below a spot (searching down from {@code fromY}). */
    private double groundAt(Location l, double fromY) {
        World w = l.getWorld();
        int x = l.getBlockX(), z = l.getBlockZ();
        for (int y = (int) Math.floor(fromY); y > Math.max(w.getMinHeight(), fromY - 40); y--) {
            Block b = w.getBlockAt(x, y, z);
            if (b.isCollidable()) {
                BoundingBox box = b.getBoundingBox();
                return box.getHeight() > 0 ? box.getMaxY() : y + 1;
            }
        }
        return fromY - 40;
    }

    private boolean fuel(Player p, Entity base) {
        PersistentDataContainer pdc = base.getPersistentDataContainer();
        int fuel = pdc.getOrDefault(fuelKey, PersistentDataType.INTEGER, 0);
        if (fuel > 0 || p.getGameMode() == GameMode.CREATIVE || !plugin.getConfig().getBoolean("vehicles.need-fuel", true)) {
            pdc.set(fuelKey, PersistentDataType.INTEGER, Math.max(0, fuel - 1));
            return true;
        }
        for (Material m : new Material[]{Material.COAL, Material.CHARCOAL}) {
            if (p.getInventory().containsAtLeast(new ItemStack(m), 1)) {
                p.getInventory().removeItem(new ItemStack(m, 1));
                pdc.set(fuelKey, PersistentDataType.INTEGER, plugin.getConfig().getInt("vehicles.seconds-per-coal", 90) * 20);
                return true;
            }
        }
        p.sendActionBar(Util.text("Out of fuel! Carry coal or charcoal.", NamedTextColor.RED));
        return false;
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!(p.getVehicle() instanceof Pig base)) continue;
            String type = type(base);
            if (type == null) continue;
            double[] st = motion.computeIfAbsent(base.getUniqueId(), k -> new double[3]);
            Input in = p.getCurrentInput();
            if (type.equals("helicopter")) fly(p, base, in, st);
            else drive(p, base, in, st, type.equals("bumper_car"));
        }
    }

    private void drive(Player p, Pig base, Input in, double[] st, boolean bumper) {
        Location l = base.getLocation();
        double max = (bumper ? plugin.getConfig().getDouble("vehicles.bumper-car-speed", 6) : plugin.getConfig().getDouble("vehicles.car-speed", 12)) / 20;
        double v = st[0];
        boolean gas = in.isForward() || in.isBackward();
        if (gas && !bumper && !fuel(p, base)) gas = false;
        if (gas && in.isForward()) v = Math.min(max, v + 0.02);
        else if (gas && in.isBackward()) v = Math.max(-max / 3, v - 0.03);
        else v *= 0.95;
        if (in.isJump()) v *= 0.8;
        if (Math.abs(v) < 0.004) v = 0;
        float yaw = l.getYaw();
        double turn = 4.5 * Math.min(1, Math.abs(v) / 0.15 + 0.2) * Math.signum(v == 0 ? 1 : v);
        if (in.isLeft()) yaw -= turn;
        if (in.isRight()) yaw += turn;
        double rad = Math.toRadians(yaw);
        Location next = l.clone().add(-Math.sin(rad) * v, 0, Math.cos(rad) * v);
        double ground = groundAt(next, l.getY() + 1.05);
        double y = l.getY();
        if (ground > l.getY() + 1.05 || !next.clone().add(0, Math.max(ground, y) - y + 1.2, 0).getBlock().isPassable()) {
            next = l.clone();
            v = 0;
            ground = groundAt(l, l.getY() + 0.05);
        }
        if (ground >= y - 0.01) {
            y = ground;
            st[1] = 0;
        } else {
            st[1] = Math.max(-1.5, st[1] - 0.08);
            y = Math.max(ground, y + st[1]);
        }
        if (next.getBlock().isLiquid()) v *= 0.8;
        next.setY(y);
        next.setYaw(yaw);
        next.setPitch(0);
        if (bumper) v = bump(base, next, v);
        st[0] = v;
        move(base, next, bumper ? "bumper_car" : "car", 0);
        if (v != 0 && base.getTicksLived() % 10 == 0) p.sendActionBar(Util.text(Math.round(Math.abs(v) * 20) + " blocks/s", NamedTextColor.GRAY));
    }

    /** Bumper cars bounce off each other. Returns this car's new speed. */
    private double bump(Pig me, Location next, double v) {
        for (Pig other : next.getWorld().getNearbyEntitiesByType(Pig.class, next, 1.5)) {
            if (other == me || !"bumper_car".equals(type(other))) continue;
            Vector push = other.getLocation().toVector().subtract(next.toVector()).setY(0);
            if (push.lengthSquared() < 1e-4) push = new Vector(1, 0, 0);
            push.normalize();
            double[] os = motion.computeIfAbsent(other.getUniqueId(), k -> new double[3]);
            double orad = Math.toRadians(other.getLocation().getYaw());
            Vector oDir = new Vector(-Math.sin(orad), 0, Math.cos(orad));
            os[0] = 0.35 * Math.signum(push.dot(oDir) == 0 ? 1 : push.dot(oDir)) * Math.max(0.1, Math.abs(v));
            Location ol = other.getLocation().add(push.multiply(0.3));
            ol.setY(groundAt(ol, ol.getY() + 1.05));
            other.teleport(ol, TeleportFlag.EntityState.RETAIN_PASSENGERS);
            next.getWorld().playSound(next, Sound.ENTITY_SLIME_SQUISH, 1f, 0.8f);
            next.getWorld().spawnParticle(Particle.CRIT, next.clone().add(0, 0.6, 0), 10, 0.3, 0.2, 0.3, 0.1);
            return -0.4 * v;
        }
        return v;
    }

    private void fly(Player p, Pig base, Input in, double[] st) {
        Location l = base.getLocation();
        double ground = groundAt(l, l.getY() + 0.05);
        boolean airborne = l.getY() - ground > 0.05;
        boolean engine = (in.isJump() || airborne) && fuel(p, base);
        double max = plugin.getConfig().getDouble("vehicles.helicopter-speed", 16) / 20;
        double v = st[0], vy = st[1];
        if (engine && in.isJump()) vy = Math.min(0.3, vy + 0.03);
        else if (in.isSneak()) vy = Math.max(-0.35, vy - 0.03);
        else vy *= 0.85;
        if (!engine) vy = Math.max(-0.5, vy - 0.06);
        if (engine && in.isForward()) v = Math.min(max, v + 0.015);
        else if (engine && in.isBackward()) v = Math.max(-max / 3, v - 0.015);
        else v *= 0.97;
        float yaw = l.getYaw();
        if (in.isLeft()) yaw -= 3.5f;
        if (in.isRight()) yaw += 3.5f;
        double rad = Math.toRadians(yaw);
        Location next = l.clone().add(-Math.sin(rad) * v, vy, Math.cos(rad) * v);
        if (!next.getBlock().isPassable() || !next.clone().add(0, 1.5, 0).getBlock().isPassable()) {
            next = l.clone().add(0, vy, 0);
            v = 0;
        }
        double g = groundAt(next, Math.max(l.getY(), next.getY()) + 0.05);
        if (next.getY() <= g) {
            next.setY(g);
            vy = 0;
            if (!engine) v *= 0.6;
        }
        if (next.getY() > l.getWorld().getMaxHeight() - 2) next.setY(l.getWorld().getMaxHeight() - 2);
        next.setYaw(yaw);
        next.setPitch(0);
        st[0] = v;
        st[1] = vy;
        if (engine) st[2] += 0.9;
        if (engine && base.getTicksLived() % 4 == 0) base.getWorld().playSound(next, Sound.ENTITY_MINECART_RIDING, 0.3f, 1.8f);
        move(base, next, "helicopter", (float) st[2]);
    }

    private void move(Pig base, Location to, String type, float rotor) {
        base.teleport(to, TeleportFlag.EntityState.RETAIN_PASSENGERS);
        List<Part> parts = parts(type);
        int i = 0;
        for (Entity e : base.getPassengers()) {
            if (!(e instanceof BlockDisplay d)) continue;
            boolean isRotor = "rotor".equals(d.getPersistentDataContainer().get(partKey, PersistentDataType.STRING));
            Part part = null;
            if (isRotor) {
                for (Part pp : parts) if (pp.rotor) part = pp;
            } else {
                while (i < parts.size() && parts.get(i).rotor) i++;
                if (i < parts.size()) part = parts.get(i++);
            }
            if (part != null) pose(d, part, to.getYaw(), rotor, base);
        }
    }
}
