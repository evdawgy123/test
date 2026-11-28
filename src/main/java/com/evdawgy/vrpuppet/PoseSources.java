package com.evdawgy.vrpuppet;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

/** Builds Poses either from real VR data or, for testing without a headset, from a normal player. */
public final class PoseSources {
    private PoseSources() {}

    /** Pose from VSE tracking data. Null if the player isn't sending VR data right now. */
    @Nullable
    public static Pose fromVR(Player player) {
        Location head = VSEData.location(player, "head.pos");
        Location right = VSEData.location(player, "righthand.pos");
        Location left = VSEData.location(player, "lefthand.pos");
        if (head == null || right == null || left == null) return null;
        if (!head.getWorld().equals(player.getWorld())) return null;
        return new Pose(player.getLocation(), head, right, left, player.isSneaking());
    }

    /**
     * Test pose for a NON-VR player: a copy of them standing at {@code anchor}, facing back toward them.
     * The copy's head follows where the player looks; its right arm points where the player looks,
     * and its left arm waves slowly so you can check both arms move.
     */
    public static Pose test(Player player, Location anchor, long tick) {
        Location eye = player.getEyeLocation();
        float yaw = anchor.getYaw();
        // Mirror the player's head turn relative to the anchor facing.
        float headYaw = yaw + (wrap(eye.getYaw() - yaw - 180f));
        Location feet = anchor.clone();
        feet.setYaw(yaw);
        feet.setPitch(0);

        Location head = feet.clone().add(0, 1.62, 0);
        head.setYaw(headYaw);
        head.setPitch(eye.getPitch());

        Vector forward = dir(yaw, 0);
        Vector right = new Vector(-forward.getZ(), 0, forward.getX()); // the copy's right side
        Vector shoulderR = feet.toVector().add(new Vector(0, 1.4, 0)).add(right.clone().multiply(0.31));
        Vector shoulderL = feet.toVector().add(new Vector(0, 1.4, 0)).add(right.clone().multiply(-0.31));

        // Right hand: 0.6 blocks out along where the player is looking (mirrored).
        Vector look = dir(headYaw, eye.getPitch());
        Location rightHand = shoulderR.clone().add(look.multiply(0.6)).toLocation(feet.getWorld());
        rightHand.setYaw(headYaw);
        rightHand.setPitch(eye.getPitch());

        // Left hand: slow wave out to the side and back.
        double t = tick / 20.0;
        Vector wave = right.clone().multiply(-0.35 - 0.25 * Math.sin(t * 2))
                .add(new Vector(0, -0.35 + 0.45 * Math.sin(t * 2), 0))
                .add(forward.clone().multiply(0.15));
        Location leftHand = shoulderL.clone().add(wave).toLocation(feet.getWorld());
        leftHand.setYaw(yaw);
        leftHand.setPitch(0);

        return new Pose(feet, head, rightHand, leftHand, false);
    }

    /** Minecraft facing vector for a yaw/pitch (degrees). */
    public static Vector dir(float yawDeg, float pitchDeg) {
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);
        double xz = Math.cos(pitch);
        return new Vector(-xz * Math.sin(yaw), -Math.sin(pitch), xz * Math.cos(yaw));
    }

    public static float wrap(float deg) {
        deg %= 360f;
        if (deg >= 180f) deg -= 360f;
        if (deg < -180f) deg += 360f;
        return deg;
    }
}
