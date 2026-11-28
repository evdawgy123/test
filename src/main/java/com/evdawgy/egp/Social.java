package com.evdawgy.egp;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.*;

/** Friends: sitting & laying, hugs, high-fives, gifts, carrying friends and chat bubbles. */
final class Social implements Listener {
    private final EGPPlugin plugin;
    final NamespacedKey seatKey, giftKey, giftTo, giftFrom;
    private final Map<String, Long> cooldown = new HashMap<>();
    private final Map<UUID, UUID> carryRequests = new HashMap<>(); // target -> carrier
    private final Set<UUID> laying = new HashSet<>();
    private final Map<UUID, TextDisplay> bubbles = new HashMap<>();

    Social(EGPPlugin plugin) {
        this.plugin = plugin;
        seatKey = new NamespacedKey(plugin, "seat");
        giftKey = new NamespacedKey(plugin, "gift");
        giftTo = new NamespacedKey(plugin, "gift_to");
        giftFrom = new NamespacedKey(plugin, "gift_from");

        Items.def("gift_box", "Gift Box", NamedTextColor.LIGHT_PURPLE, "minecraft:bundle", 16,
                "Hold the item you want to give, then /gift <player>");
        Items.def("wrapped_gift", "Wrapped Gift", NamedTextColor.LIGHT_PURPLE, "minecraft:chest", 1, "Right-click to open");
        Items.recipe("gift_box", 2, new String[]{"PSP", "PCP", "PPP"}, "paper around string (top) and a chest (middle)",
                'P', Material.PAPER, 'S', Material.STRING, 'C', Material.CHEST);

        plugin.cmd("sit", (p, a) -> {
            if (p.isInsideVehicle()) return;
            if (!p.isOnGround()) {
                EGPPlugin.msg(p, "Stand on the ground first.", NamedTextColor.RED);
                return;
            }
            seat(p, p.getLocation().add(0, plugin.getConfig().getDouble("friends.seat-offset", 0.05), 0));
        });
        plugin.cmd("lay", (p, a) -> toggleLay(p));
        plugin.cmd("hug", (p, a) -> withTarget(p, a, "hug", this::hug));
        plugin.cmd("highfive", (p, a) -> withTarget(p, a, "highfive", this::highFive));
        plugin.cmd("gift", this::gift);
        plugin.cmd("carry", this::carry);
        plugin.every(5, this::tick);
    }

    // ------------------------------------------------------------------ seats

