package com.evdawgy.egp.themepark;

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
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** All player interaction with track rides: stations, drawing track, elements, cars, riding and dismantling. */
final class CoasterListener implements Listener {
    private final ThemePark plugin;

    private final Map<UUID, Plan> plans = new HashMap<>();
    private final Map<UUID, Map.Entry<String, Long>> dismantle = new HashMap<>();
    private long tick;

    private static final class Plan {
        final Coaster coaster;
        final List<Vector> points = new ArrayList<>();
        final List<Boolean> drawn = new ArrayList<>();
        /** {from point index, to point index, zone type} added by track elements */
        final List<int[]> autoZones = new ArrayList<>();
        final Deque<Integer> history = new ArrayDeque<>();
        int endIndex;
        boolean drawing;
        long lastClick;
        Spline preview;

        Plan(Coaster c) {
            this.coaster = c;
            endIndex = c.endIndex;
            int keep = endIndex >= 0 ? Math.min(c.points.size(), endIndex + 1) : c.points.size();
            for (int i = 0; i < keep; i++) {
                points.add(c.points.get(i).clone());
                drawn.add(false);
            }
            if (c.spline != null) {
                for (double[] z : c.zones) {
                    if (z.length > 3 && z[3] > 0) autoZones.add(new int[]{nearestKnot(c.spline, z[0]), nearestKnot(c.spline, z[1]), (int) z[2]});
                }
            }
            refresh();
        }

        private static int nearestKnot(Spline sp, double s) {
            int best = 0;
            for (int i = 2; i < sp.knots.length - 1; i++) if (Math.abs(sp.knots[i] - s) < Math.abs(sp.knots[best + 2] - s)) best = i - 2;
            return best;
        }

        Vector last() {
            return points.isEmpty() ? coaster.stationPoint().add(coaster.forward().multiply(4)) : points.get(points.size() - 1);
        }

        void push() {
            history.push(points.size());
        }

        void undo() {
            int to = history.isEmpty() ? Math.max(0, points.size() - 1) : history.pop();
            while (points.size() > to) {
                points.remove(points.size() - 1);
                drawn.remove(drawn.size() - 1);
            }
            autoZones.removeIf(z -> z[1] >= points.size());
            if (endIndex >= points.size()) endIndex = -1;
            refresh();
        }

        void refresh() {
            preview = points.isEmpty() ? null : Spline.closed(coaster.fullPoints(withReturn()));
        }

        /** The points plus, for A-to-B rides, an automatic track back to the station. */
        List<Vector> withReturn() {
            if (endIndex < 0 || endIndex >= points.size()) return points;
            List<Vector> out = new ArrayList<>(points.subList(0, endIndex + 1));
            Vector e = points.get(endIndex);
            Vector before = endIndex > 0 ? points.get(endIndex - 1) : coaster.stationPoint();
            Vector d = e.clone().subtract(before).setY(0);
            d = d.lengthSquared() < 1e-6 ? coaster.forward() : d.normalize();
            Vector a = e.clone().add(d.multiply(6));
            Vector b = coaster.stationPoint().subtract(coaster.forward().multiply(12));
            b.setY(Math.max(b.getY(), Math.min(a.getY(), b.getY() + 4)));
            int steps = Math.max(1, (int) Math.ceil(a.distance(b) / 12));
            for (int i = 0; i <= steps; i++) out.add(a.clone().add(b.clone().subtract(a).multiply(i / (double) steps)));
            return out;
        }
    }

