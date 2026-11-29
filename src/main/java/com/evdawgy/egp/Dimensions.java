package com.evdawgy.egp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/** The six dimensions: their worlds, borders, portals, spawn platforms, boss arenas, ores and mobs. */
final class Dimensions implements Listener {
    private final EGPPlugin plugin;
    private final YamlConfiguration yml;
    final Map<String, World> worlds = new LinkedHashMap<>();
    /** portal interior block key -> target ("home" or a dimension id) */
    private final Map<String, String> portals = new HashMap<>();
    private final Set<String> placedOres = new HashSet<>();
    private final Map<UUID, Long> portalCool = new HashMap<>();
    final NamespacedKey mobKey, returnKey;
    private final Random rng = new Random();

    record MobDef(EntityType type, String name, double hp, double scale, Material helmet) {}

    static final Map<String, List<MobDef>> MOBS = Map.of(
            "sky", List.of(new MobDef(EntityType.PHANTOM, "Storm Phantom", 30, 1.3, null), new MobDef(EntityType.PILLAGER, "Sky Raider", 30, 1, null)),
            "sunken", List.of(new MobDef(EntityType.DROWNED, "Drowned Knight", 36, 1.1, Material.TURTLE_HELMET), new MobDef(EntityType.GUARDIAN, "Reef Guardian", 30, 1, null)),
            "clockwork", List.of(new MobDef(EntityType.HUSK, "Rust Walker", 30, 1, Material.CHAINMAIL_HELMET), new MobDef(EntityType.SILVERFISH, "Cog Mite", 12, 1.6, null),
                    new MobDef(EntityType.IRON_GOLEM, "Scrap Golem", 50, 0.65, null)),
            "fungal", List.of(new MobDef(EntityType.ZOMBIE, "Sporeling", 30, 1, Material.RED_MUSHROOM_BLOCK), new MobDef(EntityType.CAVE_SPIDER, "Cap Crawler", 20, 1.4, null)),
            "frozen", List.of(new MobDef(EntityType.STRAY, "Frostbound", 30, 1, Material.ICE), new MobDef(EntityType.POLAR_BEAR, "Ice Bear", 45, 1.2, null)),
            "dream", List.of(new MobDef(EntityType.ENDERMAN, "Nightmare", 40, 0.8, null), new MobDef(EntityType.ZOMBIE, "Sleepwalker", 30, 1, Material.WHITE_WOOL)));

    Dimensions(EGPPlugin plugin) {
        this.plugin = plugin;
        mobKey = new NamespacedKey(plugin, "dim_mob");
        returnKey = new NamespacedKey(plugin, "dim_return");
        yml = Util.load(plugin, "dimensions.yml");
        for (String s : yml.getStringList("portals")) {
            String[] a = s.split("\\|");
            if (a.length == 2) portals.put(a[0], a[1]);
        }
        placedOres.addAll(yml.getStringList("placed-ores"));
        for (DimItems.Dim d : DimItems.DIMS) {
            if (!plugin.getConfig().getBoolean("dimensions.enabled." + d.id(), true)) continue;
            try {
                create(d.id());
            } catch (Throwable t) {
                plugin.getLogger().severe("Couldn't create the " + d.title() + " world: " + t);
                t.printStackTrace();
            }
        }
        plugin.cmd("dim", this::command);
        plugin.every(10, this::particles);
        plugin.every(100, this::environment);
        plugin.every(200, this::spawnMobs);
        plugin.every(40, this::targetMobs);
        plugin.every(20 * 60, this::save);
    }

    static String worldName(String id) {
        return "egp_" + id;
    }

    static Material frame(String id) {
        return switch (id) {
            case "sky" -> Material.QUARTZ_BLOCK;
            case "sunken" -> Material.PRISMARINE;
            case "clockwork" -> Material.COPPER_BLOCK;
            case "fungal" -> Material.MOSS_BLOCK;
            case "frozen" -> Material.SNOW_BLOCK;
            default -> Material.PINK_WOOL;
        };
    }

