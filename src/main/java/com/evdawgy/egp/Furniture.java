package com.evdawgy.egp;

import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Matrix4f;

import java.util.*;
import java.util.function.BiConsumer;

/** Home & build: furniture made of display entities, plus guestbooks. */
final class Furniture implements Listener {
    private final EGPPlugin plugin;
    final NamespacedKey groupKey, kindKey, ownerKey, yawKey;
    private final Map<UUID, String> signing = new HashMap<>();

    record Part(Material block, float x, float y, float z, float sx, float sy, float sz) {}

    record Kind(String id, List<Part> parts, float seatHeight, float height) {}

    final Map<String, Kind> kinds = new LinkedHashMap<>();
    /** extra right-click behaviour for kinds (e.g. arcade machines) */
    final Map<String, BiConsumer<Player, Interaction>> clickHandlers = new HashMap<>();

    Furniture(EGPPlugin plugin) {
        this.plugin = plugin;
        groupKey = new NamespacedKey(plugin, "furn_group");
        kindKey = new NamespacedKey(plugin, "furn_kind");
        ownerKey = new NamespacedKey(plugin, "furn_owner");
        yawKey = new NamespacedKey(plugin, "furn_yaw");

        Material wood = Material.DARK_OAK_PLANKS;
        kind("chair", 0.55f, 1.2f,
                new Part(wood, 0.15f, 0, 0.15f, 0.1f, 0.45f, 0.1f), new Part(wood, 0.75f, 0, 0.15f, 0.1f, 0.45f, 0.1f),
                new Part(wood, 0.15f, 0, 0.75f, 0.1f, 0.45f, 0.1f), new Part(wood, 0.75f, 0, 0.75f, 0.1f, 0.45f, 0.1f),
                new Part(wood, 0.12f, 0.45f, 0.12f, 0.76f, 0.1f, 0.76f), new Part(wood, 0.12f, 0.55f, 0.12f, 0.76f, 0.6f, 0.1f));
        kind("table", 0, 1f,
                new Part(Material.OAK_PLANKS, 0, 0.85f, 0, 1, 0.12f, 1), new Part(Material.DARK_OAK_LOG, 0.4f, 0, 0.4f, 0.2f, 0.85f, 0.2f),
                new Part(Material.DARK_OAK_LOG, 0.25f, 0, 0.25f, 0.5f, 0.08f, 0.5f));
        kind("lamp", 0, 1.9f,
                new Part(Material.SMOOTH_STONE, 0.3f, 0, 0.3f, 0.4f, 0.08f, 0.4f), new Part(Material.IRON_BLOCK, 0.46f, 0.08f, 0.46f, 0.08f, 1.2f, 0.08f),
                new Part(Material.LANTERN, 0, 1.25f, 0, 1, 1, 1));
        kind("couch", 0.45f, 1f,
                new Part(Material.RED_WOOL, 0, 0, 0.1f, 1, 0.4f, 0.8f), new Part(Material.RED_WOOL, 0, 0.4f, 0.05f, 1, 0.55f, 0.2f),
                new Part(Material.RED_WOOL, 0, 0.4f, 0.1f, 0.12f, 0.25f, 0.8f), new Part(Material.RED_WOOL, 0.88f, 0.4f, 0.1f, 0.12f, 0.25f, 0.8f));

        Items.def("chair", "Chair", NamedTextColor.GOLD, "minecraft:dark_oak_stairs", 64, "Right-click a floor to place. Right-click to sit.", "Owner: punch to pick up");
        Items.recipe("chair", 1, new String[]{"P  ", "PPP", "S S"}, "planks in an L with two sticks below", 'P', Tag.PLANKS, 'S', Material.STICK);
        Items.def("table", "Table", NamedTextColor.GOLD, "minecraft:oak_pressure_plate", 64, "Right-click a floor to place.", "Owner: punch to pick up");
        Items.recipe("table", 1, new String[]{"SSS", " F ", " F "}, "3 wooden slabs over 2 fences", 'S', Tag.WOODEN_SLABS, 'F', Tag.WOODEN_FENCES);
        Items.def("lamp", "Floor Lamp", NamedTextColor.GOLD, "minecraft:lantern", 64, "Right-click a floor to place. Gives light.", "Owner: punch to pick up");
        Items.recipe("lamp", 1, new String[]{"L", "F", "S"}, "lantern, fence, smooth stone slab (top to bottom)",
                'L', Material.LANTERN, 'F', Tag.WOODEN_FENCES, 'S', Material.SMOOTH_STONE_SLAB);
        Items.def("couch", "Couch", NamedTextColor.GOLD, "minecraft:red_bed", 64, "Right-click a floor to place. Right-click to sit.", "Owner: punch to pick up");
        Items.recipe("couch", 1, new String[]{"W  ", "WWW", "PPP"}, "wool in an L over 3 planks", 'W', Tag.WOOL, 'P', Tag.PLANKS);

        Items.block("guestbook", Material.LECTERN, "Guestbook", NamedTextColor.GOLD, "Place it. Visitors sneak + right-click to sign.");
        Items.recipe("guestbook", 1, new String[]{"F", "W", "L"}, "feather, book & quill, lectern (top to bottom)",
                'F', Material.FEATHER, 'W', Material.WRITABLE_BOOK, 'L', Material.LECTERN);
        plugin.blocks.placeable.put("guestbook", "guestbook");
        plugin.blocks.placed.put("guestbook", (p, s) -> {
            plugin.blocks.label(Blocks.blockOf(s), Component.text(p.getName() + "'s Guestbook", NamedTextColor.GOLD));
            EGPPlugin.msg(p, "Guestbook placed. Right-click to read, sneak + right-click to sign.", NamedTextColor.GREEN);
        });
        plugin.blocks.clicks.put("guestbook", this::guestbook);
    }