    void seat(Player p, Location at) {
        if (p.isInsideVehicle()) p.leaveVehicle();
        Location l = at.clone();
        l.setPitch(0);
        ItemDisplay seat = l.getWorld().spawn(l, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.getPersistentDataContainer().set(seatKey, PersistentDataType.BYTE, (byte) 1);
        });
        seat.addPassenger(p);
    }

    boolean isSeat(Entity e) {
        return e != null && e.getPersistentDataContainer().has(seatKey);
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        if (!isSeat(e.getDismounted())) return;
        Entity seat = e.getDismounted();
        Entity rider = e.getEntity();
        Bukkit.getScheduler().runTask(plugin, () -> {
            seat.remove();
            if (rider.isValid()) rider.teleport(rider.getLocation().add(0, 0.5, 0));
        });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSitClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!plugin.getConfig().getBoolean("friends.sit-on-stairs", true)) return;
        Player p = e.getPlayer();
        if (p.isSneaking() || !Util.isAir(p.getInventory().getItemInMainHand()) || p.isInsideVehicle()) return;
        Block b = e.getClickedBlock();
        if (b == null || b.getLocation().add(0.5, 0.5, 0.5).distanceSquared(p.getLocation()) > 9) return;
        double h;
        if (b.getBlockData() instanceof Stairs s && s.getHalf() == Bisected.Half.BOTTOM) h = 0.5;
        else if (b.getBlockData() instanceof Slab s && s.getType() == Slab.Type.BOTTOM) h = 0.5;
        else return;
        if (!b.getRelative(0, 1, 0).isPassable()) return;
        e.setCancelled(true);
        Location at = b.getLocation().add(0.5, h + plugin.getConfig().getDouble("friends.seat-offset", 0.05), 0.5);
        at.setYaw(p.getLocation().getYaw());
        if (b.getBlockData() instanceof Stairs s) at.setYaw(yawFacingAway(s.getFacing()));
        seat(p, at);
    }

    private static float yawFacingAway(org.bukkit.block.BlockFace stairFacing) {
        // Stairs "facing" is the tall side; you sit facing the other way.
        return switch (stairFacing) {
            case NORTH -> 0;
            case SOUTH -> 180;
            case WEST -> -90;
            case EAST -> 90;
            default -> 0;
        };
    }

    private void toggleLay(Player p) {
        if (laying.remove(p.getUniqueId())) {
            p.setPose(Pose.STANDING, false);
            return;
        }
        if (!p.isOnGround() || p.isInsideVehicle()) {
            EGPPlugin.msg(p, "Stand on the ground first.", NamedTextColor.RED);
            return;
        }
        laying.add(p.getUniqueId());
        p.setPose(Pose.SWIMMING, true);
        EGPPlugin.msg(p, "Laying down. Sneak or /lay to get up.", NamedTextColor.GRAY);
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (e.isSneaking() && laying.remove(e.getPlayer().getUniqueId())) e.getPlayer().setPose(Pose.STANDING, false);
    }

    // ------------------------------------------------------------------ hugs & high-fives

    private interface PairAction {
        void run(Player a, Player b);
    }

    private void withTarget(Player p, String[] a, String what, PairAction action) {
        Player t = a.length > 0 ? Util.online(a[0]) : null;
        if (t == null || t == p) {
            EGPPlugin.msg(p, "Usage: /" + what + " <player> (they need to be next to you)", NamedTextColor.YELLOW);
            return;
        }
        if (!t.getWorld().equals(p.getWorld()) || t.getLocation().distanceSquared(p.getLocation()) > 25) {
            EGPPlugin.msg(p, t.getName() + " is too far away.", NamedTextColor.RED);
            return;
        }
        action.run(p, t);
    }

    private boolean cool(Player a, Player b, String what) {
        String k = what + a.getUniqueId() + b.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - cooldown.getOrDefault(k, 0L) < 3000) return false;
        cooldown.put(k, now);
        return true;
    }

    void hug(Player a, Player b) {
        if (!cool(a, b, "hug")) return;
        Location mid = a.getLocation().add(b.getLocation()).multiply(0.5).add(0, 1.4, 0);
        a.getWorld().spawnParticle(Particle.HEART, mid, 7, 0.4, 0.3, 0.4, 0);
        a.getWorld().playSound(mid, Sound.ENTITY_CAT_PURR, 1f, 1.2f);
        a.swingMainHand();
        b.sendActionBar(Util.text(a.getName() + " hugged you!", NamedTextColor.LIGHT_PURPLE));
        a.sendActionBar(Util.text("You hugged " + b.getName(), NamedTextColor.LIGHT_PURPLE));
        if (plugin.holidays != null && plugin.holidays.is("valentines")) {
            for (Player p : List.of(a, b)) p.addPotionEffect(new org.bukkit.potion.PotionEffect(
                    org.bukkit.potion.PotionEffectType.REGENERATION, 100, 0));
        }
        if (plugin.memories != null) plugin.memories.stat(a, b, "hugs");
    }

    void highFive(Player a, Player b) {
        if (!cool(a, b, "five")) return;
        Location mid = a.getLocation().add(b.getLocation()).multiply(0.5).add(0, 1.9, 0);
        a.getWorld().spawnParticle(Particle.CRIT, mid, 20, 0.2, 0.2, 0.2, 0.3);
        a.getWorld().playSound(mid, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1.4f);
        a.swingMainHand();
        b.swingMainHand();
        b.sendActionBar(Util.text(a.getName() + " high-fived you!", NamedTextColor.AQUA));
        a.sendActionBar(Util.text("High five, " + b.getName() + "!", NamedTextColor.AQUA));
        if (plugin.memories != null) plugin.memories.stat(a, b, "highfives");
    }

    /** Empty hand right-click on a friend: high five. Sneak + right-click: hug. */
    @EventHandler
    public void onClickPlayer(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Player b)) return;
        Player a = e.getPlayer();
        if (!Util.isAir(a.getInventory().getItemInMainHand())) return;
        if (a.isSneaking()) hug(a, b);
        else highFive(a, b);
    }

    // ------------------------------------------------------------------ gifts

    ItemStack wrap(ItemStack content, OfflinePlayer to, String from) {
        ItemStack g = Items.make("wrapped_gift", 1);
        ItemMeta m = g.getItemMeta();
        PersistentDataContainer pdc = m.getPersistentDataContainer();
        pdc.set(giftKey, PersistentDataType.STRING, Util.b64(content));
        pdc.set(giftTo, PersistentDataType.STRING, to.getUniqueId().toString());
        pdc.set(giftFrom, PersistentDataType.STRING, from);
        m.lore(List.of(Util.text("To: " + to.getName(), NamedTextColor.YELLOW), Util.text("From: " + from, NamedTextColor.YELLOW),
                Util.text("Right-click to open", NamedTextColor.GRAY)));
        g.setItemMeta(m);
        return g;
    }

    private void gift(Player p, String[] a) {
        if (a.length < 1) {
            EGPPlugin.msg(p, "Hold the item to give, have a Gift Box, then /gift <player>. Hand them the gift or mail it.", NamedTextColor.YELLOW);
            return;
        }
        OfflinePlayer to = Bukkit.getOfflinePlayerIfCached(a[0]);
        if (to == null) {
            EGPPlugin.msg(p, "Unknown player.", NamedTextColor.RED);
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (Util.isAir(hand) || Items.is(hand, "gift_box") || Items.is(hand, "wrapped_gift")) {
            EGPPlugin.msg(p, "Hold the item you want to wrap.", NamedTextColor.RED);
            return;
        }
        if (!Items.take(p, "gift_box", 1)) {
            EGPPlugin.msg(p, "You need a Gift Box (paper, string and a chest).", NamedTextColor.RED);
            return;
        }
        ItemStack content = hand.clone();
        p.getInventory().setItemInMainHand(wrap(content, to, p.getName()));
        p.playSound(p, Sound.ITEM_BUNDLE_INSERT, 1f, 1f);
        EGPPlugin.msg(p, "Wrapped! Give it to " + to.getName() + " or put it in their mailbox. Only they can open it.", NamedTextColor.LIGHT_PURPLE);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onOpenGift(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        if (!Items.is(it, "wrapped_gift")) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        PersistentDataContainer pdc = it.getItemMeta().getPersistentDataContainer();
        String to = pdc.get(giftTo, PersistentDataType.STRING);
        String from = pdc.getOrDefault(giftFrom, PersistentDataType.STRING, "someone");
        if (to != null && !to.equals(p.getUniqueId().toString())) {
            OfflinePlayer o = Bukkit.getOfflinePlayer(UUID.fromString(to));
            EGPPlugin.msg(p, "This gift is for " + o.getName() + ".", NamedTextColor.RED);
            return;
        }
        ItemStack content = Util.item(pdc.getOrDefault(giftKey, PersistentDataType.STRING, ""));
        it.setAmount(it.getAmount() - 1);
        if (content != null) Util.give(p, content);
        p.getWorld().spawnParticle(Particle.FIREWORK, p.getLocation().add(0, 1, 0), 30, 0.4, 0.4, 0.4, 0.05);
        p.playSound(p, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.5f);
        EGPPlugin.msg(p, "You got " + (content == null ? "nothing?" : content.getAmount() + "x " + Util.name(content)) + " from " + from + "!",
                NamedTextColor.LIGHT_PURPLE);
        Player sender = Util.online(from);
        if (sender != null && sender != p) EGPPlugin.msg(sender, p.getName() + " opened your gift!", NamedTextColor.LIGHT_PURPLE);
        if (sender != null && plugin.memories != null) plugin.memories.stat(sender, p, "gifts");
    }

    // ------------------------------------------------------------------ carrying

    private void carry(Player p, String[] a) {
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("accept")) {
            UUID carrier = carryRequests.remove(p.getUniqueId());
            Player c = carrier == null ? null : Bukkit.getPlayer(carrier);
            if (c == null) {
                EGPPlugin.msg(p, "No one asked to carry you.", NamedTextColor.RED);
                return;
            }
            if (!c.getWorld().equals(p.getWorld()) || c.getLocation().distanceSquared(p.getLocation()) > 36) {
                EGPPlugin.msg(p, c.getName() + " is too far away.", NamedTextColor.RED);
                return;
            }
            if (p.isInsideVehicle()) p.leaveVehicle();
            c.addPassenger(p);
            EGPPlugin.msg(p, c.getName() + " is carrying you. Sneak to hop off.", NamedTextColor.GREEN);
            EGPPlugin.msg(c, "You're carrying " + p.getName() + ". /carry drop to put them down.", NamedTextColor.GREEN);
            return;
        }
        if (sub.equals("drop")) {
            for (Entity e : p.getPassengers()) if (e instanceof Player) p.removePassenger(e);
            return;
        }
        Player t = a.length > 0 ? Util.online(a[0]) : null;
        if (t == null || t == p) {
            EGPPlugin.msg(p, "Usage: /carry <player>, /carry accept, /carry drop", NamedTextColor.YELLOW);
            return;
        }
        carryRequests.put(t.getUniqueId(), p.getUniqueId());
        t.sendMessage(Component.text(p.getName() + " wants to carry you. ", NamedTextColor.AQUA)
                .append(Component.text("[Accept]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/carry accept"))));
        EGPPlugin.msg(p, "Asked " + t.getName() + ".", NamedTextColor.GRAY);
    }

    // ------------------------------------------------------------------ chat bubbles

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        if (!plugin.getConfig().getBoolean("friends.chat-bubbles", true)) return;
        Player p = e.getPlayer();
        String text = Util.plain(e.message());
        if (text.length() > 120) text = text.substring(0, 117) + "...";
        String t = text;
        Bukkit.getScheduler().runTask(plugin, () -> bubble(p, t));
    }

    private void bubble(Player p, String text) {
        if (!p.isOnline() || p.getGameMode() == GameMode.SPECTATOR) return;
        TextDisplay old = bubbles.remove(p.getUniqueId());
        if (old != null) old.remove();
        TextDisplay d = p.getWorld().spawn(p.getLocation().add(0, 2.2, 0), TextDisplay.class, t -> {
            t.text(Component.text(text, NamedTextColor.WHITE));
            t.setBillboard(Display.Billboard.CENTER);
            t.setLineWidth(150);
            t.setPersistent(false);
            t.setTransformation(new Transformation(new Vector3f(0, 0.45f, 0), new AxisAngle4f(), new Vector3f(0.8f, 0.8f, 0.8f), new AxisAngle4f()));
            t.getPersistentDataContainer().set(seatKey, PersistentDataType.BYTE, (byte) 2);
        });
        p.addPassenger(d);
        bubbles.put(p.getUniqueId(), d);
        long ticks = plugin.getConfig().getLong("friends.chat-bubble-seconds", 6) * 20;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            d.remove();
            bubbles.remove(p.getUniqueId(), d);
        }, ticks);
    }

    private void tick() {
        laying.removeIf(u -> Bukkit.getPlayer(u) == null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        TextDisplay d = bubbles.remove(e.getPlayer().getUniqueId());
        if (d != null) d.remove();
        laying.remove(e.getPlayer().getUniqueId());
        if (isSeat(e.getPlayer().getVehicle())) e.getPlayer().getVehicle().remove();
    }

    void cleanup() {
        for (TextDisplay d : bubbles.values()) d.remove();
        for (World w : Bukkit.getWorlds()) for (ItemDisplay d : w.getEntitiesByClass(ItemDisplay.class)) if (isSeat(d)) d.remove();
    }
}
