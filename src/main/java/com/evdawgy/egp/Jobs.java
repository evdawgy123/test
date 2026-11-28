package com.evdawgy.egp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;

import java.util.*;

/** Jobs: pick up to 2, earn coins for doing them. */
final class Jobs implements Listener {
    static final List<String> JOBS = List.of("miner", "lumberjack", "farmer", "hunter", "fisher", "builder");
    private static final Map<String, Double> ORES = new LinkedHashMap<>();

    static {
        ORES.put("ANCIENT_DEBRIS", 15.0);
        ORES.put("DIAMOND_ORE", 10.0);
        ORES.put("EMERALD_ORE", 10.0);
        ORES.put("GOLD_ORE", 3.0);
        ORES.put("LAPIS_ORE", 2.0);
        ORES.put("IRON_ORE", 2.0);
        ORES.put("REDSTONE_ORE", 1.0);
        ORES.put("COPPER_ORE", 1.0);
        ORES.put("COAL_ORE", 1.0);
        ORES.put("QUARTZ_ORE", 1.0);
    }

    private final EGPPlugin plugin;
    private final YamlConfiguration yml;
    private final Set<String> placed = new HashSet<>();
    private final Map<UUID, Double> pending = new HashMap<>();
    private final Map<UUID, double[]> builderCap = new HashMap<>();

    Jobs(EGPPlugin plugin) {
        this.plugin = plugin;
        yml = Util.load(plugin, "jobs.yml");
        plugin.cmd("jobs", this::command);
    }

    List<String> jobsOf(Player p) {
        return yml.getStringList(p.getUniqueId().toString());
    }

    private void command(Player p, String[] a) {
        List<String> mine = new ArrayList<>(jobsOf(p));
        int max = plugin.getConfig().getInt("jobs.max-jobs", 2);
        if (a.length >= 2 && (a[0].equalsIgnoreCase("join") || a[0].equalsIgnoreCase("leave"))) {
            String job = a[1].toLowerCase(Locale.ROOT);
            if (!JOBS.contains(job)) {
                EGPPlugin.msg(p, "Jobs: " + String.join(", ", JOBS), NamedTextColor.RED);
                return;
            }
            if (a[0].equalsIgnoreCase("join")) {
                if (mine.contains(job)) return;
                if (mine.size() >= max) {
                    EGPPlugin.msg(p, "You can have " + max + " jobs. /jobs leave one first.", NamedTextColor.RED);
                    return;
                }
                mine.add(job);
                EGPPlugin.msg(p, "You're now a " + job + "!", NamedTextColor.GREEN);
            } else {
                mine.remove(job);
                EGPPlugin.msg(p, "You quit " + job + ".", NamedTextColor.YELLOW);
            }
            yml.set(p.getUniqueId().toString(), mine);
            Util.save(plugin, yml, "jobs.yml");
            return;
        }
        EGPPlugin.msg(p, "Your jobs: " + (mine.isEmpty() ? "none" : String.join(", ", mine)) + " (max " + max + ")", NamedTextColor.GOLD);
        EGPPlugin.msg(p, " miner - ores (diamond 10, gold 3, iron 2, coal 1...)", NamedTextColor.GRAY);
        EGPPlugin.msg(p, " lumberjack - logs | farmer - fully grown crops | hunter - mobs", NamedTextColor.GRAY);
        EGPPlugin.msg(p, " fisher - fish | builder - placing blocks", NamedTextColor.GRAY);
        EGPPlugin.msg(p, "/jobs join <job>, /jobs leave <job>", NamedTextColor.YELLOW);
    }

    private void pay(Player p, String job, double amount) {
        if (amount <= 0 || !jobsOf(p).contains(job)) return;
        amount *= plugin.getConfig().getDouble("jobs.pay-multiplier", 1.0);
        double total = pending.getOrDefault(p.getUniqueId(), 0.0) + amount;
        long whole = (long) Math.floor(total);
        pending.put(p.getUniqueId(), total - whole);
        if (whole > 0) {
            plugin.coins.add(p.getUniqueId(), whole);
            p.sendActionBar(Util.text("+" + whole + " coin" + (whole > 1 ? "s" : "") + " (" + job + ")", NamedTextColor.GOLD));
        }
    }

    private static boolean natural(Material m) {
        return Tag.LOGS.isTagged(m) || ORES.keySet().stream().anyMatch(k -> m.name().endsWith(k));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Material m = e.getBlockPlaced().getType();
        if (natural(m) || m == Material.MELON || m == Material.PUMPKIN || m == Material.SUGAR_CANE) placed.add(Util.key(e.getBlockPlaced()));
        Player p = e.getPlayer();
        if (!jobsOf(p).contains("builder")) return;
        double[] cap = builderCap.computeIfAbsent(p.getUniqueId(), k -> new double[]{0, System.currentTimeMillis()});
        if (System.currentTimeMillis() - cap[1] > 60000) {
            cap[0] = 0;
            cap[1] = System.currentTimeMillis();
        }
        if (cap[0] >= plugin.getConfig().getDouble("jobs.builder-max-per-minute", 3)) return;
        double r = plugin.getConfig().getDouble("jobs.builder-per-block", 0.05);
        cap[0] += r;
        pay(p, "builder", r);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        Player p = e.getPlayer();
        if (p.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        if (placed.remove(Util.key(b))) return;
        Material m = b.getType();
        for (Map.Entry<String, Double> o : ORES.entrySet()) {
            if (m.name().endsWith(o.getKey())) {
                pay(p, "miner", o.getValue());
                return;
            }
        }
        if (m == Material.STONE || m == Material.DEEPSLATE || m == Material.NETHERRACK) {
            pay(p, "miner", 0.02);
            return;
        }
        if (Tag.LOGS.isTagged(m)) {
            pay(p, "lumberjack", 0.5);
            return;
        }
        if (b.getBlockData() instanceof Ageable ag && ag.getAge() >= ag.getMaximumAge()
                && (Tag.CROPS.isTagged(m) || m == Material.NETHER_WART || m == Material.COCOA)) {
            pay(p, "farmer", 0.3);
        } else if (m == Material.MELON || m == Material.PUMPKIN) {
            pay(p, "farmer", 0.5);
        } else if (m == Material.SUGAR_CANE) {
            pay(p, "farmer", 0.1);
        }
    }

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        Player k = e.getEntity().getKiller();
        if (k == null) return;
        if (e.getEntity() instanceof Monster) pay(k, "hunter", 2);
        else if (e.getEntity() instanceof Animals) pay(k, "hunter", 0.5);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH) pay(e.getPlayer(), "fisher", 2);
    }
}
