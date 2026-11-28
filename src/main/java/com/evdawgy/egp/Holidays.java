package com.evdawgy.egp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;
import java.util.Random;

/** Holidays: Halloween pumpkins, daily Christmas presents, Valentine's hugs, fireworks on New Year's and July 4th. */
final class Holidays implements Listener {
    private final EGPPlugin plugin;
    private final Random rng = new Random();
    private final YamlConfiguration yml;

    Holidays(EGPPlugin plugin) {
        this.plugin = plugin;
        yml = Util.load(plugin, "holidays.yml");
        plugin.cmd("present", this::present);
        plugin.every(20 * 45, this::fireworks);
    }

    String today() {
        MonthDay d = MonthDay.now();
        int m = d.getMonthValue(), day = d.getDayOfMonth();
        if (m == 10 && day >= 24) return "halloween";
        if (m == 12 && day <= 26) return "christmas";
        if ((m == 12 && day == 31) || (m == 1 && day == 1)) return "newyear";
        if (m == 2 && day == 14) return "valentines";
        if (m == 7 && day == 4) return "july4";
        return "";
    }

    boolean is(String holiday) {
        return holiday.equals(today());
    }

    String greeting() {
        return switch (today()) {
            case "halloween" -> "Happy Halloween! Mobs are dressed up. Watch out.";
            case "christmas" -> "Merry Christmas! Type /present once a day for a gift.";
            case "newyear" -> "Happy New Year! Look up - fireworks!";
            case "valentines" -> "Happy Valentine's Day! Hugs heal today.";
            case "july4" -> "Happy 4th of July! Fireworks all day.";
            default -> "";
        };
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        String g = greeting();
        if (!g.isEmpty()) Bukkit.getScheduler().runTaskLater(plugin, () -> EGPPlugin.msg(e.getPlayer(), g, NamedTextColor.GOLD), 100L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (!is("halloween") || e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL) return;
        if (!(e.getEntity() instanceof Zombie || e.getEntity() instanceof Skeleton)) return;
        if (rng.nextDouble() > 0.6) return;
        LivingEntity le = e.getEntity();
        if (le.getEquipment() != null) {
            le.getEquipment().setHelmet(new ItemStack(rng.nextBoolean() ? Material.CARVED_PUMPKIN : Material.JACK_O_LANTERN));
            le.getEquipment().setHelmetDropChance(0.05f);
        }
    }

    private static final List<Material> LOOT = List.of(Material.DIAMOND, Material.GOLD_INGOT, Material.COOKIE, Material.CAKE,
            Material.EMERALD, Material.FIREWORK_ROCKET, Material.SNOWBALL, Material.GOLDEN_APPLE, Material.IRON_INGOT, Material.PUMPKIN_PIE);

    private void present(Player p, String[] a) {
        if (!is("christmas")) {
            EGPPlugin.msg(p, "Presents are for December 1st-26th.", NamedTextColor.GRAY);
            return;
        }
        String k = p.getUniqueId() + ".last-present";
        if (Util.today().equals(yml.getString(k))) {
            EGPPlugin.msg(p, "You already got today's present. Come back tomorrow!", NamedTextColor.GRAY);
            return;
        }
        yml.set(k, Util.today());
        Util.save(plugin, yml, "holidays.yml");
        Material m = LOOT.get(rng.nextInt(LOOT.size()));
        int n = m == Material.DIAMOND || m == Material.GOLDEN_APPLE || m == Material.CAKE ? 1 : 2 + rng.nextInt(6);
        ItemStack content = new ItemStack(m, n);
        if (plugin.social != null) Util.give(p, plugin.social.wrap(content, p, "Santa"));
        else Util.give(p, content);
        p.playSound(p, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.2f);
        EGPPlugin.msg(p, "Ho ho ho! A present for you.", NamedTextColor.RED);
    }

    private void fireworks() {
        if (!is("newyear") && !is("july4")) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getLocation().getBlock().getLightFromSky() < 10) continue;
            Location at = p.getLocation().add(rng.nextInt(16) - 8, 2, rng.nextInt(16) - 8);
            p.getWorld().spawn(at, Firework.class, fw -> {
                FireworkMeta m = fw.getFireworkMeta();
                Color[] colors = is("july4") ? new Color[]{Color.RED, Color.WHITE, Color.BLUE}
                        : new Color[]{Color.YELLOW, Color.FUCHSIA, Color.AQUA};
                m.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.values()[rng.nextInt(FireworkEffect.Type.values().length)])
                        .withColor(colors).withFade(Color.WHITE).trail(true).flicker(rng.nextBoolean()).build());
                m.setPower(1 + rng.nextInt(2));
                fw.setFireworkMeta(m);
                fw.getPersistentDataContainer().set(new NamespacedKey(plugin, "show"), org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            });
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBoom(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Firework fw && fw.getPersistentDataContainer().has(new NamespacedKey(plugin, "show"))) e.setCancelled(true);
    }

    String unused() {
        return LocalDate.now().toString();
    }
}
