package com.evdawgy.egp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/** Player shops, bounties, bets and the favors board. (Jobs are in Jobs.) */
final class Economy implements Listener {
    private final EGPPlugin plugin;
    private final YamlConfiguration yml;
    private final Map<UUID, Bet> offers = new HashMap<>(); // target -> offer

    record Bet(UUID from, long amount, String what, long time) {}

    Economy(EGPPlugin plugin) {
        this.plugin = plugin;
        yml = Util.load(plugin, "economy.yml");

        Items.block("shop", Material.BARREL, "Shop Stand", NamedTextColor.GREEN,
                "Place it, fill it with stock, then hold an item and /shop set <price>.");
        Items.recipe("shop", 1, new String[]{" E ", "GBG"}, "emerald over gold ingot, barrel, gold ingot",
                'E', Material.EMERALD, 'G', Material.GOLD_INGOT, 'B', Material.BARREL);
        plugin.blocks.placeable.put("shop", "shop");
        plugin.blocks.placed.put("shop", (p, s) -> {
            label(s);
            EGPPlugin.msg(p, "Shop placed! Open it to add stock. Then hold one stack of what you sell and look at it: /shop set <price>.",
                    NamedTextColor.GREEN);
        });
        plugin.blocks.clicks.put("shop", this::clickShop);

        plugin.cmd("shop", this::shopCmd);
        plugin.cmd("bounty", this::bounty);
        plugin.cmd("bet", this::bet);
        plugin.cmd("favor", this::favor);
    }

    void save() {
        Util.save(plugin, yml, "economy.yml");
    }

    // ------------------------------------------------------------------ shops

    private void label(ConfigurationSection s) {
        Block b = Blocks.blockOf(s);
        String owner = Bukkit.getOfflinePlayer(Blocks.owner(s)).getName();
        ItemStack offer = s.contains("offer") ? Util.item(s.getString("offer")) : null;
        Component text = Component.text(owner + "'s Shop", NamedTextColor.GREEN);
        if (offer != null) text = text.append(Component.newline()).append(Component.text(offer.getAmount() + "x " + Util.name(offer)
                + " - " + s.getLong("price") + " coins", NamedTextColor.WHITE));
        else text = text.append(Component.newline()).append(Component.text("(not set up)", NamedTextColor.GRAY));
        plugin.blocks.label(b, text);
    }

    private void shopCmd(Player p, String[] a) {
        Block b = Util.target(p);
        ConfigurationSection s = b == null ? null : plugin.blocks.get(b);
        if (s == null || !"shop".equals(s.getString("type"))) {
            EGPPlugin.msg(p, "Look at your Shop Stand. /shop set <price> while holding what you sell.", NamedTextColor.YELLOW);
            return;
        }
        if (!Blocks.isOwner(p, s)) {
            EGPPlugin.msg(p, "That's not your shop.", NamedTextColor.RED);
            return;
        }
        if (a.length < 2 || !a[0].equalsIgnoreCase("set")) {
            EGPPlugin.msg(p, "/shop set <price>  (hold one stack of what you're selling - that's how many each sale gives)", NamedTextColor.YELLOW);
            return;
        }
        long price = Util.parseLong(a[1], -1);
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (price < 0 || Util.isAir(hand)) {
            EGPPlugin.msg(p, "Hold an item and give a price of 0 or more.", NamedTextColor.RED);
            return;
        }
        s.set("offer", Util.b64(hand.clone()));
        s.set("price", price);
        plugin.blocks.dirty();
        label(s);
        EGPPlugin.msg(p, "Now selling " + hand.getAmount() + "x " + Util.name(hand) + " for " + price + " coins. Keep the shop stocked!",
                NamedTextColor.GREEN);
    }