    private void kind(String id, float seat, float height, Part... parts) {
        kinds.put(id, new Kind(id, List.of(parts), seat, height));
    }

    // ------------------------------------------------------------------ placing

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlace(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        String id = Items.id(e.getItem());
        if (id == null || !kinds.containsKey(id)) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (e.getBlockFace() != BlockFace.UP) {
            EGPPlugin.msg(p, "Right-click the top of a block.", NamedTextColor.RED);
            return;
        }
        Block spot = e.getClickedBlock().getRelative(BlockFace.UP);
        if (!spot.isEmpty() && !spot.isReplaceable()) {
            EGPPlugin.msg(p, "There's no room here.", NamedTextColor.RED);
            return;
        }
        for (Entity ent : spot.getWorld().getNearbyEntities(spot.getLocation().add(0.5, 0.5, 0.5), 0.45, 0.45, 0.45)) {
            if (ent.getPersistentDataContainer().has(groupKey)) {
                EGPPlugin.msg(p, "Something is already here.", NamedTextColor.RED);
                return;
            }
        }
        float yaw = Math.round((p.getLocation().getYaw() + 180) / 90f) * 90f;
        place(spot, kinds.get(id), yaw, p.getUniqueId());
        if (p.getGameMode() != GameMode.CREATIVE) e.getItem().setAmount(e.getItem().getAmount() - 1);
        p.playSound(spot.getLocation(), Sound.BLOCK_WOOD_PLACE, 1f, 1f);
    }

    void place(Block spot, Kind k, float yaw, UUID owner) {
        String group = UUID.randomUUID().toString();
        World w = spot.getWorld();
        Location base = spot.getLocation();
        float rad = (float) Math.toRadians(-yaw);
        for (Part part : k.parts) {
            BlockData data = part.block.createBlockData();
            w.spawn(base, BlockDisplay.class, d -> {
                d.setBlock(data);
                d.setTransformationMatrix(new Matrix4f().translate(0.5f, 0, 0.5f).rotateY(rad).translate(-0.5f, 0, -0.5f)
                        .translate(part.x, part.y, part.z).scale(part.sx, part.sy, part.sz));
                tag(d, group, k.id, owner, yaw);
            });
        }
        w.spawn(base.clone().add(0.5, 0, 0.5), Interaction.class, i -> {
            i.setInteractionWidth(0.95f);
            i.setInteractionHeight(k.height);
            i.setResponsive(true);
            tag(i, group, k.id, owner, yaw);
        });
        if (k.id.equals("lamp") && spot.isEmpty()) {
            spot.setType(Material.LIGHT);
            if (spot.getBlockData() instanceof org.bukkit.block.data.type.Light l) {
                l.setLevel(14);
                spot.setBlockData(l);
            }
        }
    }

    private void tag(Entity e, String group, String kind, UUID owner, float yaw) {
        e.setPersistent(true);
        PersistentDataContainer pdc = e.getPersistentDataContainer();
        pdc.set(groupKey, PersistentDataType.STRING, group);
        pdc.set(kindKey, PersistentDataType.STRING, kind);
        pdc.set(ownerKey, PersistentDataType.STRING, owner.toString());
        pdc.set(yawKey, PersistentDataType.FLOAT, yaw);
        if (e instanceof Display d) d.setViewRange(0.6f);
    }

    // ------------------------------------------------------------------ using & removing

