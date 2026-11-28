package com.evdawgy.themepark;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** All player interaction: placing stations, planning track, adding cars, riding and dismantling. */
final class CoasterListener implements Listener {
    private final ThemeParkPlugin plugin;

    /** Active planning sessions: player -> session */
    private final Map<UUID, Plan> plans = new HashMap<>();
    /** Pending dismantle confirmations: player -> (coaster id, time) */
    private final Map<UUID, Map.Entry<String, Long>> dismantle = new HashMap<>();
    private long tick;

    private static final class Plan {
        final Coaster coaster;
        final List<Vector> points;
        Spline preview;

        Plan(Coaster coaster) {
            this.coaster = coaster;
            this.points = new ArrayList<>();
            for (Vector v : coaster.points) points.add(v.clone());
            refresh();
        }

        void refresh() {
            preview = points.isEmpty() ? null : Spline.closed(coaster.fullPoints(points));
        }
    }

    CoasterListener(ThemeParkPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ helpers

    private static void say(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text(text, color));
    }

    @Nullable
    private Coaster coasterOf(Entity e) {
        String id = e.getPersistentDataContainer().get(plugin.coasterKey, PersistentDataType.STRING);
        return id == null ? null : plugin.coasters.get(id);
    }

    @Nullable
    Coaster nearestCoaster(Player p, double range) {
        Coaster best = null;
        double bestD = range * range;
        for (Coaster c : plugin.coasters.values()) {
            if (!c.world.equals(p.getWorld())) continue;
            double d = c.stationLocation().distanceSquared(p.getLocation());
            if (d < bestD) {
                bestD = d;
                best = c;
            }
        }
        return best;
    }

    private int count(Player p, ThemeItems.Kind kind) {
        int n = 0;
        for (ItemStack s : p.getInventory().getContents()) if (ThemeItems.kindOf(s) == kind) n += s.getAmount();
        return n;
    }

    private void take(Player p, ThemeItems.Kind kind, int amount) {
        ItemStack[] contents = p.getInventory().getContents();
        for (ItemStack s : contents) {
            if (amount <= 0) break;
            if (ThemeItems.kindOf(s) != kind) continue;
            int t = Math.min(amount, s.getAmount());
            s.setAmount(s.getAmount() - t);
            amount -= t;
        }
    }

    private void give(Player p, ThemeItems.Kind kind, int amount) {
        while (amount > 0) {
            int n = Math.min(64, amount);
            for (ItemStack left : p.getInventory().addItem(ThemeItems.create(kind, n)).values()) {
                p.getWorld().dropItem(p.getLocation(), left);
            }
            amount -= n;
        }
    }

    private Train train(Coaster c) {
        if (c.train == null) c.train = new Train(plugin, c);
        if (!c.train.valid() && c.train.state == Train.State.STOPPED && c.cars > 0 && c.spline != null) c.train.spawn();
        return c.train;
    }

    // ------------------------------------------------------------------ ticking

    void tick() {
        tick++;
        for (Coaster c : plugin.coasters.values()) if (c.train != null) c.train.tick();
        if (tick % 4 == 0) drawPlans();
        dismantle.values().removeIf(e -> System.currentTimeMillis() - e.getValue() > 5000);
    }