    private static Material floor(String id) {
        return switch (id) {
            case "sky" -> Material.SMOOTH_QUARTZ;
            case "sunken" -> Material.PRISMARINE_BRICKS;
            case "clockwork" -> Material.CUT_COPPER;
            case "fungal" -> Material.MUSHROOM_STEM;
            case "frozen" -> Material.PACKED_ICE;
            default -> Material.PINK_CONCRETE;
        };
    }

    String dimOf(World w) {
        for (Map.Entry<String, World> e : worlds.entrySet()) if (e.getValue().equals(w)) return e.getKey();
        return null;
    }

    // ------------------------------------------------------------------ worlds

    private void create(String id) {
        World.Environment env = id.equals("fungal") ? World.Environment.NETHER : World.Environment.NORMAL;
        World w = new WorldCreator(worldName(id)).generator(new DimGen(id)).environment(env).createWorld();
        if (w == null) return;
        worlds.put(id, w);
        WorldBorder b = w.getWorldBorder();
        b.setCenter(0, 0);
        b.setSize(plugin.getConfig().getDouble("dimensions.size", 1200));
        if (!yml.getBoolean(id + ".built")) build(id, w);
        Location spawn = spawn(id);
        if (spawn != null) w.setSpawnLocation(spawn);
    }

    Location spawn(String id) {
        World w = worlds.get(id);
        String s = yml.getString(id + ".spawn");
        return w == null || s == null ? null : Util.loc(s);
    }

    Location arena(String id) {
        String s = yml.getString(id + ".arena");
        return s == null ? null : Util.loc(s);
    }

    private int surface(String id, World w, int x, int z) {
        switch (id) {
            case "sky" -> {
                for (int y = 150; y >= 55; y--) if (w.getBlockAt(x, y, z).getType().isSolid()) return y + 1;
                return -1;
            }
            case "sunken" -> {
                for (int y = 89; y > w.getMinHeight(); y--) if (w.getBlockAt(x, y, z).getType().isSolid()) return y + 1;
                return 40;
            }
            case "fungal" -> {
                for (int y = 15; y < 100; y++) {
                    if (w.getBlockAt(x, y - 1, z).getType().isSolid() && w.getBlockAt(x, y, z).isPassable() && w.getBlockAt(x, y + 1, z).isPassable()) return y;
                }
                return 50;
            }
            default -> {
                return w.getHighestBlockYAt(x, z) + 1;
            }
        }
    }

