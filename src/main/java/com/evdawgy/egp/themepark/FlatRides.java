package com.evdawgy.egp.themepark;

import io.papermc.paper.entity.TeleportFlag;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Matrix4f;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** Flat rides: a carousel and a drop tower. Crafted as kits, boarded by right-clicking, with tickets and a queue. */
final class FlatRides implements Listener {
    enum State { IDLE, COUNTDOWN, RUNNING }

    static final class Ride {
        String id, type;
        UUID owner;
        World world;
        int x, y, z, price;
        State state = State.IDLE;
        int t;
        double angle, speed, height = 0.6, vy;
        final List<ItemDisplay> seats = new ArrayList<>();
        final List<BlockDisplay> movers = new ArrayList<>(); // horse bodies / seat backs, one per seat
        final List<BlockDisplay> poles = new ArrayList<>();
        BlockDisplay carriage;
        final List<Entity> statics = new ArrayList<>();
        Interaction hit;
        final LinkedHashSet<UUID> queue = new LinkedHashSet<>();

        Location center() {
            return new Location(world, x + 0.5, y, z + 0.5);
        }

        boolean carousel() {
            return type.equals("carousel");
        }

        String name() {
            return carousel() ? "Carousel" : "Drop Tower";
        }

        List<Player> riders() {
            List<Player> out = new ArrayList<>();
            for (ItemDisplay s : seats) for (Entity e : s.getPassengers()) if (e instanceof Player p) out.add(p);
            return out;
        }
    }

    private final ThemePark plugin;
    private final NamespacedKey key;
    private final Map<String, Ride> rides = new LinkedHashMap<>();
    private long tick;

