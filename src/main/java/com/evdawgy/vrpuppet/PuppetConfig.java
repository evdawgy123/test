package com.evdawgy.vrpuppet;

import org.bukkit.configuration.file.FileConfiguration;

public final class PuppetConfig {
    final double partSpacing;
    final float headRoll;
    final float modelYaw;
    final double neckHeight;
    final double hipHeight;
    final double shoulderOffset;
    final double hipOffset;
    final float bodyFollowAngle;
    final boolean showHeldItems;
    final boolean showNameTag;
    final float viewRange;
    final int interpolationTicks;
    final float armPivotY;
    final float headCenterY;
    final boolean armUp;
    final float headPitch;
    final float bodyYaw;
    final float headOffsetX;
    final float headOffsetY;
    final float headOffsetZ;
    final float modelOffsetX;
    final float modelOffsetY;
    final float modelOffsetZ;
    final float legPivotY;
    final boolean showGear;
    final float gearOffsetY;

    PuppetConfig(FileConfiguration c) {
        partSpacing = c.getDouble("part-spacing", 1024.0);
        headRoll = (float) c.getDouble("extra-head-roll-degrees", 180.0);
        modelYaw = (float) c.getDouble("model-yaw-degrees", 0.0);
        neckHeight = c.getDouble("neck-height", 1.45);
        hipHeight = c.getDouble("hip-height", 0.75);
        shoulderOffset = c.getDouble("shoulder-offset", 0.3125);
        hipOffset = c.getDouble("hip-offset", 0.125);
        bodyFollowAngle = (float) c.getDouble("body-follow-angle", 35.0);
        showHeldItems = c.getBoolean("show-held-items", true);
        showNameTag = c.getBoolean("show-name-tag", true);
        viewRange = (float) c.getDouble("view-range", 1.0);
        interpolationTicks = Math.max(0, c.getInt("interpolation-ticks", 2));
        armPivotY = (float) c.getDouble("arm-pivot-y", 0.0);
        headCenterY = (float) c.getDouble("head-center-y", 0.234);
        armUp = c.getBoolean("arm-model-points-up", false);
        headPitch = (float) c.getDouble("extra-head-pitch-degrees", 180.0);
        bodyYaw = (float) c.getDouble("body-yaw-degrees", 180.0);
        headOffsetX = (float) c.getDouble("head-offset-x", 0.0);
        headOffsetY = (float) c.getDouble("head-offset-y", 0.45);
        headOffsetZ = (float) c.getDouble("head-offset-z", 0.0);
        modelOffsetX = (float) c.getDouble("model-offset-x", 0.5);
        modelOffsetY = (float) c.getDouble("model-offset-y", 0.0);
        modelOffsetZ = (float) c.getDouble("model-offset-z", 0.5);
        legPivotY = (float) c.getDouble("leg-pivot-y", 0.0);
        showGear = c.getBoolean("show-armor-and-items", true);
        gearOffsetY = (float) c.getDouble("armor-offset-y", 0.0);
    }
}