    private void clickShop(PlayerInteractEvent e, ConfigurationSection s) {
        Player p = e.getPlayer();
        if (Blocks.isOwner(p, s) && !p.isSneaking()) return; // owner opens the stock normally
        e.setCancelled(true);
        ItemStack offer = s.contains("offer") ? Util.item(s.getString("offer")) : null;
        if (offer == null) {
            EGPPlugin.msg(p, "This shop isn't set up yet.", NamedTextColor.GRAY);
            return;
        }
        if (Blocks.isOwner(p, s)) {
            EGPPlugin.msg(p, "Your shop sells " + offer.getAmount() + "x " + Util.name(offer) + " for " + s.getLong("price") + ".", NamedTextColor.GRAY);
            return;
        }
        if (!(e.getClickedBlock().getState() instanceof Barrel barrel)) return;
        Inventory stock = barrel.getInventory();
        if (!stock.containsAtLeast(offer, offer.getAmount())) {
            EGPPlugin.msg(p, "Out of stock!", NamedTextColor.RED);
            Player o = Bukkit.getPlayer(Blocks.owner(s));
            if (o != null) EGPPlugin.msg(o, "Your shop is out of " + Util.name(offer) + ".", NamedTextColor.YELLOW);
            return;
        }
        long price = s.getLong("price");
        if (!plugin.coins.take(p, price)) return;
        stock.removeItem(offer.clone());
        plugin.coins.add(Blocks.owner(s), price);
        Util.give(p, offer.clone());
        p.playSound(p, Sound.ENTITY_VILLAGER_YES, 1f, 1.2f);
        EGPPlugin.msg(p, "Bought " + offer.getAmount() + "x " + Util.name(offer) + " for " + price + " coins.", NamedTextColor.GREEN);
        Player o = Bukkit.getPlayer(Blocks.owner(s));
        if (o != null) EGPPlugin.msg(o, p.getName() + " bought " + Util.name(offer) + " from your shop (+" + price + ").", NamedTextColor.GOLD);
    }

    // ------------------------------------------------------------------ bounties

    private void bounty(Player p, String[] a) {
        if (a.length >= 2) {
            OfflinePlayer t = Bukkit.getOfflinePlayerIfCached(a[0]);
            long n = Util.parseLong(a[1], -1);
            if (t == null || t.getUniqueId().equals(p.getUniqueId()) || n <= 0) {
                EGPPlugin.msg(p, "Usage: /bounty <player> <coins>", NamedTextColor.YELLOW);
                return;
            }
            if (!plugin.coins.take(p, n)) return;
            String path = "bounties." + t.getUniqueId();
            yml.set(path, yml.getLong(path) + n);
            save();
            Bukkit.broadcast(Component.text(p.getName() + " put a " + n + " coin bounty on " + t.getName() + "! (total "
                    + yml.getLong(path) + ")", NamedTextColor.RED));
            return;
        }
        ConfigurationSection s = yml.getConfigurationSection("bounties");
        if (s == null || s.getKeys(false).isEmpty()) {
            EGPPlugin.msg(p, "No bounties. /bounty <player> <coins> to post one.", NamedTextColor.GRAY);
            return;
        }
        EGPPlugin.msg(p, "Bounties:", NamedTextColor.RED);
        for (String k : s.getKeys(false)) {
            EGPPlugin.msg(p, " " + Bukkit.getOfflinePlayer(UUID.fromString(k)).getName() + " - " + s.getLong(k) + " coins", NamedTextColor.YELLOW);
        }
    }

    @EventHandler
    public void onKill(PlayerDeathEvent e) {
        Player dead = e.getEntity(), killer = dead.getKiller();
        if (killer == null || killer == dead) return;
        String path = "bounties." + dead.getUniqueId();
        long n = yml.getLong(path);
        if (n <= 0) return;
        yml.set(path, null);
        save();
        plugin.coins.add(killer.getUniqueId(), n);
        Bukkit.broadcast(Component.text(killer.getName() + " claimed the " + n + " coin bounty on " + dead.getName() + "!", NamedTextColor.GOLD));
        Api.timeline(killer.getName() + " claimed a " + n + " coin bounty on " + dead.getName());
    }

    // ------------------------------------------------------------------ bets