    CoasterListener(ThemePark plugin) {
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
        for (ItemStack s : p.getInventory().getContents()) {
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
        if (c.train == null) {
            c.train = new Train(plugin, c);
            c.train.onStop = () -> serveQueue(c);
        }
        if (!c.train.valid() && c.train.state == Train.State.STOPPED && c.cars > 0 && c.spline != null) c.train.spawn();
        return c.train;
    }

    private static boolean busy(Coaster c) {
        return c.train != null && c.train.state != Train.State.STOPPED;
    }

    static ThemeItems.Kind carKind(Coaster.Style s) {
        return switch (s) {
            case WOODEN -> ThemeItems.Kind.WOODEN_CAR;
            case FLUME -> ThemeItems.Kind.LOG_BOAT;
            case MINE -> ThemeItems.Kind.MINE_CAR;
            case SLIDE -> ThemeItems.Kind.SLIDE_MAT;
            case DARK -> ThemeItems.Kind.DARK_CAR;
            case SKY -> ThemeItems.Kind.GONDOLA;
            default -> ThemeItems.Kind.COASTER_CAR;
        };
    }

    @Nullable
    static Coaster.Style styleOf(ThemeItems.Kind k) {
        for (Coaster.Style s : Coaster.Style.values()) if (carKind(s) == k) return s;
        return null;
    }

    private int maxPoints() {
        return Math.max(plugin.getConfig().getInt("coaster.max-plan-points", 400), plugin.getConfig().getInt("coaster.max-points", 64));
    }

    // ------------------------------------------------------------------ ticking

    void tick() {
        tick++;
        for (Coaster c : plugin.coasters.values()) if (c.train != null) c.train.tick();
        if (tick % 4 == 0) drawPlans();
        if (tick % 5 == 0) redstone();
        dismantle.values().removeIf(e -> System.currentTimeMillis() - e.getValue() > 5000);
    }

    private Vector aim(Player p) {
        Location eye = p.getEyeLocation();
        RayTraceResult hit = p.getWorld().rayTraceBlocks(eye, eye.getDirection(), 24, FluidCollisionMode.NEVER, true);
        if (hit != null && hit.getHitBlock() != null) {
            if (hit.getHitBlockFace() == BlockFace.UP) return hit.getHitBlock().getLocation().toVector().add(new Vector(0.5, 1.1, 0.5));
            return hit.getHitPosition().add(eye.getDirection().multiply(-0.6));
        }
        return eye.toVector().add(eye.getDirection().multiply(6));
    }

    private void drawPlans() {
        for (Map.Entry<UUID, Plan> e : plans.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) continue;
            Plan plan = e.getValue();
            if (!p.getWorld().equals(plan.coaster.world)) continue;
            if (plan.drawing && ThemeItems.kindOf(p.getInventory().getItemInMainHand()) == ThemeItems.Kind.TRACK_PLANNER) {
                Vector target = aim(p);
                Vector last = plan.last();
                double maxDist = plugin.getConfig().getDouble("coaster.max-point-distance", 24);
                double d = last.distance(target);
                if (d >= plugin.getConfig().getDouble("coaster.draw-spacing", 3) && plan.points.size() < maxPoints()) {
                    if (d > maxDist) target = last.clone().add(target.clone().subtract(last).normalize().multiply(maxDist));
                    plan.points.add(target);
                    plan.drawn.add(true);
                    plan.refresh();
                    p.playSound(p, Sound.BLOCK_NOTE_BLOCK_HAT, 0.4f, 1.6f);
                }
                p.spawnParticle(Particle.FLAME, target.getX(), target.getY(), target.getZ(), 2, 0.05, 0.05, 0.05, 0);
            }
            if (plan.preview != null) {
                for (double s = 0; s < plan.preview.length; s += 0.8) {
                    Vector v = plan.preview.pos(s);
                    if (v.distanceSquared(p.getLocation().toVector()) < 96 * 96) {
                        p.spawnParticle(Particle.END_ROD, v.getX(), v.getY(), v.getZ(), 1, 0, 0, 0, 0);
                    }
                }
            }
            if (plan.endIndex >= 0 && plan.endIndex < plan.points.size()) {
                Vector v = plan.points.get(plan.endIndex);
                p.spawnParticle(Particle.HAPPY_VILLAGER, v.getX(), v.getY() + 0.5, v.getZ(), 8, 0.4, 0.4, 0.4, 0);
            }
            int need = needed(plan.preview);
            int extra = need - plan.coaster.trackUsed;
            p.sendActionBar(Component.text((plan.drawing ? "DRAWING - right-click to pause" : "Right-click to draw") + " | sneak+click undo | points "
                    + plan.points.size() + " | track " + (extra > 0 ? "needs " + extra + " more (have " + count(p, ThemeItems.Kind.COASTER_TRACK) + ")"
                    : "OK") + " | click station to finish", NamedTextColor.GOLD));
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
        if (e.getPlayer().getVehicle() != null && coasterOf(e.getPlayer().getVehicle()) != null) e.getPlayer().leaveVehicle();
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        boolean ours = false;
        for (ItemStack s : e.getInventory().getMatrix()) if (ThemeItems.kindOf(s) != null) ours = true;
        if (!ours) return;
        Recipe r = e.getRecipe();
        if (r == null || !com.evdawgy.egp.Api.usesExact(r)) {
            e.getInventory().setResult(null);
        }
    }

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
        boolean right = e.getAction() == Action.RIGHT_CLICK_BLOCK || e.getAction() == Action.RIGHT_CLICK_AIR;
        if (!right) return;
        if (kind.flatRide()) {
            if (e.getAction() == Action.RIGHT_CLICK_BLOCK) plugin.flat.place(p, e.getClickedBlock(), e.getBlockFace(), e.getItem(), kind);
            return;
        }
        switch (kind) {
            case LIFT_MOTOR, BOOSTER, BRAKE -> addZone(p, kind, e.getItem());
            case SCARE_MARKER -> {
                if (p.isSneaking()) ThemeItems.cycleScare(e.getItem());
                else addMarker(p, e.getItem());
            }
            case COASTER_STATION -> {
                if (e.getAction() == Action.RIGHT_CLICK_BLOCK) placeStation(p, e.getClickedBlock(), e.getBlockFace(), e.getItem());
            }
            case TRACK_PLANNER -> plannerClick(p);
            case END_STATION -> endStation(p, e.getClickedBlock(), e.getBlockFace());
            case LOOP, CORKSCREW, HELIX, CAMELBACK, BIG_DROP, BANKED_TURN, LAUNCH_SECTION -> element(p, kind);
            default -> { }
        }
    }