    private void drawPlans() {
        for (Map.Entry<UUID, Plan> e : plans.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) continue;
            Plan plan = e.getValue();
            if (!p.getWorld().equals(plan.coaster.world)) continue;
            if (plan.preview != null) {
                for (double s = 0; s < plan.preview.length; s += 0.8) {
                    Vector v = plan.preview.pos(s);
                    if (v.distanceSquared(p.getLocation().toVector()) < 96 * 96) {
                        p.spawnParticle(Particle.END_ROD, v.getX(), v.getY(), v.getZ(), 1, 0, 0, 0, 0);
                    }
                }
            }
            for (Vector v : plan.points) p.spawnParticle(Particle.HAPPY_VILLAGER, v.getX(), v.getY() + 0.3, v.getZ(), 3, 0.1, 0.1, 0.1, 0);
            int need = needed(plan.preview);
            int extra = need - plan.coaster.trackUsed;
            p.sendActionBar(Component.text("Planning " + plan.coaster.name + " | points " + plan.points.size()
                    + " | track " + (extra > 0 ? "needs " + extra + " more (you have " + count(p, ThemeItems.Kind.COASTER_TRACK) + ")"
                    : "OK") + " | right-click the station to finish", NamedTextColor.GOLD));
        }
    }

    private int needed(@Nullable Spline sp) {
        if (sp == null) return 0;
        return (int) Math.ceil(sp.length * plugin.getConfig().getDouble("coaster.track-per-block", 1));
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipes(ThemeItems.RECIPES);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plans.remove(e.getPlayer().getUniqueId());
        if (e.getPlayer().getVehicle() != null) e.getPlayer().leaveVehicle();
    }

    /** ThemePark items are paper underneath; stop them being used in vanilla paper recipes. */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        boolean ours = false;
        for (ItemStack s : e.getInventory().getMatrix()) if (ThemeItems.kindOf(s) != null) ours = true;
        if (!ours) return;
        Recipe r = e.getRecipe();
        if (!(r instanceof Keyed k) || !k.getKey().getNamespace().equals(plugin.getName().toLowerCase(Locale.ROOT))) {
            e.getInventory().setResult(null);
        }
    }

    /** Removes leftover track pieces from older builds or deleted coasters when their chunk loads. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity ent : e.getEntities()) {
            String id = ent.getPersistentDataContainer().get(plugin.coasterKey, PersistentDataType.STRING);
            if (id == null) continue;
            Coaster c = plugin.coasters.get(id);
            Integer gen = ent.getPersistentDataContainer().get(plugin.genKey, PersistentDataType.INTEGER);
            if (c == null || gen == null || gen != c.gen) ent.remove();
        }
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        Coaster c = coasterOf(e.getDismounted());
        if (c != null && c.train != null && c.train.state == Train.State.RUNNING) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ThemeItems.Kind kind = ThemeItems.kindOf(e.getItem());
        if (kind == null) return;
        e.setCancelled(true);

        if (kind == ThemeItems.Kind.COASTER_STATION && e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            placeStation(p, e.getClickedBlock(), e.getBlockFace(), e.getItem());
        } else if (kind == ThemeItems.Kind.TRACK_PLANNER && (e.getAction() == Action.RIGHT_CLICK_BLOCK || e.getAction() == Action.RIGHT_CLICK_AIR)) {
            Plan plan = plans.get(p.getUniqueId());
            if (plan == null) {
                say(p, "Right-click a coaster station with the Track Planner to start planning.", NamedTextColor.YELLOW);
                return;
            }
            if (p.isSneaking()) {
                if (!plan.points.isEmpty()) plan.points.remove(plan.points.size() - 1);
                plan.refresh();
                p.playSound(p, Sound.UI_BUTTON_CLICK, 0.6f, 0.7f);
                return;
            }
            Vector point = e.getClickedBlock() != null
                    ? e.getClickedBlock().getLocation().toVector().add(new Vector(0.5, 1.1, 0.5))
                    : p.getEyeLocation().toVector().add(p.getEyeLocation().getDirection().multiply(5));
            addPoint(p, plan, point);
        }
    }

    private void addPoint(Player p, Plan plan, Vector point) {
        int max = plugin.getConfig().getInt("coaster.max-points", 64);
        double maxDist = plugin.getConfig().getDouble("coaster.max-point-distance", 24);
        if (plan.points.size() >= max) {
            say(p, "That's the most points a coaster can have (" + max + ").", NamedTextColor.RED);
            return;
        }
        Vector prev = plan.points.isEmpty()
                ? plan.coaster.stationPoint().add(plan.coaster.forward().multiply(4))
                : plan.points.get(plan.points.size() - 1);
        double d = prev.distance(point);
        if (d > maxDist) {
            say(p, "Too far from the last point (" + Math.round(d) + " blocks, max " + Math.round(maxDist) + ").", NamedTextColor.RED);
            return;
        }
        if (d < 1.5) {
            say(p, "Too close to the last point.", NamedTextColor.RED);
            return;
        }
        plan.points.add(point);
        plan.refresh();
        p.playSound(p, Sound.BLOCK_NOTE_BLOCK_HAT, 0.7f, 1.4f);
    }

    private void placeStation(Player p, Block clicked, BlockFace face, ItemStack item) {
        if (clicked == null || face != BlockFace.UP) {
            say(p, "Right-click the top of a block to place the station.", NamedTextColor.RED);
            return;
        }
        Block at = clicked.getRelative(BlockFace.UP);
        if (!at.isPassable() || !at.getRelative(BlockFace.UP).isPassable()) {
            say(p, "Not enough room for a station here.", NamedTextColor.RED);
            return;
        }
        for (Coaster c : plugin.coasters.values()) {
            if (c.world.equals(at.getWorld()) && c.stationLocation().distanceSquared(at.getLocation()) < 36) {
                say(p, "Too close to another station.", NamedTextColor.RED);
                return;
            }
        }
        BlockFace facing = p.getFacing();
        Coaster c = new Coaster(UUID.randomUUID().toString().substring(0, 8), p.getUniqueId(), p.getName() + "'s Coaster",
                at.getWorld(), at.getX(), at.getY(), at.getZ(), facing);
        plugin.coasters.put(c.id, c);
        c.buildVisuals(plugin);
        plugin.saveCoasters();
        if (p.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        p.playSound(p, Sound.BLOCK_ANVIL_PLACE, 0.6f, 1.2f);
        say(p, "Station built, facing " + facing.name().toLowerCase() + ". Next: right-click it with a Track Planner, "
                + "click points to lay out the ride, then right-click the station again to build. Add Coaster Cars, then hop in!",
                NamedTextColor.GREEN);
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (!(e.getRightClicked() instanceof Interaction)) return;
        Coaster c = coasterOf(e.getRightClicked());
        if (c == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        ThemeItems.Kind kind = ThemeItems.kindOf(hand);

        if (kind == ThemeItems.Kind.TRACK_PLANNER) {
            planner(p, c);
            return;
        }
        if (kind == ThemeItems.Kind.COASTER_CAR) {
            addCar(p, c, hand);
            return;
        }
        // Board or launch
        if (c.spline == null) {
            say(p, "This coaster has no track yet. Use a Track Planner on the station.", NamedTextColor.YELLOW);
            return;
        }
        if (c.cars == 0) {
            say(p, "This coaster has no cars yet. Right-click the station with a Coaster Car.", NamedTextColor.YELLOW);
            return;
        }
        Train t = train(c);
        if (t.state == Train.State.RUNNING) {
            say(p, "The ride is running - wait for it to come back.", NamedTextColor.YELLOW);
            return;
        }
        if (t.isRider(p)) {
            Location stall = t.simulate();
            if (stall != null) {
                say(p, "The train wouldn't make it up the hill near " + stall.getBlockX() + " " + stall.getBlockY() + " "
                        + stall.getBlockZ() + ". Lower that part of the track (lift hills are coming in the next update).", NamedTextColor.RED);
                return;
            }
            for (Player r : t.riders()) r.playSound(r, Sound.BLOCK_PISTON_EXTEND, 0.8f, 0.6f);
            t.launch();
            return;
        }
        if (!t.board(p)) {
            say(p, "The train is full.", NamedTextColor.YELLOW);
            return;
        }
        say(p, "All aboard! Right-click the station again to launch. Sneak to get off before it leaves.", NamedTextColor.GREEN);
    }

    private void planner(Player p, Coaster c) {
        if (!c.canEdit(p)) {
            say(p, "You can't edit this coaster. Ask the owner to /coaster trust you.", NamedTextColor.RED);
            return;
        }
        Plan plan = plans.get(p.getUniqueId());
        if (plan == null || plan.coaster != c) {
            if (c.train != null && c.train.state == Train.State.RUNNING) {
                say(p, "Wait for the ride to stop before editing.", NamedTextColor.RED);
                return;
            }
            plans.put(p.getUniqueId(), new Plan(c));
            say(p, "Planning " + c.name + ". Right-click blocks (or the air) to add points; sneak + right-click to undo. "
                    + "The ride leaves the station forward and comes back in from behind it. Right-click the station to finish.",
                    NamedTextColor.GOLD);
            return;
        }
        // Finish
        if (plan.points.size() < 2) {
            say(p, "Add at least 2 points first.", NamedTextColor.RED);
            return;
        }
        int need = needed(plan.preview);
        int diff = need - c.trackUsed;
        if (diff > 0 && p.getGameMode() != GameMode.CREATIVE) {
            int have = count(p, ThemeItems.Kind.COASTER_TRACK);
            if (have < diff) {
                say(p, "You need " + diff + " more Coaster Track (you have " + have + ").", NamedTextColor.RED);
                return;
            }
            take(p, ThemeItems.Kind.COASTER_TRACK, diff);
        } else if (diff < 0) {
            give(p, ThemeItems.Kind.COASTER_TRACK, -diff);
        }
        plans.remove(p.getUniqueId());
        if (c.train != null) c.train.remove();
        c.points.clear();
        c.points.addAll(plan.points);
        c.trackUsed = need;
        c.rebuildSpline();
        c.buildVisuals(plugin);
        if (c.cars > 0) train(c);
        plugin.saveCoasters();
        p.playSound(p, Sound.BLOCK_ANVIL_USE, 0.6f, 1.3f);
        say(p, "Track built: " + Math.round(c.spline.length) + " blocks. " + (c.cars == 0 ? "Add a Coaster Car to ride!" : "Hop in!"),
                NamedTextColor.GREEN);
    }

    private void addCar(Player p, Coaster c, ItemStack hand) {
        if (!c.canEdit(p)) {
            say(p, "You can't edit this coaster.", NamedTextColor.RED);
            return;
        }
        int max = plugin.getConfig().getInt("coaster.max-cars", 6);
        if (c.cars >= max) {
            say(p, "This train already has the most cars (" + max + ").", NamedTextColor.RED);
            return;
        }
        if (c.train != null && c.train.state == Train.State.RUNNING) {
            say(p, "Wait for the ride to stop.", NamedTextColor.RED);
            return;
        }
        c.cars++;
        if (p.getGameMode() != GameMode.CREATIVE) hand.setAmount(hand.getAmount() - 1);
        if (c.train != null) c.train.remove();
        if (c.spline != null) train(c);
        plugin.saveCoasters();
        say(p, "Car added (" + c.cars + "/" + max + ").", NamedTextColor.GREEN);
    }

    /** Sneak + punch the station twice to take the coaster apart and get all items back. */
    @EventHandler
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (!(e.getAttacked() instanceof Interaction)) return;
        Coaster c = coasterOf(e.getAttacked());
        if (c == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.isSneaking()) return;
        if (!c.canEdit(p)) {
            say(p, "Only the owner (or trusted players) can take this coaster down.", NamedTextColor.RED);
            return;
        }
        if (c.train != null && c.train.state == Train.State.RUNNING) {
            say(p, "Wait for the ride to stop.", NamedTextColor.RED);
            return;
        }
        Map.Entry<String, Long> pending = dismantle.get(p.getUniqueId());
        if (pending == null || !pending.getKey().equals(c.id)) {
            dismantle.put(p.getUniqueId(), Map.entry(c.id, System.currentTimeMillis()));
            say(p, "Sneak-punch the station again within 5 seconds to take " + c.name + " down. You'll get every item back.",
                    NamedTextColor.YELLOW);
            return;
        }
        dismantle.remove(p.getUniqueId());
        if (c.train != null) c.train.remove();
        c.removeVisuals();
        plugin.coasters.remove(c.id);
        plugin.saveCoasters();
        Location drop = c.stationLocation().add(0, 0.5, 0);
        dropAll(drop, ThemeItems.Kind.COASTER_STATION, 1);
        dropAll(drop, ThemeItems.Kind.COASTER_CAR, c.cars);
        dropAll(drop, ThemeItems.Kind.COASTER_TRACK, c.trackUsed);
        p.playSound(p, Sound.BLOCK_ANVIL_DESTROY, 0.6f, 1.2f);
        say(p, c.name + " taken down. Items dropped at the station.", NamedTextColor.YELLOW);
    }

    private void dropAll(Location at, ThemeItems.Kind kind, int amount) {
        while (amount > 0) {
            int n = Math.min(64, amount);
            Item item = at.getWorld().dropItem(at, ThemeItems.create(kind, n));
            item.setVelocity(new Vector(0, 0.2, 0));
            amount -= n;
        }
    }
}
