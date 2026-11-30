package com.evdawgy.vrpuppet;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.EulerAngle;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A player model built from item display entities, one per body part, each showing the owner's skin
 * through the Stable Player Display resource pack. Each part sits at its joint (neck, shoulder, hip)
 * and is rotated around it every tick.
 */
public class Puppet {
    /** Body parts, the pack's model name for each, and which "slot" (multiple of part-spacing) it is stored at. */
    enum Part {
        HEAD("head", 0), RIGHT_ARM("right_arm", 1), LEFT_ARM("left_arm", 2),
        TORSO("torso", 3), RIGHT_LEG("right_leg", 4), LEFT_LEG("left_leg", 5);

        final String model;
        final int slot;

        Part(String model, int slot) {
            this.model = model;
            this.slot = slot;
        }
    }

    private static final Vector3f DOWN = new Vector3f(0, -1, 0);
    private static final Vector3f ONE = new Vector3f(1, 1, 1);

    private final VRPuppetPlugin plugin;
    private final UUID owner;
    private final ItemDisplay[] parts = new ItemDisplay[Part.values().length];
    private ItemDisplay heldRight;
    private ItemDisplay heldLeft;
    private TextDisplay nameTag;
    /** Invisible armor stand that wears the player's armor and holds their items, posed like the puppet. */
    private ArmorStand gear;

    // Calibration overrides (null = use config)
    Vector3f offsetOverride;
    Boolean armUpOverride;
    String label;

    private float bodyYaw = Float.NaN;
    private double walkPhase;
    private Vector lastFeet;
    private World world;

    public Puppet(VRPuppetPlugin plugin, Player owner) {
        this.plugin = plugin;
        this.owner = owner.getUniqueId();
    }

    public UUID owner() {
        return owner;
    }

    public List<Entity> entities() {
        List<Entity> list = new ArrayList<>();
        for (ItemDisplay d : parts) if (d != null) list.add(d);
        if (heldRight != null) list.add(heldRight);
        if (heldLeft != null) list.add(heldLeft);
        if (gear != null) list.add(gear);
        if (nameTag != null) list.add(nameTag);
        return list;
    }

    public boolean isSpawned() {
        return parts[0] != null && parts[0].isValid();
    }

    // ------------------------------------------------------------------ spawning

    public void spawn(Player skinOwner, Location at) {
        remove();
        world = at.getWorld();
        Location base = at.clone();
        base.setYaw(0);
        base.setPitch(0); // the pack's shader breaks if a part's pitch is changed; we only use transformations

        for (Part part : Part.values()) {
            ItemStack stack = skinItem(skinOwner, part);
            parts[part.ordinal()] = world.spawn(base, ItemDisplay.class, d -> setupDisplay(d, stack));
        }
        if (plugin.cfg().showGear) {
            gear = world.spawn(base, ArmorStand.class, a -> {
                a.setInvisible(true);
                a.setMarker(true);
                a.setArms(true);
                a.setBasePlate(false);
                a.setGravity(false);
                a.setInvulnerable(true);
                a.setSilent(true);
                a.setPersistent(false);
                a.setCanTick(false);
                a.setDisabledSlots(org.bukkit.inventory.EquipmentSlot.values());
            });
        }
        if (plugin.cfg().showHeldItems && !plugin.cfg().showGear) {
            heldRight = world.spawn(base, ItemDisplay.class, d -> setupDisplay(d, new ItemStack(Material.AIR)));
            heldLeft = world.spawn(base, ItemDisplay.class, d -> setupDisplay(d, new ItemStack(Material.AIR)));
        }
        if (plugin.cfg().showNameTag || label != null) {
            nameTag = world.spawn(base, TextDisplay.class, t -> {
                t.text(Component.text(label != null ? label : skinOwner.getName()));
                t.setBillboard(Display.Billboard.CENTER);
                t.setSeeThrough(true);
                t.setShadowed(true);
                t.setPersistent(false);
                t.setTeleportDuration(plugin.cfg().interpolationTicks);
                t.setViewRange(plugin.cfg().viewRange);
            });
        }
        plugin.visibility().hideFromViewersWhoShouldNotSee(this);
    }