    // ------------------------------------------------------------------ planning

    private void plannerClick(Player p) {
        Plan plan = plans.get(p.getUniqueId());
        if (plan == null) {
            say(p, "Right-click a station with the Track Planner to start planning.", NamedTextColor.YELLOW);
            return;
        }
        long now = System.currentTimeMillis();
        boolean held = now - plan.lastClick < 350; // holding the button repeats clicks; ignore those
        plan.lastClick = now;
        if (held) return;
        if (p.isSneaking()) {
            plan.undo();
            p.playSound(p, Sound.UI_BUTTON_CLICK, 0.6f, 0.7f);
            return;
        }
        plan.drawing = !plan.drawing;
        if (plan.drawing) {
            plan.push();
            say(p, "Drawing! Walk or fly and look where the track should go. Right-click again to pause.", NamedTextColor.GOLD);
        }
        p.playSound(p, Sound.UI_BUTTON_CLICK, 0.6f, plan.drawing ? 1.4f : 0.9f);
    }

    private void endStation(Player p, @Nullable Block clicked, BlockFace face) {
        Plan plan = plans.get(p.getUniqueId());
        if (plan == null || clicked == null || face != BlockFace.UP) {
            say(p, "While planning a ride, right-click the top of a block with this to put the end station there.", NamedTextColor.YELLOW);
            return;
        }
        plan.push();
        plan.points.add(clicked.getLocation().toVector().add(new Vector(0.5, 1.1, 0.5)));
        plan.drawn.add(false);
        plan.endIndex = plan.points.size() - 1;
        plan.drawing = false;
        plan.refresh();
        p.playSound(p, Sound.BLOCK_ANVIL_PLACE, 0.5f, 1.4f);
        say(p, "End station set. Riders get off here and the empty train rides back on its own track. "
                + "Right-click the main station to build.", NamedTextColor.GREEN);
    }