    FlatRides(ThemePark plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin.host, "flat_ride");
        load();
    }

    // ------------------------------------------------------------------ storage

    private File file() {
        return new File(plugin.getDataFolder(), "rides.yml");
    }

    private void load() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file());
        for (String id : yml.getKeys(false)) {
            ConfigurationSection s = yml.getConfigurationSection(id);
            World w = s == null ? null : Bukkit.getWorld(s.getString("world", ""));
            if (w == null) continue;
            Ride r = new Ride();
            r.id = id;
            r.type = s.getString("type", "carousel");
            r.owner = UUID.fromString(s.getString("owner"));
            r.world = w;
            r.x = s.getInt("x");
            r.y = s.getInt("y");
            r.z = s.getInt("z");
            r.price = s.getInt("price");
            rides.put(id, r);
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Ride r : rides.values()) {
            yml.set(r.id + ".type", r.type);
            yml.set(r.id + ".owner", r.owner.toString());
            yml.set(r.id + ".world", r.world.getName());
            yml.set(r.id + ".x", r.x);
            yml.set(r.id + ".y", r.y);
            yml.set(r.id + ".z", r.z);
            yml.set(r.id + ".price", r.price);
        }
        try {
            yml.save(file());
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't save rides.yml: " + e.getMessage());
        }
    }

    void shutdown() {
        for (Ride r : rides.values()) despawn(r);
    }

    // ------------------------------------------------------------------ placing

    void place(Player p, Block clicked, BlockFace face, ItemStack item, ThemeItems.Kind kind) {
        if (clicked == null || face != BlockFace.UP) {
            p.sendMessage(Component.text("Right-click the top of the ground.", NamedTextColor.RED));
            return;
        }
        Block base = clicked.getRelative(BlockFace.UP);
        boolean carousel = kind == ThemeItems.Kind.CAROUSEL_KIT;
        int r = carousel ? 3 : 1, h = carousel ? 5 : 16;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = 0; dy < h; dy++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r && dx != 0 && dz != 0 && dy > 1) continue;
                    if (!base.getRelative(dx, dy, dz).isPassable()) {
                        p.sendMessage(Component.text("Not enough room - a " + (carousel ? "carousel needs a clear 7x7 area, 5 tall"
                                : "drop tower needs a clear 3x3 column, 16 tall") + ".", NamedTextColor.RED));
                        return;
                    }
                }
            }
        }
        for (Ride o : rides.values()) {
            if (o.world.equals(base.getWorld()) && o.center().distanceSquared(base.getLocation()) < 100) {
                p.sendMessage(Component.text("Too close to another ride.", NamedTextColor.RED));
                return;
            }
        }
        Ride ride = new Ride();
        ride.id = UUID.randomUUID().toString().substring(0, 8);
        ride.type = carousel ? "carousel" : "tower";
        ride.owner = p.getUniqueId();
        ride.world = base.getWorld();
        ride.x = base.getX();
        ride.y = base.getY();
        ride.z = base.getZ();
        rides.put(ride.id, ride);
        save();
        spawn(ride);
        if (p.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        p.playSound(p, Sound.BLOCK_ANVIL_USE, 0.6f, 1.2f);
        p.sendMessage(Component.text(ride.name() + " built! Right-click it to ride. Owner: /ride price <tickets>, sneak-punch to take it down.",
                NamedTextColor.GREEN));
        com.evdawgy.egp.Api.timeline(p.getName() + " built a " + ride.name());
    }

    // ------------------------------------------------------------------ visuals

    private <T extends Entity> T tagged(T e, Ride r) {
        e.setPersistent(false);
        e.getPersistentDataContainer().set(key, PersistentDataType.STRING, r.id);
        if (e instanceof Display d) {
            d.setViewRange(1.5f);
            d.setTeleportDuration(2);
        }
        return e;
    }

    private BlockDisplay block(Ride r, Location at, Material m, Matrix4f t) {
        return tagged(at.getWorld().spawn(at, BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setTransformationMatrix(t);
        }), r);
    }

    private void spawn(Ride r) {
        despawn(r);
        Location c = r.center();
        int seats = r.carousel() ? 6 : 4;
        if (r.carousel()) {
            r.statics.add(block(r, c, Material.OAK_PLANKS, new Matrix4f().translate(-3.5f, 0, -3.5f).scale(7, 0.1f, 7)));
            r.statics.add(block(r, c, Material.STRIPPED_OAK_LOG, new Matrix4f().translate(-0.3f, 0, -0.3f).scale(0.6f, 4.2f, 0.6f)));
            r.statics.add(block(r, c, Material.RED_WOOL, new Matrix4f().translate(-3.5f, 4.2f, -3.5f).scale(7, 0.3f, 7)));
            r.statics.add(block(r, c, Material.YELLOW_WOOL, new Matrix4f().translate(-2, 4.5f, -2).scale(4, 0.3f, 4)));
        } else {
            r.statics.add(block(r, c, Material.IRON_BLOCK, new Matrix4f().translate(-0.4f, 0, -0.4f).scale(0.8f, 15, 0.8f)));
            r.statics.add(block(r, c, Material.RED_CONCRETE, new Matrix4f().translate(-0.9f, 15, -0.9f).scale(1.8f, 0.6f, 1.8f)));
            r.carriage = block(r, c.clone().add(0, r.height, 0), Material.BLACK_CONCRETE, new Matrix4f().translate(-1.7f, -0.7f, -1.7f).scale(3.4f, 0.3f, 3.4f));
        }
        for (int i = 0; i < seats; i++) {
            r.seats.add(tagged(c.getWorld().spawn(c, ItemDisplay.class), r));
            Material body = r.carousel() ? (i % 2 == 0 ? Material.WHITE_CONCRETE : Material.BROWN_CONCRETE) : Material.YELLOW_CONCRETE;
            r.movers.add(block(r, c, body, new Matrix4f()));
            if (r.carousel()) r.poles.add(block(r, c, Material.GOLD_BLOCK, new Matrix4f().translate(-0.04f, 0, -0.04f).scale(0.08f, 4.2f, 0.08f)));
        }
        r.hit = tagged(c.getWorld().spawn(c, Interaction.class, i -> {
            i.setInteractionWidth(r.carousel() ? 7f : 3.6f);
            i.setInteractionHeight(2.2f);
            i.setResponsive(true);
        }), r);
        layout(r);
    }

    private void despawn(Ride r) {
        for (ItemDisplay s : r.seats) {
            for (Entity e : s.getPassengers()) s.removePassenger(e);
            s.remove();
        }
        r.seats.clear();
        r.movers.forEach(Entity::remove);
        r.movers.clear();
        r.poles.forEach(Entity::remove);
        r.poles.clear();
        r.statics.forEach(Entity::remove);
        r.statics.clear();
        if (r.carriage != null) r.carriage.remove();
        r.carriage = null;
        if (r.hit != null) r.hit.remove();
        r.hit = null;
    }

    /** Puts seats and moving parts where they belong for the current angle/height. */
    private void layout(Ride r) {
        Location c = r.center();
        int n = r.seats.size();
        for (int i = 0; i < n; i++) {
            double a = r.angle + i * Math.PI * 2 / n;
            double rad = r.carousel() ? 2.6 : 1.3;
            double dx = Math.cos(a) * rad, dz = Math.sin(a) * rad;
            double bob = r.carousel() ? 0.35 * Math.sin(r.angle * 3 + i * 1.7) * Math.min(1, r.speed / 0.04) : 0;
            double sy = r.carousel() ? 1.1 + bob : r.height;
            // carousel riders face along the circle; tower riders face outward
            float yaw = r.carousel() ? (float) Math.toDegrees(a) : (float) Math.toDegrees(Math.atan2(-dx, dz));
            Location seat = c.clone().add(dx, sy, dz);
            seat.setYaw(yaw);
            r.seats.get(i).teleport(seat, TeleportFlag.EntityState.RETAIN_PASSENGERS);
            BlockDisplay body = r.movers.get(i);
            float yr = (float) Math.toRadians(-yaw);
            Matrix4f m = r.carousel()
                    ? new Matrix4f().rotateY(yr).translate(-0.2f, -0.55f, -0.55f).scale(0.4f, 0.5f, 1.1f)
                    : new Matrix4f().rotateY(yr).translate(-0.35f, -0.1f, -0.45f).scale(0.7f, 0.9f, 0.12f);
            Location bodyAt = seat.clone();
            bodyAt.setYaw(0);
            body.teleport(bodyAt);
            body.setTransformationMatrix(m);
            body.setInterpolationDelay(0);
            body.setInterpolationDuration(2);
            if (r.carousel()) r.poles.get(i).teleport(c.clone().add(dx, 0.1, dz));
        }
        if (r.carriage != null) r.carriage.teleport(c.clone().add(0, r.height, 0), TeleportFlag.EntityState.RETAIN_PASSENGERS);
    }

    // ------------------------------------------------------------------ running

    void tick() {
        tick++;
        for (Ride r : rides.values()) {
            if (tick % 20 == 0 && r.world.isChunkLoaded(r.x >> 4, r.z >> 4) && (r.hit == null || !r.hit.isValid())) spawn(r);
            if (r.hit == null || !r.hit.isValid()) continue;
            switch (r.state) {
                case IDLE -> { }
                case COUNTDOWN -> {
                    r.t--;
                    if (r.t % 20 == 0 && r.t > 0) for (Player p : r.riders()) p.sendActionBar(Component.text("Starting in " + r.t / 20 + "...", NamedTextColor.YELLOW));
                    if (r.riders().isEmpty()) r.state = State.IDLE;
                    else if (r.t <= 0) {
                        r.state = State.RUNNING;
                        r.t = 0;
                        r.speed = 0;
                        r.vy = 0;
                        for (Player p : r.riders()) p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.2f);
                    }
                }
                case RUNNING -> run(r);
            }
        }
    }

    private void run(Ride r) {
        r.t++;
        boolean done;
        if (r.carousel()) {
            int len = plugin.getConfig().getInt("flat-rides.carousel-length", 25) * 20;
            double target = r.t < len - 60 ? 0.045 : 0;
            r.speed += Math.signum(target - r.speed) * 0.0008;
            if (Math.abs(target - r.speed) < 0.001) r.speed = target;
            r.angle += r.speed;
            if (r.t % 30 == 0 && r.speed > 0.01) r.world.playSound(r.center(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 0.8f + (r.t / 30 % 5) * 0.1f);
            done = r.t >= len && r.speed <= 0;
        } else {
            if (r.t < 200) {
                r.height = 0.6 + 12.4 * (1 - Math.cos(Math.min(1, r.t / 160.0) * Math.PI)) / 2;
                if (r.t % 10 == 0 && r.t < 160) r.world.playSound(r.center(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.5f, 0.8f);
            } else {
                if (r.height > 3) r.vy = Math.min(1.2, r.vy + 0.08);
                else r.vy = Math.max(0.04, r.vy * 0.8);
                r.height = Math.max(0.6, r.height - r.vy);
                if (r.t == 201) r.world.playSound(r.center(), Sound.BLOCK_PISTON_CONTRACT, 1f, 0.5f);
            }
            done = r.t > 200 && r.height <= 0.6;
        }
        layout(r);
        if (done) finish(r);
    }

    private void finish(Ride r) {
        r.state = State.IDLE;
        r.speed = 0;
        r.height = 0.6;
        Location c = r.center();
        double out = r.carousel() ? 4.5 : 2.5;
        for (ItemDisplay s : r.seats) {
            for (Entity e : new ArrayList<>(s.getPassengers())) {
                s.removePassenger(e);
                Location l = s.getLocation();
                Location off = c.clone().add((l.getX() - c.getX()) / Math.max(0.1, l.distance(c)) * out, 0.1,
                        (l.getZ() - c.getZ()) / Math.max(0.1, l.distance(c)) * out);
                off.setY(c.getY());
                e.teleport(off);
                if (e instanceof Player p) p.sendActionBar(Component.text("Thanks for riding the " + r.name() + "!", NamedTextColor.GREEN));
            }
        }
        layout(r);
        Iterator<UUID> it = r.queue.iterator();
        while (it.hasNext()) {
            Player p = Bukkit.getPlayer(it.next());
            it.remove();
            if (p == null || !p.getWorld().equals(r.world) || p.getLocation().distanceSquared(c) > 20 * 20) continue;
            if (!board(p, r)) break;
        }
    }

    // ------------------------------------------------------------------ riders

    private int tickets(Player p) {
        int n = 0;
        for (ItemStack s : p.getInventory().getContents()) if (ThemeItems.kindOf(s) == ThemeItems.Kind.TICKET) n += s.getAmount();
        return n;
    }

    private boolean pay(Player p, Ride r) {
        if (r.price <= 0 || p.getUniqueId().equals(r.owner) || p.getGameMode() == GameMode.CREATIVE) return true;
        if (tickets(p) < r.price) {
            p.sendMessage(Component.text("The " + r.name() + " costs " + r.price + " ticket(s). Craft them or /tickets buy <n>.", NamedTextColor.RED));
            return false;
        }
        int left = r.price;
        for (ItemStack s : p.getInventory().getContents()) {
            if (left <= 0) break;
            if (ThemeItems.kindOf(s) != ThemeItems.Kind.TICKET) continue;
            int t = Math.min(left, s.getAmount());
            s.setAmount(s.getAmount() - t);
            left -= t;
        }
        com.evdawgy.egp.Api.giveCoins(r.owner, (long) r.price * plugin.getConfig().getLong("tickets.owner-coins-per-ticket", 2));
        return true;
    }

    /** Seats a player. Returns false if the ride is full. */
    private boolean board(Player p, Ride r) {
        for (ItemDisplay s : r.seats) {
            if (!s.getPassengers().isEmpty()) continue;
            if (!pay(p, r)) return true;
            if (p.isInsideVehicle()) p.leaveVehicle();
            s.addPassenger(p);
            if (r.state == State.IDLE) {
                r.state = State.COUNTDOWN;
                r.t = plugin.getConfig().getInt("flat-rides.countdown", 8) * 20;
            }
            p.sendMessage(Component.text("Hold on! The " + r.name() + " starts soon. Sneak to get off before it starts.", NamedTextColor.GREEN));
            return true;
        }
        return false;
    }

    private Ride rideOf(Entity e) {
        String id = e.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return id == null ? null : rides.get(id);
    }

    @EventHandler
    public void onClick(PlayerInteractEntityEvent e) {
        Ride r = rideOf(e.getRightClicked());
        if (r == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (r.riders().contains(p)) return;
        if (r.state == State.RUNNING || !board(p, r)) {
            if (r.queue.add(p.getUniqueId())) {
                p.sendMessage(Component.text("You're #" + r.queue.size() + " in line for the " + r.name() + ". Stay nearby!", NamedTextColor.YELLOW));
            }
        }
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        Ride r = rideOf(e.getDismounted());
        if (r != null && r.state == State.RUNNING) e.setCancelled(true);
    }

    @EventHandler
    public void onPunch(PrePlayerAttackEntityEvent e) {
        Ride r = rideOf(e.getAttacked());
        if (r == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.isSneaking() || !(e.getAttacked() instanceof Interaction)) return;
        if (!p.getUniqueId().equals(r.owner) && !p.hasPermission("themepark.admin")) {
            p.sendMessage(Component.text("Only the owner can take this ride down.", NamedTextColor.RED));
            return;
        }
        if (r.state == State.RUNNING) {
            p.sendMessage(Component.text("Wait for the ride to stop.", NamedTextColor.RED));
            return;
        }
        despawn(r);
        rides.remove(r.id);
        save();
        r.world.dropItem(r.center().add(0, 0.5, 0), ThemeItems.create(r.carousel() ? ThemeItems.Kind.CAROUSEL_KIT : ThemeItems.Kind.DROP_TOWER_KIT, 1));
        p.sendMessage(Component.text(r.name() + " taken down.", NamedTextColor.YELLOW));
    }

    // ------------------------------------------------------------------ command

    void command(Player p, String[] args) {
        Ride best = null;
        double bd = 12 * 12;
        for (Ride r : rides.values()) {
            if (!r.world.equals(p.getWorld())) continue;
            double d = r.center().distanceSquared(p.getLocation());
            if (d < bd) {
                bd = d;
                best = r;
            }
        }
        if (best == null) {
            p.sendMessage(Component.text("Stand near a carousel or drop tower. (/coaster recipes for the kits)", NamedTextColor.RED));
            return;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("price")) {
            if (!p.getUniqueId().equals(best.owner) && !p.hasPermission("themepark.admin")) {
                p.sendMessage(Component.text("Only the owner can set the price.", NamedTextColor.RED));
                return;
            }
            best.price = ThemePark.safeInt(args[1]);
            save();
            p.sendMessage(Component.text("The " + best.name() + " now costs " + best.price + " ticket(s).", NamedTextColor.GREEN));
            return;
        }
        p.sendMessage(Component.text(best.name() + " - owner " + Bukkit.getOfflinePlayer(best.owner).getName() + ", price " + best.price
                + " ticket(s), " + best.queue.size() + " in line. Owner: /ride price <tickets>", NamedTextColor.GOLD));
    }
}