    private void setupDisplay(ItemDisplay d, ItemStack stack) {
        d.setItemStack(stack);
        d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.THIRDPERSON_RIGHTHAND);
        d.setPersistent(false);
        d.setViewRange(plugin.cfg().viewRange);
        d.setTeleportDuration(plugin.cfg().interpolationTicks);
        d.setInterpolationDuration(plugin.cfg().interpolationTicks);
    }

    private static ItemStack skinItem(Player skinOwner, Part part) {
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) stack.getItemMeta();
        meta.setPlayerProfile(skinOwner.getPlayerProfile());
        meta.setItemModel(new NamespacedKey("animated_java", "blueprint/player_display/" + part.model));
        stack.setItemMeta(meta);
        return stack;
    }

    public void remove() {
        for (Entity e : entities()) e.remove();
        for (int i = 0; i < parts.length; i++) parts[i] = null;
        heldRight = heldLeft = null;
        gear = null;
        nameTag = null;
    }

    // ------------------------------------------------------------------ posing

    public void update(Player skinOwner, Pose pose) {
        if (!isSpawned() || !pose.feet().getWorld().equals(world)) {
            spawn(skinOwner, pose.feet());
            bodyYaw = Float.NaN;
        }
        PuppetConfig cfg = plugin.cfg();
        Location feet = pose.feet();
        Location head = pose.head();

        // Body turns to follow the head once the head turns past body-follow-angle.
        float headYaw = head.getYaw();
        if (Float.isNaN(bodyYaw)) bodyYaw = headYaw;
        float diff = PoseSources.wrap(headYaw - bodyYaw);
        if (Math.abs(diff) > cfg.bodyFollowAngle) {
            bodyYaw += diff - Math.copySign(cfg.bodyFollowAngle, diff);
        }
        bodyYaw += PoseSources.wrap(headYaw - bodyYaw) * 0.04f; // slow drift back to centre
        bodyYaw = PoseSources.wrap(bodyYaw);

        Vector forward = PoseSources.dir(bodyYaw, 0);
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        Quaternionf yawQ = new Quaternionf().rotationY((float) Math.toRadians(-bodyYaw + cfg.modelYaw + cfg.bodyYaw));

        double crouch = pose.sneaking() ? 0.2 : 0.0;
        // If the headset is lower than a standing neck (ducking/sitting), drop the upper body with it.
        double neckY = Math.min(feet.getY() + cfg.neckHeight - crouch, head.getY() - 0.12);
        Vector neck = new Vector(feet.getX(), neckY, feet.getZ());
        Vector hips = new Vector(feet.getX(), feet.getY() + cfg.hipHeight - crouch, feet.getZ());

        // --- torso
        place(Part.TORSO, neck, yawQ);

        // --- head: yaw + pitch from the headset, plus the 26.3 flip fix
        Quaternionf lookQ = new Quaternionf()
                .rotationY((float) Math.toRadians(-headYaw + cfg.modelYaw))
                .rotateX((float) Math.toRadians(head.getPitch() + cfg.headPitch));
        Quaternionf rollQ = new Quaternionf().rotationZ((float) Math.toRadians(cfg.headRoll));
        Quaternionf headQ = new Quaternionf(lookQ).mul(rollQ);
        // Flip around the middle of the head, not the neck: shift = look * (c - roll*c)
        Vector3f c = new Vector3f(0, cfg.headCenterY, 0);
        Vector3f flipShift = lookQ.transform(new Vector3f(c).sub(rollQ.transform(new Vector3f(c))));
        // Manual nudge from config (head-offset-x/y/z), in the body's frame: x = right, y = up, z = forward.
        Vector3f nudge = new Vector3f(cfg.headOffsetX, cfg.headOffsetY, cfg.headOffsetZ);
        Vector3f nudgeWorld = new Vector3f(right.toVector3f()).mul(nudge.x)
                .add(0, nudge.y, 0)
                .add(new Vector3f(forward.toVector3f()).mul(nudge.z));
        place(Part.HEAD, neck, headQ, flipShift.add(nudgeWorld));

        // --- arms point from the shoulder to the controller
        Vector shoulderR = neck.clone().add(right.clone().multiply(cfg.shoulderOffset));
        Vector shoulderL = neck.clone().add(right.clone().multiply(-cfg.shoulderOffset));
        boolean armUp = armUpOverride != null ? armUpOverride : cfg.armUp;
        Quaternionf armR = armRotation(shoulderR, pose.rightHand().toVector(), yawQ, armUp);
        Quaternionf armL = armRotation(shoulderL, pose.leftHand().toVector(), yawQ, armUp);
        place(Part.RIGHT_ARM, shoulderR, armR);
        place(Part.LEFT_ARM, shoulderL, armL);

        // --- legs swing while the player walks
        Vector feetNow = feet.toVector();
        double speed = lastFeet == null ? 0 : horizontal(feetNow.clone().subtract(lastFeet));
        lastFeet = feetNow;
        walkPhase += speed * 4.5;
        float swing = (float) (Math.sin(walkPhase) * Math.min(1.0, speed * 6.0) * 0.7);
        Vector3f axis = new Vector3f((float) right.getX(), 0, (float) right.getZ());
        Quaternionf legR = new Quaternionf().rotationAxis(swing, axis).mul(yawQ);
        Quaternionf legL = new Quaternionf().rotationAxis(-swing, axis).mul(yawQ);
        place(Part.RIGHT_LEG, hips.clone().add(right.clone().multiply(cfg.hipOffset)), legR);
        place(Part.LEFT_LEG, hips.clone().add(right.clone().multiply(-cfg.hipOffset)), legL);

        // --- held items at the controllers, angled like the arm holding them
        if (heldRight != null) placeHeld(heldRight, skinOwner.getInventory().getItemInMainHand(), pose.rightHand(), armR);
        if (heldLeft != null) placeHeld(heldLeft, skinOwner.getInventory().getItemInOffHand(), pose.leftHand(), armL);

        if (gear != null) placeGear(skinOwner, feet, head, pose, crouch, swing, shoulderR, shoulderL);

        if (nameTag != null) {
            nameTag.teleport(neck.clone().add(new Vector(0, 0.75, 0)).toLocation(world));
        }
    }

    // ------------------------------------------------------------------ armor & items

    /** Rz(180): Minecraft's entity models are drawn upside down and mirrored (scale -1,-1,1). */
    private static final Quaternionf FLIP = new Quaternionf().rotationZ((float) Math.PI);

    /**
     * Euler angles (armor stand pose) that make a limb which normally hangs straight down point at {@code dir}.
     * Entity rendering turns the model by (180 - bodyYaw) and flips it, so undo both.
     */
    private static EulerAngle limb(Vector3f dir, float bodyYaw) {
        Quaternionf w = new Quaternionf().rotationY((float) Math.toRadians(180 - bodyYaw));
        Quaternionf wInv = new Quaternionf(w).conjugate();
        Quaternionf world = new Quaternionf().rotationTo(DOWN, dir);
        Quaternionf model = new Quaternionf(FLIP).mul(wInv).mul(world).mul(w).mul(new Quaternionf(FLIP).conjugate());
        Vector3f e = model.getEulerAnglesZYX(new Vector3f());
        return new EulerAngle(e.x, e.y, e.z);
    }

    private static Vector3f dir(Vector from, Vector to) {
        Vector d = to.clone().subtract(from);
        if (d.lengthSquared() < 1e-4) return new Vector3f(0, -1, 0);
        d.normalize();
        return new Vector3f((float) d.getX(), (float) d.getY(), (float) d.getZ());
    }

    private void placeGear(Player p, Location feet, Location head, Pose pose, double crouch, float swing, Vector shoulderR, Vector shoulderL) {
        PuppetConfig cfg = plugin.cfg();
        float yaw = Float.isNaN(bodyYaw) ? head.getYaw() : bodyYaw;
        Location at = feet.clone().add(0, cfg.gearOffsetY - crouch, 0);
        at.setYaw(yaw);
        at.setPitch(0);
        gear.teleport(at);
        gear.setRotation(yaw, 0);

        float netYaw = PoseSources.wrap(head.getYaw() - yaw);
        gear.setHeadPose(new EulerAngle(Math.toRadians(head.getPitch()), Math.toRadians(netYaw), 0));
        gear.setBodyPose(EulerAngle.ZERO);
        gear.setRightArmPose(limb(dir(shoulderR, pose.rightHand().toVector()), yaw));
        gear.setLeftArmPose(limb(dir(shoulderL, pose.leftHand().toVector()), yaw));
        gear.setRightLegPose(new EulerAngle(-swing, 0, 0));
        gear.setLeftLegPose(new EulerAngle(swing, 0, 0));

        EntityEquipment from = p.getEquipment(), to = gear.getEquipment();
        if (from == null || to == null) return;
        copy(from.getHelmet(), to.getHelmet(), to::setHelmet);
        copy(from.getChestplate(), to.getChestplate(), to::setChestplate);
        copy(from.getLeggings(), to.getLeggings(), to::setLeggings);
        copy(from.getBoots(), to.getBoots(), to::setBoots);
        if (cfg.showHeldItems) {
            copy(from.getItemInMainHand(), to.getItemInMainHand(), to::setItemInMainHand);
            copy(from.getItemInOffHand(), to.getItemInOffHand(), to::setItemInOffHand);
        }
    }

    private static void copy(ItemStack want, ItemStack have, java.util.function.Consumer<ItemStack> set) {
        boolean wantAir = want == null || want.getType().isAir();
        boolean haveAir = have == null || have.getType().isAir();
        if (wantAir && haveAir) return;
        if (!wantAir && !haveAir && want.isSimilar(have)) return;
        set.accept(wantAir ? null : want.asOne());
    }

    private static double horizontal(Vector v) {
        return Math.sqrt(v.getX() * v.getX() + v.getZ() * v.getZ());
    }

    private static final Vector3f UP = new Vector3f(0, 1, 0);

    private static Quaternionf armRotation(Vector shoulder, Vector hand, Quaternionf yawQ, boolean armUp) {
        Vector d = hand.clone().subtract(shoulder);
        if (d.lengthSquared() < 1e-4) return new Quaternionf(yawQ);
        d.normalize();
        Vector3f dir = new Vector3f((float) d.getX(), (float) d.getY(), (float) d.getZ());
        // Turn the body-facing arm (hanging straight down) so it points at the hand.
        return new Quaternionf().rotationTo(armUp ? UP : DOWN, dir).mul(yawQ);
    }

    private void place(Part part, Vector joint, Quaternionf rotation) {
        place(part, joint, rotation, new Vector3f());
    }

    private void place(Part part, Vector joint, Quaternionf rotation, Vector3f extra) {
        ItemDisplay d = parts[part.ordinal()];
        if (d == null) return;
        PuppetConfig cfg = plugin.cfg();
        Location loc = joint.toLocation(world);
        loc.setYaw(0);
        loc.setPitch(0);
        d.teleport(loc);

        // 26.3 applies the player head's built-in half-block offset OUTSIDE the part's own
        // positioning, so every part sits at origin + modelOffset. Rotating the offset with the
        // part is what scattered them; cancel it with translation = -rotation * offset.
        Vector3f offset = offsetOverride != null ? new Vector3f(offsetOverride)
                : new Vector3f(cfg.modelOffsetX, cfg.modelOffsetY, cfg.modelOffsetZ);
        Vector3f translation = rotation.transform(new Vector3f(offset)).negate();

        // Optional extra pivot for limbs (config arm-pivot-y / leg-pivot-y; normally 0).
        float pivotY = switch (part) {
            case RIGHT_ARM, LEFT_ARM -> cfg.armPivotY;
            case RIGHT_LEG, LEFT_LEG -> cfg.legPivotY;
            default -> 0f;
        };
        if (pivotY != 0f) {
            Vector3f p = new Vector3f(0, pivotY, 0);
            translation.add(new Vector3f(p).sub(rotation.transform(new Vector3f(p))));
        }

        translation.add(extra);
        translation.add(0, -(float) (cfg.partSpacing * part.slot), 0);
        d.setTransformation(new Transformation(translation, rotation, ONE, new Quaternionf()));
        d.setInterpolationDelay(0);
    }

    private void placeHeld(ItemDisplay d, ItemStack item, Location hand, Quaternionf armRotation) {
        if (!item.isSimilar(d.getItemStack())) {
            d.setItemStack(item.getType().isAir() ? new ItemStack(Material.AIR) : item.asOne());
        }
        Location loc = hand.clone();
        loc.setYaw(0);
        loc.setPitch(0);
        d.teleport(loc);
        d.setTransformation(new Transformation(new Vector3f(), armRotation, new Vector3f(0.6f, 0.6f, 0.6f), new Quaternionf()));
        d.setInterpolationDelay(0);
    }
}