    /** Spawn platform with a portal home, and the boss arena. Built once. */
    private void build(String id, World w) {
        plugin.getLogger().info("Building spawn and boss arena in the " + DimItems.dim(id).title() + "...");
        int sy = id.equals("sunken") ? 91 : surface(id, w, 0, 0);
        if (sy < 0) sy = 100;
        Material fl = floor(id);
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                w.getBlockAt(x, sy - 1, z).setType(fl);
                for (int y = 0; y < 4; y++) w.getBlockAt(x, sy + y, z).setType(Material.AIR);
            }
        }
        // return portal frame (4 wide, 5 tall) at z = 4
        Material frame = frame(id);
        List<String> interior = new ArrayList<>();
        for (int x = -1; x <= 2; x++) {
            for (int y = 0; y <= 4; y++) {
                Block b = w.getBlockAt(x, sy + y, 4);
                boolean edge = x == -1 || x == 2 || y == 0 || y == 4;
                if (edge) b.setType(frame);
                else {
                    b.setType(Material.AIR);
                    interior.add(Util.key(b));
                }
            }
        }
        for (String k : interior) portals.put(k, "home");
        Location spawn = new Location(w, 0.5, sy, 0.5, 180, 0);
        yml.set(id + ".spawn", Util.loc(spawn));

        // Boss arena 300 blocks east
        int ax = 300, az = 0;
        int ay = id.equals("sky") ? 110 : surface(id, w, ax, az);
        Material fill = id.equals("sunken") ? Material.WATER : Material.AIR;
        for (int x = -15; x <= 15; x++) {
            for (int z = -15; z <= 15; z++) {
                if (x * x + z * z > 15 * 15) continue;
                w.getBlockAt(ax + x, ay - 1, az + z).setType(fl);
                if (id.equals("sky")) w.getBlockAt(ax + x, ay - 2, az + z).setType(Material.STONE);
                for (int y = 0; y < 14; y++) w.getBlockAt(ax + x, ay + y, az + z).setType(fill);
            }
        }
        for (int a = 0; a < 12; a++) {
            double ang = a * Math.PI / 6;
            int px = ax + (int) Math.round(Math.cos(ang) * 14), pz = az + (int) Math.round(Math.sin(ang) * 14);
            for (int y = 0; y < 6; y++) w.getBlockAt(px, ay + y, pz).setType(frame);
            w.getBlockAt(px, ay + 6, pz).setType(id.equals("fungal") ? Material.SHROOMLIGHT : Material.SEA_LANTERN);
        }
        Block altar = w.getBlockAt(ax, ay, az);
        altar.setType(Material.LODESTONE);
        yml.set(id + ".arena", Util.loc(altar.getLocation().add(0.5, 1, 0.5)));
        yml.set(id + ".built", true);
        save();
    }

    void save() {
        List<String> list = new ArrayList<>();
        portals.forEach((k, v) -> list.add(k + "|" + v));
        yml.set("portals", list);
        yml.set("placed-ores", new ArrayList<>(placedOres));
        Util.save(plugin, yml, "dimensions.yml");
    }

    /** Fixed times of day and weather per dimension. */
    private void environment() {
        for (Map.Entry<String, World> e : worlds.entrySet()) {
            World w = e.getValue();
            switch (e.getKey()) {
                case "clockwork" -> w.setTime(6000);
                case "frozen" -> {
                    w.setTime(18000);
                    if (!w.hasStorm()) w.setStorm(true);
                }
                case "dream" -> w.setTime(12600);
                default -> { }
            }
        }
    }

    // ------------------------------------------------------------------ portals

    @EventHandler(priority = EventPriority.HIGH)
    public void onLight(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        String id = Items.id(e.getItem());
        if (id == null || !id.endsWith("_key")) return;
        String dim = id.substring(0, id.length() - 4);
        if (DimItems.dim(dim) == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!worlds.containsKey(dim)) {
            EGPPlugin.msg(p, "That dimension is turned off on this server.", NamedTextColor.RED);
            return;
        }
        if (worlds.containsValue(p.getWorld())) {
            EGPPlugin.msg(p, "Portals to other dimensions can only be built in the normal world.", NamedTextColor.RED);
            return;
        }
        Material frame = frame(dim);
        if (e.getClickedBlock().getType() != frame) {
            EGPPlugin.msg(p, "Build the frame out of " + Util.pretty(frame.name()) + " (like a nether portal) and right-click it.", NamedTextColor.RED);
            return;
        }
        Block start = e.getClickedBlock().getRelative(e.getBlockFace());
        List<Block> inside = findInside(start, frame);
        if (inside == null) {
            EGPPlugin.msg(p, "That's not a closed frame. Make a rectangle of " + Util.pretty(frame.name())
                    + " at least 2 wide and 3 tall inside, then right-click the inside edge of it.", NamedTextColor.RED);
            return;
        }
        for (Block b : inside) portals.put(Util.key(b), dim);
        save();
        if (p.getGameMode() != GameMode.CREATIVE) e.getItem().setAmount(e.getItem().getAmount() - 1);
        p.getWorld().playSound(start.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 0.8f, 1.2f);
        EGPPlugin.msg(p, "The portal to the " + DimItems.dim(dim).title() + " is open! Walk in.", DimItems.dim(dim).color());
    }

    /** Air blocks enclosed by the frame in a vertical plane, or null. */
    private static List<Block> findInside(Block start, Material frame) {
        if (!start.getType().isAir()) return null;
        for (int axis = 0; axis < 2; axis++) {
            List<Block> found = new ArrayList<>();
            Deque<Block> todo = new ArrayDeque<>();
            Set<String> seen = new HashSet<>();
            todo.add(start);
            boolean ok = true;
            while (!todo.isEmpty() && ok) {
                Block b = todo.poll();
                if (!seen.add(Util.key(b))) continue;
                if (b.getType() == frame) continue;
                if (!b.getType().isAir()) {
                    ok = false;
                    break;
                }
                found.add(b);
                if (found.size() > 60) ok = false;
                int[][] dirs = axis == 0 ? new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}} : new int[][]{{0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
                for (int[] d : dirs) todo.add(b.getRelative(d[0], d[1], d[2]));
            }
            if (!ok) continue;
            int minA = Integer.MAX_VALUE, maxA = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            for (Block b : found) {
                int a = axis == 0 ? b.getX() : b.getZ();
                minA = Math.min(minA, a);
                maxA = Math.max(maxA, a);
                minY = Math.min(minY, b.getY());
                maxY = Math.max(maxY, b.getY());
            }
            if (maxA - minA >= 1 && maxY - minY >= 2) return found;
        }
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (e.getFrom().getBlockX() == e.getTo().getBlockX() && e.getFrom().getBlockY() == e.getTo().getBlockY()
                && e.getFrom().getBlockZ() == e.getTo().getBlockZ()) return;
        String target = portals.get(Util.key(e.getTo().getBlock()));
        if (target == null) return;
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        if (now - portalCool.getOrDefault(p.getUniqueId(), 0L) < 4000) return;
        portalCool.put(p.getUniqueId(), now);
        if (target.equals("home")) goHome(p);
        else enter(p, target);
    }

    void enter(Player p, String dim) {
        Location spawn = spawn(dim);
        if (spawn == null) return;
        if (!worlds.containsValue(p.getWorld())) {
            Location back = p.getLocation().clone().subtract(p.getLocation().getDirection().setY(0).normalize().multiply(2));
            p.getPersistentDataContainer().set(returnKey, PersistentDataType.STRING, Util.loc(back));
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_PORTAL_TRAVEL, 0.4f, 1.4f);
        p.teleportAsync(spawn).thenRun(() -> {
            DimItems.Dim d = DimItems.dim(dim);
            p.showTitle(net.kyori.adventure.title.Title.title(Util.text(d.title(), d.color()),
                    Util.text("Boss arena: 300 blocks east. Portal home is behind you.", NamedTextColor.GRAY)));
        });
    }

    void goHome(Player p) {
        String s = p.getPersistentDataContainer().get(returnKey, PersistentDataType.STRING);
        Location to = s == null ? null : Util.loc(s);
        if (to == null) to = Bukkit.getWorlds().get(0).getSpawnLocation();
        p.teleportAsync(to);
    }

    private void particles() {
        Map<String, Integer> budget = new HashMap<>();
        for (Map.Entry<String, String> e : portals.entrySet()) {
            Block b = Util.block(e.getKey());
            if (b == null || !b.getWorld().isChunkLoaded(b.getX() >> 4, b.getZ() >> 4)) continue;
            String w = b.getWorld().getName();
            if (budget.merge(w, 1, Integer::sum) > 400) continue;
            boolean near = false;
            for (Player p : b.getWorld().getPlayers()) if (p.getLocation().distanceSquared(b.getLocation()) < 32 * 32) near = true;
            if (!near) continue;
            Particle part = e.getValue().equals("home") ? Particle.PORTAL : Particle.REVERSE_PORTAL;
            b.getWorld().spawnParticle(part, b.getLocation().add(0.5, 0.5, 0.5), 4, 0.25, 0.4, 0.25, 0.02);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreakFrame(BlockBreakEvent e) {
        Block b = e.getBlock();
        boolean isFrame = false;
        for (DimItems.Dim d : DimItems.DIMS) if (b.getType() == frame(d.id())) isFrame = true;
        if (!isFrame) return;
        for (BlockFace f : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            String target = portals.get(Util.key(b.getRelative(f)));
            if (target == null) continue;
            if (target.equals("home") && !e.getPlayer().hasPermission("egp.admin")) {
                e.setCancelled(true);
                EGPPlugin.msg(e.getPlayer(), "This is the way home - it can't be broken.", NamedTextColor.RED);
                return;
            }
            removePortal(b.getRelative(f));
            EGPPlugin.msg(e.getPlayer(), "The portal closed.", NamedTextColor.GRAY);
            return;
        }
    }

    private void removePortal(Block from) {
        Deque<Block> todo = new ArrayDeque<>(List.of(from));
        while (!todo.isEmpty()) {
            Block b = todo.poll();
            if (portals.remove(Util.key(b)) == null) continue;
            for (BlockFace f : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) todo.add(b.getRelative(f));
        }
        save();
    }

    // ------------------------------------------------------------------ ores

    @EventHandler(ignoreCancelled = true)
    public void onPlaceOre(BlockPlaceEvent e) {
        String dim = dimOf(e.getBlock().getWorld());
        if (dim != null && e.getBlock().getType() == DimGen.ore(dim)) placedOres.add(Util.key(e.getBlock()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMineOre(BlockBreakEvent e) {
        String dim = dimOf(e.getBlock().getWorld());
        if (dim == null || e.getBlock().getType() != DimGen.ore(dim)) return;
        if (placedOres.remove(Util.key(e.getBlock()))) return;
        if (e.getPlayer().getGameMode() == GameMode.CREATIVE) return;
        e.setDropItems(false);
        e.setExpToDrop(4);
        e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation().add(0.5, 0.5, 0.5), Items.make(dim + "_gem", 1 + rng.nextInt(2)));
    }

    // ------------------------------------------------------------------ mobs

    private void spawnMobs() {
        int cap = plugin.getConfig().getInt("dimensions.mob-cap", 6);
        for (Map.Entry<String, World> e : worlds.entrySet()) {
            String id = e.getKey();
            World w = e.getValue();
            for (Player p : w.getPlayers()) {
                if (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE) continue;
                int near = 0;
                for (LivingEntity le : w.getNearbyLivingEntities(p.getLocation(), 40)) if (le.getPersistentDataContainer().has(mobKey)) near++;
                if (near >= cap) continue;
                Location at = spot(id, w, p.getLocation());
                if (at == null) continue;
                List<MobDef> defs = MOBS.get(id);
                MobDef def = defs.get(rng.nextInt(defs.size()));
                if (def.type == EntityType.GUARDIAN && !at.getBlock().isLiquid()) continue;
                spawn(def, at);
            }
        }
    }

    LivingEntity spawn(MobDef def, Location at) {
        Entity ent = at.getWorld().spawnEntity(at, def.type);
        if (!(ent instanceof LivingEntity le)) return null;
        le.customName(Util.text(def.name, NamedTextColor.RED));
        le.getPersistentDataContainer().set(mobKey, PersistentDataType.STRING, def.name);
        setAttr(le, Attribute.MAX_HEALTH, def.hp);
        le.setHealth(def.hp);
        if (def.scale != 1) setAttr(le, Attribute.SCALE, def.scale);
        if (def.helmet != null && le.getEquipment() != null) {
            le.getEquipment().setHelmet(new ItemStack(def.helmet));
            le.getEquipment().setHelmetDropChance(0);
        }
        if (le instanceof Drowned d && d.getEquipment() != null) d.getEquipment().setItemInMainHand(new ItemStack(Material.TRIDENT));
        if (le instanceof Mob m) m.setRemoveWhenFarAway(true);
        return le;
    }

    static void setAttr(LivingEntity le, Attribute a, double v) {
        AttributeInstance inst = le.getAttribute(a);
        if (inst != null) inst.setBaseValue(v);
    }

    private Location spot(String id, World w, Location near) {
        for (int tries = 0; tries < 6; tries++) {
            double ang = rng.nextDouble() * Math.PI * 2, dist = 14 + rng.nextDouble() * 14;
            int x = (int) (near.getX() + Math.cos(ang) * dist), z = (int) (near.getZ() + Math.sin(ang) * dist);
            if (!w.getWorldBorder().isInside(new Location(w, x, 64, z))) continue;
            if (id.equals("sunken")) {
                int y = near.getBlockY() + rng.nextInt(9) - 4;
                Block b = w.getBlockAt(x, y, z);
                if (b.isLiquid()) return b.getLocation().add(0.5, 0, 0.5);
                continue;
            }
            if (id.equals("fungal")) {
                for (int y = near.getBlockY() - 8; y < near.getBlockY() + 8; y++) {
                    if (w.getBlockAt(x, y - 1, z).getType().isSolid() && w.getBlockAt(x, y, z).isPassable() && w.getBlockAt(x, y + 1, z).isPassable()) {
                        return new Location(w, x + 0.5, y, z + 0.5);
                    }
                }
                continue;
            }
            if (id.equals("sky") && rng.nextBoolean()) return new Location(w, x + 0.5, near.getY() + 8, z + 0.5); // flyers
            int y = surface(id, w, x, z);
            if (y > 0 && w.getBlockAt(x, y - 1, z).getType().isSolid() && Math.abs(y - near.getY()) < 24) return new Location(w, x + 0.5, y, z + 0.5);
        }
        return null;
    }

    /** Golems and bears don't attack by themselves; point them at players. */
    private void targetMobs() {
        for (World w : worlds.values()) {
            for (Mob m : w.getEntitiesByClass(Mob.class)) {
                if (!m.getPersistentDataContainer().has(mobKey) && !m.getPersistentDataContainer().has(Bosses.BOSS)) continue;
                if (!(m instanceof IronGolem || m instanceof PolarBear || m instanceof Ravager)) continue;
                if (m.getTarget() instanceof Player t && t.isValid() && t.getGameMode() == GameMode.SURVIVAL) continue;
                Player best = null;
                double bd = 20 * 20;
                for (Player p : w.getPlayers()) {
                    if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) continue;
                    double d = p.getLocation().distanceSquared(m.getLocation());
                    if (d < bd) {
                        bd = d;
                        best = p;
                    }
                }
                if (best != null) m.setTarget(best);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(EntityCombustEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(mobKey) || e.getEntity().getPersistentDataContainer().has(Bosses.BOSS)) e.setCancelled(true);
    }

    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        if (!e.getEntity().getPersistentDataContainer().has(mobKey)) return;
        String dim = dimOf(e.getEntity().getWorld());
        if (dim != null && rng.nextDouble() < plugin.getConfig().getDouble("dimensions.mob-gem-chance", 0.3)) {
            e.getDrops().add(Items.make(dim + "_gem", 1));
        }
    }

    // ------------------------------------------------------------------ command

    private void command(Player p, String[] a) {
        if (a.length >= 2 && a[0].equalsIgnoreCase("tp") && p.hasPermission("egp.admin")) {
            if (!worlds.containsKey(a[1])) {
                EGPPlugin.msg(p, "Dimensions: " + String.join(", ", worlds.keySet()), NamedTextColor.RED);
                return;
            }
            enter(p, a[1]);
            return;
        }
        if (a.length >= 1 && a[0].equalsIgnoreCase("home") && p.hasPermission("egp.admin")) {
            goHome(p);
            return;
        }
        EGPPlugin.msg(p, "Dimensions - build a portal frame (like a nether portal) and right-click it with the key:", NamedTextColor.GOLD);
        for (DimItems.Dim d : DimItems.DIMS) {
            if (!worlds.containsKey(d.id())) continue;
            EGPPlugin.msg(p, " " + d.title() + ": frame of " + Util.pretty(frame(d.id()).name()) + ", key = 4 " + Util.pretty(d.keyPart().name())
                    + " around an ender pearl", d.color());
        }
        if (p.hasPermission("egp.admin")) EGPPlugin.msg(p, "Admin: /dim tp <sky|sunken|clockwork|fungal|frozen|dream>, /dim home", NamedTextColor.GRAY);
    }
}
