package com.evdawgy.egp;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;

/** One boss per dimension, summoned at its arena altar with a Boss Sigil. */
final class Bosses implements Listener {
    static NamespacedKey BOSS;

    record Def(EntityType type, String name, double hp, double scale, double damage) {}

    static final Map<String, Def> DEFS = Map.of(
            "sky", new Def(EntityType.PHANTOM, "Tempest Wyrm", 300, 6, 10),
            "sunken", new Def(EntityType.ELDER_GUARDIAN, "Leviathan Queen", 400, 1.6, 10),
            "clockwork", new Def(EntityType.IRON_GOLEM, "Iron Colossus", 450, 2.6, 16),
            "fungal", new Def(EntityType.RAVAGER, "Mother Spore", 380, 1.4, 12),
            "frozen", new Def(EntityType.STRAY, "Frost Lich", 350, 2.2, 9),
            "dream", new Def(EntityType.WITHER_SKELETON, "Nightmare King", 420, 2.2, 13));

    private static final class Fight {
        final String dim;
        final LivingEntity boss;
        final BossBar bar;
        final List<Entity> adds = new ArrayList<>();
        int t;
        boolean split;

        Fight(String dim, LivingEntity boss, BossBar bar) {
            this.dim = dim;
            this.boss = boss;
            this.bar = bar;
        }
    }

    private final EGPPlugin plugin;
    private final Map<String, Fight> fights = new HashMap<>();
    private final Set<UUID> viewers = new HashSet<>();
    private final Random rng = new Random();

    Bosses(EGPPlugin plugin) {
        this.plugin = plugin;
        BOSS = new NamespacedKey(plugin, "boss");
        plugin.every(20, this::tick);
    }

