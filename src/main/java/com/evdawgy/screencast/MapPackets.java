package com.evdawgy.screencast;

import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Sends map pixels straight to a player as a map data packet (only the changed rectangle).
 * This skips vanilla's item-frame map updates, which only happen about twice a second.
 * Uses Minecraft internals by reflection; if anything doesn't match, {@link #ok} is false and
 * ScreenCast falls back to the slower Bukkit path.
 */
final class MapPackets {
    static boolean ok;
    private static Constructor<?> packetCtor, mapIdCtor, patchCtor;
    private static Method getHandle, send;
    private static Field connection;

    private MapPackets() {}

    static void init(Logger log) {
        try {
            Class<?> packet = Class.forName("net.minecraft.network.protocol.game.ClientboundMapItemDataPacket");
            Class<?> mapId = Class.forName("net.minecraft.world.level.saveddata.maps.MapId");
            Class<?> patch = Class.forName("net.minecraft.world.level.saveddata.maps.MapItemSavedData$MapPatch");
            for (Constructor<?> c : packet.getConstructors()) {
                if (c.getParameterCount() == 5 && c.getParameterTypes()[0] == mapId) packetCtor = c;
            }
            mapIdCtor = mapId.getDeclaredConstructor(int.class);
            patchCtor = patch.getDeclaredConstructor(int.class, int.class, int.class, int.class, byte[].class);
            mapIdCtor.setAccessible(true);
            patchCtor.setAccessible(true);
            ok = packetCtor != null;
            if (!ok) log.warning("ScreenCast: map packet layout not recognised - using slower updates.");
            else log.info("ScreenCast: fast map updates enabled.");
        } catch (Throwable t) {
            ok = false;
            log.warning("ScreenCast: fast map updates unavailable (" + t + ") - using slower updates.");
        }
    }

    /** Sends a rectangle of pixels (data is w*h, row by row) for one map to one player. */
    static void send(Player p, int mapId, int x, int y, int w, int h, byte[] data) {
        if (!ok) return;
        try {
            Object handle = handle(p);
            if (handle == null) return;
            if (connection == null) connection = handle.getClass().getField("connection");
            Object conn = connection.get(handle);
            if (conn == null) return;
            Object packet = packetCtor.newInstance(mapIdCtor.newInstance(mapId), (byte) 0, true, Optional.empty(),
                    Optional.of(patchCtor.newInstance(x, y, w, h, data)));
            if (send == null) {
                for (Method m : conn.getClass().getMethods()) {
                    if (m.getName().equals("send") && m.getParameterCount() == 1
                            && m.getParameterTypes()[0].getName().equals("net.minecraft.network.protocol.Packet")) {
                        send = m;
                        break;
                    }
                }
            }
            send.invoke(conn, packet);
        } catch (Throwable t) {
            ok = false;
        }
    }

    private static Object handle(Player p) throws Exception {
        if (getHandle == null) getHandle = p.getClass().getMethod("getHandle");
        return getHandle.invoke(p);
    }
}