    private void bet(Player p, String[] a) {
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "accept" -> {
                Bet b = offers.remove(p.getUniqueId());
                Player from = b == null ? null : Bukkit.getPlayer(b.from);
                if (b == null || from == null || System.currentTimeMillis() - b.time > 120000) {
                    EGPPlugin.msg(p, "No bet to accept.", NamedTextColor.RED);
                    return;
                }
                if (plugin.coins.get(from.getUniqueId()) < b.amount) {
                    EGPPlugin.msg(p, from.getName() + " can't cover the bet anymore.", NamedTextColor.RED);
                    return;
                }
                if (!plugin.coins.take(p, b.amount)) return;
                plugin.coins.take(from, b.amount);
                String id = String.valueOf(System.currentTimeMillis() % 100000);
                yml.set("bets." + id + ".a", from.getUniqueId().toString());
                yml.set("bets." + id + ".b", p.getUniqueId().toString());
                yml.set("bets." + id + ".amount", b.amount);
                yml.set("bets." + id + ".what", b.what);
                save();
                for (Player x : List.of(p, from)) {
                    EGPPlugin.msg(x, "Bet #" + id + " is on: " + b.what + " (" + b.amount * 2 + " coin pot). Loser types /bet concede "
                            + id + ". Both type /bet cancel " + id + " to call it off.", NamedTextColor.GOLD);
                }
            }
            case "concede", "cancel" -> {
                if (a.length < 2 || !yml.contains("bets." + a[1])) {
                    EGPPlugin.msg(p, "Usage: /bet " + sub + " <bet #>. Your bets: " + myBets(p), NamedTextColor.YELLOW);
                    return;
                }
                String base = "bets." + a[1];
                UUID x = UUID.fromString(yml.getString(base + ".a")), y = UUID.fromString(yml.getString(base + ".b"));
                if (!p.getUniqueId().equals(x) && !p.getUniqueId().equals(y)) {
                    EGPPlugin.msg(p, "That's not your bet.", NamedTextColor.RED);
                    return;
                }
                long amount = yml.getLong(base + ".amount");
                if (sub.equals("concede")) {
                    UUID winner = p.getUniqueId().equals(x) ? y : x;
                    String what = yml.getString(base + ".what", "");
                    plugin.coins.add(winner, amount * 2);
                    yml.set(base, null);
                    save();
                    String wn = Bukkit.getOfflinePlayer(winner).getName();
                    Bukkit.broadcast(Component.text(wn + " won a bet against " + p.getName() + " (" + amount * 2 + " coins): "
                            + what, NamedTextColor.GOLD));
                } else {
                    List<String> cancels = new ArrayList<>(yml.getStringList(base + ".cancel"));
                    if (!cancels.contains(p.getUniqueId().toString())) cancels.add(p.getUniqueId().toString());
                    if (cancels.size() >= 2) {
                        plugin.coins.add(x, amount);
                        plugin.coins.add(y, amount);
                        yml.set(base, null);
                        EGPPlugin.msg(p, "Bet cancelled, coins returned.", NamedTextColor.GREEN);
                    } else {
                        yml.set(base + ".cancel", cancels);
                        EGPPlugin.msg(p, "Waiting for the other player to /bet cancel " + a[1] + " too.", NamedTextColor.GRAY);
                    }
                    save();
                }
            }
            default -> {
                if (a.length < 3) {
                    EGPPlugin.msg(p, "/bet <player> <coins> <what you're betting on>, /bet accept, /bet concede <#>, /bet cancel <#>. Yours: "
                            + myBets(p), NamedTextColor.YELLOW);
                    return;
                }
                Player t = Util.online(a[0]);
                long n = Util.parseLong(a[1], -1);
                if (t == null || t == p || n <= 0) {
                    EGPPlugin.msg(p, "They need to be online and the amount positive.", NamedTextColor.RED);
                    return;
                }
                if (plugin.coins.get(p.getUniqueId()) < n) {
                    EGPPlugin.msg(p, "You don't have " + n + " coins.", NamedTextColor.RED);
                    return;
                }
                String what = Util.join(a, 2);
                offers.put(t.getUniqueId(), new Bet(p.getUniqueId(), n, what, System.currentTimeMillis()));
                t.sendMessage(Component.text(p.getName() + " bets you " + n + " coins: " + what + " ", NamedTextColor.GOLD)
                        .append(Component.text("[Accept]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/bet accept"))));
                EGPPlugin.msg(p, "Bet offered to " + t.getName() + ".", NamedTextColor.GRAY);
            }
        }
    }

    private String myBets(Player p) {
        ConfigurationSection s = yml.getConfigurationSection("bets");
        if (s == null) return "none";
        List<String> out = new ArrayList<>();
        for (String id : s.getKeys(false)) {
            if (p.getUniqueId().toString().equals(s.getString(id + ".a")) || p.getUniqueId().toString().equals(s.getString(id + ".b"))) {
                out.add("#" + id + " " + s.getString(id + ".what"));
            }
        }
        return out.isEmpty() ? "none" : String.join(", ", out);
    }

    // ------------------------------------------------------------------ favors board

    List<String> favorLines() {
        List<String> out = new ArrayList<>();
        ConfigurationSection s = yml.getConfigurationSection("favors");
        if (s == null) return out;
        for (String id : s.getKeys(false)) {
            String by = Bukkit.getOfflinePlayer(UUID.fromString(s.getString(id + ".by"))).getName();
            String taker = s.getString(id + ".taker");
            out.add("#" + id + " " + s.getString(id + ".what") + " - " + s.getLong(id + ".reward") + " coins (by " + by
                    + (taker == null ? ", open)" : ", taken by " + Bukkit.getOfflinePlayer(UUID.fromString(taker)).getName() + ")"));
        }
        return out;
    }

    private void favor(Player p, String[] a) {
        String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        String id = a.length > 1 ? a[1] : "";
        String base = "favors." + id;
        switch (sub) {
            case "post" -> {
                long n = a.length > 2 ? Util.parseLong(a[1], -1) : -1;
                if (n <= 0) {
                    EGPPlugin.msg(p, "/favor post <reward coins> <what you need>", NamedTextColor.YELLOW);
                    return;
                }
                if (!plugin.coins.take(p, n)) return;
                int next = yml.getInt("favor-next", 1);
                yml.set("favor-next", next + 1);
                yml.set("favors." + next + ".by", p.getUniqueId().toString());
                yml.set("favors." + next + ".reward", n);
                yml.set("favors." + next + ".what", Util.join(a, 2));
                save();
                Bukkit.broadcast(Component.text("New favor #" + next + " from " + p.getName() + ": " + Util.join(a, 2) + " (" + n + " coins) ",
                        NamedTextColor.AQUA).append(Component.text("[Take it]", NamedTextColor.GREEN)
                        .clickEvent(ClickEvent.runCommand("/favor take " + next))));
            }
            case "take" -> {
                if (!yml.contains(base) || yml.contains(base + ".taker")) {
                    EGPPlugin.msg(p, "That favor isn't open.", NamedTextColor.RED);
                    return;
                }
                if (p.getUniqueId().toString().equals(yml.getString(base + ".by"))) {
                    EGPPlugin.msg(p, "That's your own favor.", NamedTextColor.RED);
                    return;
                }
                yml.set(base + ".taker", p.getUniqueId().toString());
                save();
                EGPPlugin.msg(p, "You took favor #" + id + ". When it's done, the poster types /favor done " + id + " to pay you.", NamedTextColor.GREEN);
                Player by = Bukkit.getPlayer(UUID.fromString(yml.getString(base + ".by")));
                if (by != null) EGPPlugin.msg(by, p.getName() + " is doing your favor #" + id + ".", NamedTextColor.AQUA);
            }
            case "done", "cancel" -> {
                if (!yml.contains(base) || !p.getUniqueId().toString().equals(yml.getString(base + ".by"))) {
                    EGPPlugin.msg(p, "You can only " + sub + " your own favors.", NamedTextColor.RED);
                    return;
                }
                long n = yml.getLong(base + ".reward");
                String taker = yml.getString(base + ".taker");
                if (sub.equals("done")) {
                    if (taker == null) {
                        EGPPlugin.msg(p, "Nobody took it yet.", NamedTextColor.RED);
                        return;
                    }
                    plugin.coins.add(UUID.fromString(taker), n);
                    Player t = Bukkit.getPlayer(UUID.fromString(taker));
                    if (t != null) EGPPlugin.msg(t, p.getName() + " paid you " + n + " coins for favor #" + id + ".", NamedTextColor.GOLD);
                    EGPPlugin.msg(p, "Paid.", NamedTextColor.GREEN);
                } else {
                    plugin.coins.add(p.getUniqueId(), n);
                    EGPPlugin.msg(p, "Favor cancelled, " + n + " coins refunded.", NamedTextColor.GREEN);
                }
                yml.set(base, null);
                save();
            }
            default -> {
                List<String> lines = favorLines();
                EGPPlugin.msg(p, "Favors board (/favor post <coins> <what>, /favor take <#>, /favor done <#>, /favor cancel <#>):", NamedTextColor.AQUA);
                if (lines.isEmpty()) EGPPlugin.msg(p, " Nothing posted.", NamedTextColor.GRAY);
                for (String l : lines) EGPPlugin.msg(p, " " + l, NamedTextColor.WHITE);
            }
        }
    }

    Map<String, Long> bountyList() {
        Map<String, Long> out = new LinkedHashMap<>();
        ConfigurationSection s = yml.getConfigurationSection("bounties");
        if (s != null) for (String k : s.getKeys(false)) out.put(Bukkit.getOfflinePlayer(UUID.fromString(k)).getName(), s.getLong(k));
        return out;
    }
}