    void shutdown() {
        for (Fight f : fights.values()) end(f, false);
        fights.clear();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSummon(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        if (e.getClickedBlock().getType() != Material.LODESTONE) return;
        String id = Items.id(e.getItem());
        if (id == null || !id.endsWith("_sigil")) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        String dim = plugin.dimensions.dimOf(p.getWorld());
        String sigilDim = id.substring(0, id.length() - 6);
        Location arena = dim == null ? null : plugin.dimensions.arena(dim);
        if (dim == null || !dim.equals(sigilDim) || arena == null || arena.distanceSquared(e.getClickedBlock().getLocation().add(0.5, 1, 0.5)) > 4) {
            EGPPlugin.msg(p, "Use this sigil on the altar in the " + DimItems.dim(sigilDim).title() + "'s boss arena.", NamedTextColor.RED);
            return;
        }
        Fight f = fights.get(dim);
        if (f != null && f.boss.isValid()) {
            EGPPlugin.msg(p, "The boss is already here!", NamedTextColor.RED);
            return;
        }
        if (!Items.take(p, id, 1)) return;
        summon(dim, arena.clone().add(0, dim.equals("sky") ? 8 : 2, 0));
    }

    private void summon(String dim, Location at) {
        Def d = DEFS.get(dim);
        World w = at.getWorld();
        w.strikeLightningEffect(at);
        w.playSound(at, Sound.ENTITY_WITHER_SPAWN, 2f, 0.7f);
        LivingEntity boss = (LivingEntity) w.spawnEntity(at, d.type);
        boss.customName(Component.text(d.name, DimItems.dim(dim).color()));
        boss.setCustomNameVisible(true);
        boss.getPersistentDataContainer().set(BOSS, PersistentDataType.STRING, dim);
        Dimensions.setAttr(boss, Attribute.MAX_HEALTH, d.hp);
        boss.setHealth(d.hp);
        Dimensions.setAttr(boss, Attribute.SCALE, d.scale);
        Dimensions.setAttr(boss, Attribute.ATTACK_DAMAGE, d.damage);
        Dimensions.setAttr(boss, Attribute.KNOCKBACK_RESISTANCE, 0.8);
        if (boss instanceof Mob m) m.setRemoveWhenFarAway(false);
        boss.setPersistent(false);
        if (boss instanceof Stray s && s.getEquipment() != null) s.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
        if (boss instanceof WitherSkeleton ws && ws.getEquipment() != null) ws.getEquipment().setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
        BossBar bar = BossBar.bossBar(Component.text(d.name, DimItems.dim(dim).color()), 1f, BossBar.Color.PURPLE, BossBar.Overlay.NOTCHED_10);
        fights.put(dim, new Fight(dim, boss, bar));
        for (Player p : w.getPlayers()) {
            p.showTitle(net.kyori.adventure.title.Title.title(Component.text(d.name, DimItems.dim(dim).color()), Component.text("has awoken!", NamedTextColor.GRAY)));
        }
    }

    private void tick() {
        for (Fight f : new ArrayList<>(fights.values())) {
            if (!f.boss.isValid()) {
                end(f, false);
                fights.remove(f.dim);
                continue;
            }
            f.t++;
            f.adds.removeIf(a -> !a.isValid());
            double max = Objects.requireNonNull(f.boss.getAttribute(Attribute.MAX_HEALTH)).getValue();
            f.bar.progress((float) Math.max(0, Math.min(1, f.boss.getHealth() / max)));
            List<Player> near = new ArrayList<>();
            for (Player p : f.boss.getWorld().getPlayers()) {
                boolean in = p.getLocation().distanceSquared(f.boss.getLocation()) < 60 * 60;
                if (in) {
                    near.add(p);
                    p.showBossBar(f.bar);
                } else p.hideBossBar(f.bar);
            }
            List<Player> targets = near.stream().filter(p -> p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE).toList();
            if (f.boss instanceof Mob m && !targets.isEmpty() && !(m.getTarget() instanceof Player)) m.setTarget(targets.get(rng.nextInt(targets.size())));
            if (targets.isEmpty()) continue;
            Player victim = targets.get(rng.nextInt(targets.size()));
            boolean half = f.boss.getHealth() < max / 2;
            World w = f.boss.getWorld();
            switch (f.dim) {
                case "sky" -> {
                    if (f.t % 3 == 0) w.strikeLightning(victim.getLocation());
                    if (f.t % 15 == 0) adds(f, EntityType.PHANTOM, "Storm Phantom", 2, 20);
                    if (half && f.t % 7 == 0) {
                        for (Player p : targets) p.setVelocity(p.getLocation().toVector().subtract(f.boss.getLocation().toVector()).normalize().multiply(1.4).setY(0.6));
                        w.playSound(f.boss.getLocation(), Sound.ENTITY_BREEZE_WIND_BURST, 2f, 0.6f);
                    }
                }
                case "sunken" -> {
                    if (f.t % 12 == 0) adds(f, EntityType.DROWNED, "Drowned Knight", 3, 30);
                    if (f.t % 8 == 0) {
                        victim.setVelocity(new Vector(0, 1.5, 0));
                        w.spawnParticle(Particle.BUBBLE_COLUMN_UP, victim.getLocation(), 60, 0.5, 1.5, 0.5, 0.1);
                        w.playSound(victim.getLocation(), Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_INSIDE, 2f, 0.8f);
                    }
                }
                case "clockwork" -> {
                    if (f.t % 6 == 0) {
                        w.playSound(f.boss.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 2f, 0.5f);
                        w.spawnParticle(Particle.EXPLOSION, f.boss.getLocation(), 6, 2, 0.2, 2, 0);
                        for (Player p : targets) {
                            if (p.getLocation().distanceSquared(f.boss.getLocation()) < 49) {
                                p.damage(8, f.boss);
                                p.setVelocity(new Vector(0, 1.1, 0));
                            }
                        }
                    }
                    if (half && !f.split) {
                        f.split = true;
                        w.playSound(f.boss.getLocation(), Sound.ENTITY_IRON_GOLEM_DAMAGE, 2f, 0.5f);
                        adds(f, EntityType.IRON_GOLEM, "Scrap Golem", 3, 60);
                    }
                }
                case "fungal" -> {
                    if (f.t % 5 == 0) {
                        Location at = victim.getLocation();
                        w.spawn(at, AreaEffectCloud.class, c -> {
                            c.setRadius(3.5f);
                            c.setDuration(100);
                            c.setColor(Color.fromRGB(0x6abf40));
                            c.addCustomEffect(new PotionEffect(PotionEffectType.POISON, 80, 1), true);
                        });
                    }
                    if (f.t % 15 == 0) adds(f, EntityType.ZOMBIE, "Sporeling", 3, 30);
                }
                case "frozen" -> {
                    if (f.t % 5 == 0) {
                        for (Player p : targets) {
                            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 1));
                            p.setFreezeTicks(Math.min(p.getMaxFreezeTicks() + 60, p.getFreezeTicks() + 120));
                            w.spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1, 0), 40, 1, 1, 1, 0.02);
                        }
                    }
                    if (f.t % 15 == 0) adds(f, EntityType.STRAY, "Frostbound", 3, 30);
                }
                case "dream" -> {
                    if (f.t % 8 == 0) {
                        Location behind = victim.getLocation().subtract(victim.getLocation().getDirection().setY(0).normalize().multiply(2));
                        behind.setY(victim.getLocation().getY());
                        if (behind.getBlock().isPassable()) {
                            w.spawnParticle(Particle.PORTAL, f.boss.getLocation(), 60, 0.5, 1, 0.5, 0.5);
                            f.boss.teleport(behind);
                            w.playSound(behind, Sound.ENTITY_ENDERMAN_TELEPORT, 1.5f, 0.5f);
                        }
                    }
                    if (f.t % 12 == 0) for (Player p : targets) p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 100, 0));
                    if (half && !f.split) {
                        f.split = true;
                        for (int i = 0; i < 3; i++) {
                            Location l = f.boss.getLocation().add(rng.nextInt(9) - 4, 0, rng.nextInt(9) - 4);
                            LivingEntity decoy = (LivingEntity) w.spawnEntity(l, EntityType.WITHER_SKELETON);
                            decoy.customName(Component.text("Nightmare King", DimItems.dim("dream").color()));
                            decoy.setCustomNameVisible(true);
                            Dimensions.setAttr(decoy, Attribute.SCALE, 2.2);
                            Dimensions.setAttr(decoy, Attribute.MAX_HEALTH, 1);
                            decoy.setHealth(1);
                            decoy.setPersistent(false);
                            decoy.getPersistentDataContainer().set(plugin.dimensions.mobKey, PersistentDataType.STRING, "decoy");
                            f.adds.add(decoy);
                        }
                        w.playSound(f.boss.getLocation(), Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 2f, 0.6f);
                    }
                }
                default -> { }
            }
        }
    }

    private void adds(Fight f, EntityType type, String name, int n, double hp) {
        if (f.adds.size() > 8) return;
        for (int i = 0; i < n; i++) {
            Location l = f.boss.getLocation().add(rng.nextInt(9) - 4, f.dim.equals("sky") ? 2 : 0, rng.nextInt(9) - 4);
            if (!f.dim.equals("sky") && !f.dim.equals("sunken") && !l.getBlock().isPassable()) l = f.boss.getLocation();
            LivingEntity le = plugin.dimensions.spawn(new Dimensions.MobDef(type, name, hp, type == EntityType.IRON_GOLEM ? 0.9 : 1, null), l);
            if (le != null) {
                le.setPersistent(false);
                f.adds.add(le);
            }
        }
    }

    private void end(Fight f, boolean won) {
        for (UUID u : viewers) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) p.hideBossBar(f.bar);
        }
        for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(f.bar);
        for (Entity a : f.adds) a.remove();
        if (!won && f.boss.isValid()) f.boss.remove();
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        String dim = e.getEntity().getPersistentDataContainer().get(BOSS, PersistentDataType.STRING);
        if (dim == null) return;
        Fight f = fights.remove(dim);
        if (f != null) end(f, true);
        e.getDrops().clear();
        e.getDrops().add(Items.make(dim + "_gem", 12 + rng.nextInt(8)));
        e.getDrops().add(Items.make(dim + "_trophy", 1));
        if (rng.nextDouble() < 0.25) e.getDrops().add(Items.make(dim + "_sigil", 1));
        e.setDroppedExp(800);
        Def d = DEFS.get(dim);
        long coins = plugin.getConfig().getLong("dimensions.boss-coins", 500);
        Set<String> names = new TreeSet<>();
        for (Player p : e.getEntity().getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(e.getEntity().getLocation()) < 60 * 60) {
                plugin.coins.add(p.getUniqueId(), coins);
                names.add(p.getName());
                EGPPlugin.msg(p, "+" + coins + " coins for defeating the " + d.name() + "!", NamedTextColor.GOLD);
            }
        }
        Bukkit.broadcast(Component.text(String.join(", ", names) + " defeated the " + d.name() + "!", DimItems.dim(dim).color()));
        Api.timeline(String.join(", ", names) + " defeated the " + d.name() + " in the " + DimItems.dim(dim).title());
    }

    Block unused() {
        return null;
    }
}