    /** Pre-made track shapes, placed facing the way you look. Sneak to mirror (turn left instead of right). */
    private void element(Player p, ThemeItems.Kind kind) {
        Plan plan = plans.get(p.getUniqueId());
        if (plan == null) {
            say(p, "Start planning a ride first (right-click its station with a Track Planner).", NamedTextColor.YELLOW);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - plan.lastClick < 350) return;
        plan.lastClick = now;
        if (plan.endIndex >= 0) {
            say(p, "This ride already has an end station. Undo it (sneak + right-click with the planner) to add more.", NamedTextColor.RED);
            return;
        }
        Vector P = plan.last();
        double yaw = Math.toRadians(p.getLocation().getYaw());
        Vector f = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector r = new Vector(-f.getZ(), 0, f.getX());
        if (p.isSneaking()) r.multiply(-1);
        Vector up = new Vector(0, 1, 0);
        List<Vector> pts = new ArrayList<>();
        int[] zone = null; // {from offset, to offset, type}; offset -1 = the existing last point
        switch (kind) {
            case LOOP -> {
                double R = 6, w = 3;
                for (int k = 1; k <= 12; k++) {
                    double t = k / 12.0 * Math.PI * 2;
                    pts.add(P.clone().add(f.clone().multiply(R * Math.sin(t))).add(up.clone().multiply(R * (1 - Math.cos(t))))
                            .add(r.clone().multiply(w * t / (Math.PI * 2))));
                }
                pts.add(P.clone().add(r.clone().multiply(w)).add(f.clone().multiply(6)));
            }
            case CORKSCREW -> {
                double L = 18, R = 2.5;
                for (int k = 1; k <= 12; k++) {
                    double t = k / 12.0;
                    pts.add(P.clone().add(f.clone().multiply(L * t)).add(r.clone().multiply(R * Math.sin(2 * Math.PI * t)))
                            .add(up.clone().multiply(R * (1 - Math.cos(2 * Math.PI * t)))));
                }
                pts.add(P.clone().add(f.clone().multiply(L + 5)));
            }
            case HELIX -> {
                Vector c = P.clone().add(r.clone().multiply(7));
                for (int k = 1; k <= 12; k++) {
                    double a = k / 12.0 * Math.PI * 2;
                    pts.add(c.clone().subtract(r.clone().multiply(7 * Math.cos(a))).add(f.clone().multiply(7 * Math.sin(a)))
                            .add(up.clone().multiply(-6 * a / (Math.PI * 2))));
                }
                pts.add(P.clone().add(up.clone().multiply(-6)).add(f.clone().multiply(5)));
            }
            case CAMELBACK -> {
                for (int k = 1; k <= 6; k++) {
                    double t = k / 6.0;
                    pts.add(P.clone().add(f.clone().multiply(22 * t)).add(up.clone().multiply(9 * Math.sin(Math.PI * t))));
                }
                pts.add(P.clone().add(f.clone().multiply(27)));
            }
            case BIG_DROP -> {
                pts.add(P.clone().add(f.clone().multiply(7)).add(up.clone().multiply(12)));
                pts.add(P.clone().add(f.clone().multiply(10)).add(up.clone().multiply(13)));
                pts.add(P.clone().add(f.clone().multiply(13)).add(up.clone().multiply(12)));
                pts.add(P.clone().add(f.clone().multiply(18)).add(up.clone().multiply(1)));
                pts.add(P.clone().add(f.clone().multiply(23)).add(up.clone().multiply(-4)));
                pts.add(P.clone().add(f.clone().multiply(30)).add(up.clone().multiply(-4)));
                zone = new int[]{-1, 1, 1};
            }
            case BANKED_TURN -> {
                Vector c = P.clone().add(r.clone().multiply(8));
                for (int k = 1; k <= 4; k++) {
                    double a = k / 4.0 * Math.PI / 2;
                    pts.add(c.clone().subtract(r.clone().multiply(8 * Math.cos(a))).add(f.clone().multiply(8 * Math.sin(a))));
                }
                pts.add(c.clone().add(f.clone().multiply(8)).add(r.clone().multiply(5)));
            }
            case LAUNCH_SECTION -> {
                for (int k = 1; k <= 4; k++) pts.add(P.clone().add(f.clone().multiply(6 * k)));
                zone = new int[]{-1, 3, 2};
            }
            default -> { }
        }
        if (plan.points.size() + pts.size() > maxPoints()) {
            say(p, "That would go over the point limit (" + maxPoints() + ").", NamedTextColor.RED);
            return;
        }
        plan.drawing = false;
        plan.push();
        int base = plan.points.size();
        for (Vector v : pts) {
            plan.points.add(v);
            plan.drawn.add(false);
        }
        if (zone != null) plan.autoZones.add(new int[]{Math.max(0, base + zone[0]), base + zone[1], zone[2]});
        plan.refresh();
        p.playSound(p, Sound.BLOCK_PISTON_EXTEND, 0.6f, 1.3f);
        say(p, kind.name + " added" + (p.isSneaking() ? " (mirrored)" : "") + ". Sneak + right-click with the planner to undo it.", NamedTextColor.GREEN);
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
        Coaster c = new Coaster(UUID.randomUUID().toString().substring(0, 8), p.getUniqueId(), p.getName() + "'s Ride",
                at.getWorld(), at.getX(), at.getY(), at.getZ(), facing);
        plugin.coasters.put(c.id, c);
        c.buildVisuals(plugin);
        plugin.saveCoasters();
        if (p.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        p.playSound(p, Sound.BLOCK_ANVIL_PLACE, 0.6f, 1.2f);
        say(p, "Station built, facing " + facing.name().toLowerCase() + ". Right-click it with a Track Planner, then right-click to start "
                + "drawing and walk/fly the route. Add track elements, an End Station (optional), then click the station to build.",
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
        Coaster.Style style = kind == null ? null : styleOf(kind);
        if (style != null) {
            addCar(p, c, hand, style);
            return;
        }
        if (c.spline == null) {
            say(p, "This ride has no track yet. Use a Track Planner on the station.", NamedTextColor.YELLOW);
            return;
        }
        if (c.cars == 0) {
            say(p, "This ride has no cars yet. Right-click the station with a car (Coaster Car, Log Boat, Gondola...).", NamedTextColor.YELLOW);
            return;
        }
        Train t = train(c);
        if (t.state != Train.State.STOPPED) {
            joinQueue(p, c);
            return;
        }
        if (t.isRider(p)) {
            Location stall = t.simulate();
            if (stall != null) {
                say(p, "The train wouldn't make it near " + stall.getBlockX() + " " + stall.getBlockY() + " " + stall.getBlockZ()
                        + ". Put a Lift Hill Motor or Booster on the track before it, add a Launch Section, or lower that part.", NamedTextColor.RED);
                return;
            }
            for (Player r : t.riders()) r.playSound(r, Sound.BLOCK_PISTON_EXTEND, 0.8f, 0.6f);
            t.launch();
            return;
        }
        if (t.riders().size() >= c.cars) {
            joinQueue(p, c);
            return;
        }
        if (!pay(p, c)) return;
        if (!t.board(p)) {
            say(p, "The train is full.", NamedTextColor.YELLOW);
            return;
        }
        say(p, "All aboard! Right-click the station again to launch. Sneak to get off before it leaves.", NamedTextColor.GREEN);
    }

    private void planner(Player p, Coaster c) {
        if (!c.canEdit(p)) {
            say(p, "You can't edit this ride. Ask the owner to /coaster trust you.", NamedTextColor.RED);
            return;
        }
        Plan plan = plans.get(p.getUniqueId());
        if (plan == null || plan.coaster != c) {
            if (busy(c)) {
                say(p, "Wait for the ride to stop before editing.", NamedTextColor.RED);
                return;
            }
            plans.put(p.getUniqueId(), new Plan(c));
            say(p, "Planning " + c.name + ". Right-click (air or ground) to start drawing, walk or fly the route, right-click to pause. "
                    + "Sneak + right-click undoes. Hold a track element (loop, corkscrew...) and right-click to add it. "
                    + "Right-click the station to finish.", NamedTextColor.GOLD);
            return;
        }
        finish(p, c, plan);
    }

    private void finish(Player p, Coaster c, Plan plan) {
        if (plan.points.size() < 2) {
            say(p, "Add at least 2 points first.", NamedTextColor.RED);
            return;
        }
        // Smooth hand-drawn points so the ride isn't bumpy.
        List<Vector> pts = new ArrayList<>();
        for (int i = 0; i < plan.points.size(); i++) {
            Vector v = plan.points.get(i);
            if (plan.drawn.get(i) && i > 0 && i < plan.points.size() - 1 && i != plan.endIndex) {
                v = plan.points.get(i - 1).clone().add(v.clone().multiply(2)).add(plan.points.get(i + 1)).multiply(0.25);
            }
            pts.add(v);
        }
        plan.points.clear();
        plan.points.addAll(pts);
        plan.refresh();
        List<Vector> full = plan.withReturn();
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
        int refunded = refund(p, c);
        if (refunded > 0) say(p, "Lift motors, boosters, brakes and scare markers were returned - put them back on the new track.", NamedTextColor.GRAY);
        c.points.clear();
        c.points.addAll(full);
        c.endIndex = plan.endIndex;
        c.trackUsed = need;
        c.rebuildSpline();
        for (int[] z : plan.autoZones) {
            if (z[0] + 2 < c.spline.knots.length && z[1] + 2 < c.spline.knots.length) {
                c.zones.add(new double[]{c.spline.knots[z[0] + 2], c.spline.knots[z[1] + 2], z[2], 1});
            }
        }
        c.buildVisuals(plugin);
        if (c.cars > 0) train(c);
        plugin.saveCoasters();
        p.playSound(p, Sound.BLOCK_ANVIL_USE, 0.6f, 1.3f);
        say(p, "Track built: " + Math.round(c.spline.length) + " blocks. " + (c.cars == 0 ? "Add a car to ride!" : "Hop in!"), NamedTextColor.GREEN);
        com.evdawgy.egp.Api.timeline(p.getName() + " built " + c.name);
    }

    /** Gives back placed lift motors, boosters, brakes and scare markers and clears them. */
    private int refund(Player p, Coaster c) {
        int n = 0;
        for (double[] z : c.zones) {
            if (z.length > 3 && z[3] > 0) continue;
            give(p, zoneKind((int) z[2]), 1);
            n++;
        }
        if (!c.markers.isEmpty()) {
            give(p, ThemeItems.Kind.SCARE_MARKER, c.markers.size());
            n += c.markers.size();
        }
        c.zones.clear();
        c.markers.clear();
        return n;
    }

    private void addCar(Player p, Coaster c, ItemStack hand, Coaster.Style style) {
        if (!c.canEdit(p)) {
            say(p, "You can't edit this ride.", NamedTextColor.RED);
            return;
        }
        int max = plugin.getConfig().getInt("coaster.max-cars", 6);
        if (c.cars >= max) {
            say(p, "This train already has the most cars (" + max + ").", NamedTextColor.RED);
            return;
        }
        if (c.cars > 0 && c.style != style) {
            say(p, "This ride uses " + carKind(c.style).name + "s. Take it down to change the ride type.", NamedTextColor.RED);
            return;
        }
        if (busy(c)) {
            say(p, "Wait for the ride to stop.", NamedTextColor.RED);
            return;
        }
        boolean changed = c.style != style;
        c.style = style;
        c.cars++;
        if (p.getGameMode() != GameMode.CREATIVE) hand.setAmount(hand.getAmount() - 1);
        if (c.train != null) c.train.remove();
        if (changed) c.buildVisuals(plugin);
        if (c.spline != null) train(c);
        plugin.saveCoasters();
        say(p, (changed ? "This is now a " + style.title + "! " : "") + "Car added (" + c.cars + "/" + max + ").", NamedTextColor.GREEN);
    }

    @EventHandler
    public void onAttack(PrePlayerAttackEntityEvent e) {
        if (!(e.getAttacked() instanceof Interaction)) return;
        Coaster c = coasterOf(e.getAttacked());
        if (c == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.isSneaking()) return;
        if (!c.canEdit(p)) {
            say(p, "Only the owner (or trusted players) can take this ride down.", NamedTextColor.RED);
            return;
        }
        if (busy(c)) {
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
        dropAll(drop, carKind(c.style), c.cars);
        dropAll(drop, ThemeItems.Kind.COASTER_TRACK, c.trackUsed);
        for (double[] z : c.zones) if (z.length < 4 || z[3] == 0) dropAll(drop, zoneKind((int) z[2]), 1);
        dropAll(drop, ThemeItems.Kind.SCARE_MARKER, c.markers.size());
        p.playSound(p, Sound.BLOCK_ANVIL_DESTROY, 0.6f, 1.2f);
        say(p, c.name + " taken down. Items dropped at the station.", NamedTextColor.YELLOW);
    }

    // ------------------------------------------------------------------ lifts, boosters, brakes, scare markers

    private static ThemeItems.Kind zoneKind(int type) {
        return switch (type) {
            case 1 -> ThemeItems.Kind.LIFT_MOTOR;
            case 2 -> ThemeItems.Kind.BOOSTER;
            default -> ThemeItems.Kind.BRAKE;
        };
    }

    /** The built track closest to where the player is looking: {coaster, s} or null. */
    @Nullable
    private Map.Entry<Coaster, Double> lookedAtTrack(Player p) {
        RayTraceResult hit = p.getWorld().rayTraceBlocks(p.getEyeLocation(), p.getEyeLocation().getDirection(), 8);
        Vector aim = hit != null ? hit.getHitPosition() : p.getEyeLocation().toVector().add(p.getEyeLocation().getDirection().multiply(3));
        Coaster best = null;
        double bestS = 0, bestD = 9;
        for (Coaster c : plugin.coasters.values()) {
            if (c.spline == null || !c.world.equals(p.getWorld())) continue;
            for (double s = 0; s < c.spline.length; s += 0.5) {
                double d = c.spline.pos(s).distanceSquared(aim);
                if (d < bestD) {
                    bestD = d;
                    best = c;
                    bestS = s;
                }
            }
        }
        return best == null ? null : Map.entry(best, bestS);
    }

    private void addZone(Player p, ThemeItems.Kind kind, ItemStack item) {
        Map.Entry<Coaster, Double> t = lookedAtTrack(p);
        if (t == null) {
            say(p, "Look at a built piece of track and right-click.", NamedTextColor.RED);
            return;
        }
        Coaster best = t.getKey();
        double bestS = t.getValue();
        if (!best.canEdit(p)) {
            say(p, "You can't edit this ride.", NamedTextColor.RED);
            return;
        }
        if (busy(best)) {
            say(p, "Wait for the ride to stop.", NamedTextColor.RED);
            return;
        }
        double from = Math.max(2, bestS - 4), to = Math.min(best.spline.length - Train.BRAKE_ZONE, bestS + 4);
        if (to <= from || best.zoneAt(bestS) != 0) {
            say(p, best.zoneAt(bestS) != 0 ? "That part of the track already has one." : "Too close to the station.", NamedTextColor.RED);
            return;
        }
        int type = kind == ThemeItems.Kind.LIFT_MOTOR ? 1 : kind == ThemeItems.Kind.BOOSTER ? 2 : 3;
        best.zones.add(new double[]{from, to, type, 0});
        if (p.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        rebuild(best);
        p.playSound(p, Sound.BLOCK_PISTON_EXTEND, 0.7f, 1.2f);
        say(p, kind.name + " added to " + best.name + ".", NamedTextColor.GREEN);
    }

    private void addMarker(Player p, ItemStack item) {
        Map.Entry<Coaster, Double> t = lookedAtTrack(p);
        if (t == null) {
            say(p, "Look at a built piece of track and right-click. Sneak + right-click to change the scare.", NamedTextColor.RED);
            return;
        }
        Coaster c = t.getKey();
        if (!c.canEdit(p) || busy(c)) {
            say(p, busy(c) ? "Wait for the ride to stop." : "You can't edit this ride.", NamedTextColor.RED);
            return;
        }
        int mode = ThemeItems.scareOf(item);
        c.markers.add(new double[]{t.getValue(), mode});
        if (p.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        rebuild(c);
        p.playSound(p, Sound.ENTITY_ZOMBIE_AMBIENT, 0.6f, 1.4f);
        say(p, Coaster.SCARES[mode] + " scare added to " + c.name + ".", NamedTextColor.GREEN);
    }

    private void rebuild(Coaster c) {
        if (c.train != null) c.train.remove();
        c.buildVisuals(plugin);
        if (c.cars > 0) train(c);
        plugin.saveCoasters();
    }

    /** Power the block under a station with redstone to launch a train that has riders. */
    private void redstone() {
        for (Coaster c : plugin.coasters.values()) {
            if (!c.world.isChunkLoaded(c.sx >> 4, c.sz >> 4)) continue;
            Block under = c.world.getBlockAt(c.sx, c.sy - 1, c.sz);
            boolean powered = under.isBlockPowered() || under.isBlockIndirectlyPowered();
            if (powered && !c.lastPowered && c.train != null && c.train.state == Train.State.STOPPED && !c.train.riders().isEmpty()
                    && c.train.simulate() == null) {
                for (Player r : c.train.riders()) r.playSound(r, Sound.BLOCK_PISTON_EXTEND, 0.8f, 0.6f);
                c.train.launch();
            }
            c.lastPowered = powered;
        }
    }

    // ------------------------------------------------------------------ tickets & queues

    private boolean pay(Player p, Coaster c) {
        if (c.price <= 0 || p.getUniqueId().equals(c.owner) || p.getGameMode() == GameMode.CREATIVE) return true;
        if (count(p, ThemeItems.Kind.TICKET) < c.price) {
            say(p, "This ride costs " + c.price + " ticket(s). Craft them (paper + gold nugget) or /tickets buy <n>.", NamedTextColor.RED);
            return false;
        }
        take(p, ThemeItems.Kind.TICKET, c.price);
        com.evdawgy.egp.Api.giveCoins(c.owner, (long) c.price * plugin.getConfig().getLong("tickets.owner-coins-per-ticket", 2));
        return true;
    }

    private void joinQueue(Player p, Coaster c) {
        if (c.queue.add(p.getUniqueId())) {
            say(p, "You're #" + c.queue.size() + " in line for " + c.name + ". Stay close to the station!", NamedTextColor.YELLOW);
        } else {
            say(p, "You're already in line (" + (new ArrayList<>(c.queue).indexOf(p.getUniqueId()) + 1) + "/" + c.queue.size() + ").",
                    NamedTextColor.YELLOW);
        }
    }

    private void serveQueue(Coaster c) {
        if (c.queue.isEmpty() || c.train == null) return;
        Location off = c.stationLocation().add(c.forward().getZ() * 2, 0.2, -c.forward().getX() * 2);
        for (Player r : c.train.riders()) {
            r.leaveVehicle();
            r.teleport(off.clone().setDirection(c.forward()));
        }
        Iterator<UUID> it = c.queue.iterator();
        while (it.hasNext() && c.train.riders().size() < c.cars) {
            Player p = Bukkit.getPlayer(it.next());
            it.remove();
            if (p == null || !p.getWorld().equals(c.world) || p.getLocation().distanceSquared(c.stationLocation()) > 20 * 20) continue;
            if (!pay(p, c)) continue;
            c.train.board(p);
            say(p, "Your turn! Right-click the station to launch.", NamedTextColor.GREEN);
        }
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