    @EventHandler
    public void onUse(PlayerInteractEntityEvent e) {
        if (!(e.getRightClicked() instanceof Interaction i)) return;
        PersistentDataContainer pdc = i.getPersistentDataContainer();
        String kind = pdc.get(kindKey, PersistentDataType.STRING);
        if (kind == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        BiConsumer<Player, Interaction> h = clickHandlers.get(kind);
        if (h != null) {
            h.accept(p, i);
            return;
        }
        Kind k = kinds.get(kind);
        if (k != null && k.seatHeight > 0 && plugin.social != null) {
            Location seat = i.getLocation().add(0, k.seatHeight, 0);
            seat.setYaw(pdc.getOrDefault(yawKey, PersistentDataType.FLOAT, 0f));
            plugin.social.seat(p, seat);
        }
    }

    @EventHandler
    public void onPunch(PrePlayerAttackEntityEvent e) {
        if (!(e.getAttacked() instanceof Interaction i)) return;
        PersistentDataContainer pdc = i.getPersistentDataContainer();
        String kind = pdc.get(kindKey, PersistentDataType.STRING);
        String group = pdc.get(groupKey, PersistentDataType.STRING);
        if (kind == null || group == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        String owner = pdc.get(ownerKey, PersistentDataType.STRING);
        if (!p.getUniqueId().toString().equals(owner) && !p.hasPermission("egp.admin")) {
            EGPPlugin.msg(p, "Only the owner can pick this up.", NamedTextColor.RED);
            return;
        }
        for (Entity ent : i.getWorld().getNearbyEntities(i.getLocation(), 1.5, 2.5, 1.5)) {
            if (group.equals(ent.getPersistentDataContainer().get(groupKey, PersistentDataType.STRING))) {
                for (Entity rider : ent.getPassengers()) ent.removePassenger(rider);
                ent.remove();
            }
        }
        Block spot = i.getLocation().getBlock();
        if (spot.getType() == Material.LIGHT) spot.setType(Material.AIR);
        if (p.getGameMode() != GameMode.CREATIVE && Items.DEFS.containsKey(kind)) Util.give(p, Items.make(kind, 1));
        p.playSound(i.getLocation(), Sound.BLOCK_WOOD_BREAK, 1f, 1f);
    }

    // ------------------------------------------------------------------ guestbook

    private void guestbook(PlayerInteractEvent e, ConfigurationSection s) {
        e.setCancelled(true);
        Player p = e.getPlayer();
        String owner = Bukkit.getOfflinePlayer(Blocks.owner(s)).getName();
        if (p.isSneaking()) {
            signing.put(p.getUniqueId(), s.getName());
            EGPPlugin.msg(p, "Type your message for " + owner + "'s guestbook in chat (or 'cancel').", NamedTextColor.GOLD);
            return;
        }
        List<String> entries = s.getStringList("entries");
        List<Component> pages = new ArrayList<>();
        if (entries.isEmpty()) pages.add(Component.text("Nobody has signed yet.\n\nSneak + right-click the guestbook to sign it!"));
        for (int i = 0; i < entries.size(); i += 4) {
            Component page = Component.empty();
            for (int j = i; j < Math.min(entries.size(), i + 4); j++) page = page.append(Component.text(entries.get(j) + "\n\n"));
            pages.add(page);
        }
        p.openBook(Book.book(Component.text(owner + "'s Guestbook"), Component.text(owner), pages));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSignChat(AsyncChatEvent e) {
        String key = signing.remove(e.getPlayer().getUniqueId());
        if (key == null) return;
        e.setCancelled(true);
        String msg = Util.plain(e.message());
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (msg.equalsIgnoreCase("cancel")) {
                EGPPlugin.msg(p, "Cancelled.", NamedTextColor.GRAY);
                return;
            }
            Block b = Util.block(key);
            ConfigurationSection s = b == null ? null : plugin.blocks.get(b);
            if (s == null) return;
            List<String> entries = new ArrayList<>(s.getStringList("entries"));
            entries.add(p.getName() + " (" + Util.today() + "): " + (msg.length() > 200 ? msg.substring(0, 200) : msg));
            s.set("entries", entries);
            plugin.blocks.dirty();
            EGPPlugin.msg(p, "Signed! Thanks for visiting.", NamedTextColor.GREEN);
            Player o = Bukkit.getPlayer(Blocks.owner(s));
            if (o != null && o != p) EGPPlugin.msg(o, p.getName() + " signed your guestbook.", NamedTextColor.GOLD);
        });
    }

    /** Items to show off in the Phone. */
    List<String> kindNames() {
        return new ArrayList<>(kinds.keySet());
    }

    ItemStack unused() {
        return null;
    }
}
