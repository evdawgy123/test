package com.evdawgy.vrpuppet;

import org.bukkit.Location;

/**
 * One frame of body tracking: where the feet, head and both hands are.
 * Head and hand Locations carry yaw/pitch for their facing direction.
 */
public record Pose(Location feet, Location head, Location rightHand, Location leftHand, boolean sneaking) {}
