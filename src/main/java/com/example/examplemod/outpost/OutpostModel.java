package com.example.examplemod.outpost;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

import static net.minecraft.world.level.block.Blocks.*;

/** Server-side articulated scenery. All coordinates are in blocks, facing south (+Z). */
public final class OutpostModel {
    private static final int FRAME_TICKS = 3;
    private static final int[] SIDES = {-1, 1};
    private static final Block STEEL = NETHERITE_BLOCK;
    private static final Block BRASS = GOLD_BLOCK;
    private static final Block PAINT = YELLOW_TERRACOTTA;
    private final ServerLevel world;
    private final boolean spider;
    private final double railY;
    private final List<OutpostPart> parts = new ArrayList<>();
    final OutpostJoint body = new OutpostJoint(), helm = new OutpostJoint(), cloak = new OutpostJoint();
    final OutpostJoint upperGuard = new OutpostJoint(), lowerGuard = new OutpostJoint();
    final OutpostJoint shield = new OutpostJoint(), cannon = new OutpostJoint();
    final OutpostJoint[] thigh = {new OutpostJoint(), new OutpostJoint()};
    final OutpostJoint[] shin = {new OutpostJoint(), new OutpostJoint()};
    final OutpostJoint[] boot = {new OutpostJoint(), new OutpostJoint()};
    final OutpostJoint[] upperArm = {new OutpostJoint(), new OutpostJoint()};
    final OutpostJoint[] gauntlet = {new OutpostJoint(), new OutpostJoint()};
    final CommandantRig knight;
    private final OutpostJoint carriage = new OutpostJoint();
    private final OutpostJoint ropes = new OutpostJoint();
    private final OutpostJoint jaw = new OutpostJoint();
    private final OutpostJoint hopper = new OutpostJoint(true);
    private final OutpostJoint[] claws = {new OutpostJoint(true), new OutpostJoint(true)};
    private boolean exposed;
    private boolean primed;
    private double ropeLength;

    public OutpostModel(ServerLevel world, BlockPos origin, boolean spider, int level, boolean moduleA, boolean moduleB) {
        this.world = world;
        this.spider = spider;
        railY = origin.getY() + 13.5; // Centre of the horizontal chains.
        knight = spider ? null : new CommandantRig(this,world);
        if (spider) crusher(moduleA, moduleB);
        else CommandantArmor.equip(this,level,moduleA,moduleB);
        reactor(Math.clamp(level, 1, 5));
        if (!spider) {
            body.label("body");
            helm.label("helm");
            for (int i=0;i<2;i++) {
                boot[i].label("boot"+i);
                shin[i].label("shin"+i);
                upperArm[i].label(i==0 ? "left_arm" : "right_arm");
            }
        }
        pose(origin.getX() + .5, origin.getY() + (spider ? 9 : 1),
                origin.getZ() + .5 - (spider ? 3 : 6), 0, false, false, 0);
        try {
            for (OutpostPart part : parts) {
                if (!world.addFreshEntity(part)) throw new IllegalStateException("Could not spawn outpost display");
            }
        } catch (RuntimeException failure) {
            remove();
            throw failure;
        }
    }

    public void remove() {
        for (OutpostPart part : parts) if (!part.isRemoved()) part.discard();
        parts.clear();
    }

    /** Sample the physical state at 20/3 Hz. React to telegraphs and hit windows immediately. */
    public void pose(double x, double y, double z, double angle, boolean vulnerable, boolean charging, int age) {
        if (parts.isEmpty()) return;
        if (!spider) {
            var motion = new CommandantMotion(new Vec3(x,y-1,z+6));
            knight.animate(motion,angle,vulnerable,charging,age);
            return;
        }
        boolean changed = exposed != vulnerable || primed != charging;
        if (!changed && age % FRAME_TICKS != 0) return;
        exposed = vulnerable;
        primed = charging;
        body.move(x, y, z, 0);
        double gap = vulnerable ? .55 : 0;
        upperGuard.move(x, y + gap, z, 0);
        lowerGuard.move(x, y - gap, z, 0);
        carriage.move(x, railY, z, 0);
        ropes.move(x, y + 3.22, z, 0);
        double length = Math.max(.05, railY - y - 3.22);
        if (Math.abs(length - ropeLength) > .001) {
            ropeLength = length;
            for (OutpostPart rope : ropes.members) rope.stretch(length);
        }
        hopper.show(!vulnerable);
        if (!vulnerable) hopper.move(x, y - 1.42, z, angle);
        jaw.move(x, y - (charging ? .45 : vulnerable ? .22 : 0), z, 0);
        for (int i = 0; i < SIDES.length; i++) {
            int s = SIDES[i];
            double raise = charging ? .35 : vulnerable ? -.27 : 0;
            claws[i].move(x + s * 1.65, y + .12, z, s * raise);
        }
    }

    // Both encounters put the exposed target at (0, 0, 1.4) relative to the reactor.
    private void reactor(int level) {
        double h = spider ? 0 : 4.35;
        body.box(STEEL, 0, h, 1.16, 1.82, 1.75, .43);
        body.box(EXPOSED_COPPER, 0, h, 1.38, 1.57, 1.51, .16);
        body.box(DIAMOND_BLOCK, 0, h, 1.49, 1.32, 1.26, .19);
        body.box(SEA_LANTERN, 0, h, 1.59, .66, .66, .08);
        body.box(CYAN_STAINED_GLASS, 0, h, 1.63, 1.37, 1.31, .12);
        for (int s : SIDES) {
            OutpostJoint guard = s > 0 ? upperGuard : lowerGuard;
            guard.box(STEEL, 0, h + s * .47, 1.73, 1.58, .48, .13);
            guard.box(spider ? PAINT : POLISHED_BLACKSTONE, 0, h + s * .49, 1.81, 1.48, .32, .06);
        }
        for (int i = 0; i < level; i++)
            upperGuard.box(BRASS, (i - (level - 1) / 2.0) * .23, h + .49, 1.85, .12, .21, .05);
    }


    private void crusher(boolean magnet, boolean secondFloor) {
        body.box(STEEL, 0, .09, 0, 3.73, 2.19, 2.42);
        body.box(PAINT, 0, 1.1, 0, 4.09, .76, 2.71);
        body.box(POLISHED_BASALT, 0, 1.54, -.1, 2.48, .34, 2.12);
        body.box(CUT_COPPER, 0, -.99, -.19, 2.85, .72, 1.76);
        for (int i = 0; i < SIDES.length; i++) {
            int s = SIDES[i];
            body.slant(RED_CONCRETE, 1.45*s, 1.1, 1.36, .34, .87, .08, 44*s);
            body.box(COPPER_BLOCK, 1.7*s, -.08, 1.2, .32, 1.74, .39);
            body.box(BRASS, 1.7*s, -.62, 1.21, .54, .26, .52);
            body.box(CUT_COPPER, 1.23*s, .08, 1.29, .57, .57, .4);
            body.box(OCHRE_FROGLIGHT, 1.23*s, .08, 1.52, .33, .33, .12);
            body.box(DIAMOND_BLOCK, 1.88*s, .03, 0, .13, .48, 1.37);
            // Four hydraulic arms reach the front and back cables. Safety lines pay out on a fall.
            for (int d : SIDES) {
                body.beam(STEEL, .48, 1.46*s, .28, .78*d, 2.6*s, 1.55, 2.17*d);
                body.beam(COPPER_BLOCK, .31, 2.6*s, 1.55, 2.17*d, 2.94*s, 2.45, 2.6*d);
                body.beam(STEEL, .46, 2.94*s, 2.45, 2.6*d, 3.51*s, 3.35, 3*d);
                body.box(PAINT, 2.6*s, 1.55, 2.17*d, .64, .62, .64);
                body.box(CUT_COPPER, 3.51*s, 3.32, 3*d, .58, .55, .58);
                ropes.box(POLISHED_BLACKSTONE, 3.51*s, .5, 3*d, .16, 1, .16);
                carriage.box(STEEL, 3.51*s, .06, 3*d, 1.28, .76, .74);
                carriage.box(PAINT, 3.51*s, -.09, 3*d, .86, .73, .91);
                carriage.box(POLISHED_DEEPSLATE, 3.51*s, -.03, 3*d, .52, .52, 1.01);
                // Free pincers are mirrored about the body and lift before the attack.
                OutpostJoint claw = claws[i];
                claw.beam(STEEL, .43, 0, 0, d*.52, s*1.72, 1.39, d*.94);
                claw.box(BRASS, s*1.72, 1.39, d*.94, .55, .55, .57);
                claw.beam(STEEL, .38, s*1.72, 1.39, d*.94, s*2.99, .42, d*1.48);
                claw.beam(RED_CONCRETE, .32, s*2.99, .42, d*1.48, s*3.47, -.51, d*1.68);
                claw.beam(POLISHED_DEEPSLATE, .19, s*3.47, -.51, d*1.68, s*3.57, -1.48, d*1.91);
            }
        }
        body.box(BLACK_CONCRETE, 0, -1.14, 1.15, 2.14, .98, .38);
        body.box(POLISHED_DEEPSLATE, 0, -.92, 1.44, 2.36, .29, .46);
        jaw.box(POLISHED_DEEPSLATE, 0, -1.67, 1.4, 2.21, .3, .64);
        for (int i = 0; i < 4; i++) {
            body.box(IRON_BLOCK, i*.51 - .78, -1.12, 1.54, .26, .47, .32);
            jaw.box(IRON_BLOCK, i*.51 - .66, -1.48, 1.58, .23, .42, .32);
        }
        if (magnet) {
            for (int s : SIDES) {
                body.box(RED_CONCRETE, s*1.55, -1.36, -.05, .53, 1.24, 1.09);
                body.box(IRON_BLOCK, s*1.55, -2.02, -.05, .54, .36, 1.11);
            }
        }

        // The entire chain and skip pivot about a single hook, with the bottom at body Y - 5.3.
        hopper.box(CHAIN, 0, -.79, 0, 2.15, 1.66, 2.15);
        hopper.box(STEEL, 0, -1.65, 0, .63, .47, .69);
        hopper.box(RED_TERRACOTTA, 0, -2.87, 0, 3.08, 1.4, 2.32);
        hopper.box(DEEPSLATE_GOLD_ORE, 0, -2.1, 0, 2.96, .65, 2.2);
        hopper.box(DEEPSLATE_IRON_ORE, 0, -1.79, -.09, 1.59, .51, 1.42);
        for (int s : SIDES) {
            hopper.box(STEEL, 0, -2.87 + s*.67, 0, 3.35, .22, 2.59);
            hopper.box(CUT_COPPER, s*1.48, -2.87, 0, .21, 1.5, 2.51);
            for (int d : SIDES)
                hopper.beam(POLISHED_DEEPSLATE, .16, 0, -3.4, 1.19*d, 1.4*s, -2.27, 1.19*d);
        }
        hopper.box(secondFloor ? BRASS : POLISHED_DEEPSLATE, 0, -3.74, 0, 2.49, .28, 1.94);
        if (secondFloor) hopper.box(STEEL, 0, -3.86, 0, 2.19, .1, 1.7);
    }

    /** Every member stays at the same pivot. Only vanilla position/rotation packets change its pose. */
    final class OutpostJoint {
        private final List<OutpostPart> members = new ArrayList<>();
        private final boolean roll;
        private double lastX = Double.NaN, lastY, lastZ;
        private float rotation, tilt;
        private boolean visible = true;

        OutpostJoint() {
            this(false);
        }

        OutpostJoint(boolean roll) {
            this.roll = roll;
        }

        void move(double x, double y, double z, double angle) {
            place(new Vec3(x,y,z),roll ? Math.PI/2 : angle,roll ? angle : 0);
        }

        void label(String name) {
            for (var part : members) part.addTag("ccec_"+name);
        }

        void place(Vec3 at,double yaw,double pitch) {
            // Block displays sample light at the entity pivot. Keep a crouching chest above the floor.
            if (!spider && (this==body || this==upperGuard || this==lowerGuard)) {
                at=at.add(0,3*Math.cos(pitch),0).add(CommandantMotion.forward(yaw).scale(3*Math.sin(pitch)));
            }
            double x=at.x, y=at.y, z=at.z;
            // The vanilla move packet quantises rotations to 1/256 turn.
            float degrees = Math.round(yaw * 128 / Math.PI) * (360f / 256);
            float vertical = Math.round(pitch * 128 / Math.PI) * (360f / 256);
            boolean moved = x != lastX || y != lastY || z != lastZ;
            if (!moved && rotation == degrees && tilt == vertical) return;
            for (OutpostPart part : members) {
                if (moved) part.setPos(x, y, z);
                part.setYRot(degrees);
                part.setXRot(vertical);
            }
            lastX = x;
            lastY = y;
            lastZ = z;
            rotation = degrees;
            tilt = vertical;
        }

        void show(boolean value) {
            if (visible == value) return;
            visible = value;
            for (OutpostPart part : members) part.showBlock(value);
        }

        void box(Block block, double x, double y, double z, double w, double h, double depth) {
            slant(block, x, y, z, w, h, depth, 0);
        }

        void slant(Block block, double x, double y, double z, double w, double h, double depth, double degrees) {
            add(block, new Vector3f((float)x, (float)y, (float)z),
                    new Vector3f((float)w, (float)h, (float)depth), new Quaternionf().rotationZ((float)Math.toRadians(degrees)));
        }

        void beam(Block block, double width, double x, double y, double z, double endX, double endY, double endZ) {
            Vector3f axis = new Vector3f((float)(endX-x), (float)(endY-y), (float)(endZ-z));
            Vector3f middle = new Vector3f((float)x, (float)y, (float)z).fma(.5f, axis);
            Vector3f size = new Vector3f((float)width, axis.length() + .04f, (float)width);
            add(block, middle, size, new Quaternionf().rotationTo(new Vector3f(0, 1, 0), axis.normalize()));
        }

        private void add(Block block, Vector3f center, Vector3f size, Quaternionf orientation) {
            if (!spider && (this==body || this==upperGuard || this==lowerGuard)) center.y-=3;
            // A fixed quarter-turn maps entity pitch onto world Z, enabling a rolling pendulum
            // with the same cheap rotation packets as a yawing shield.
            if (roll) {
                Quaternionf basis = new Quaternionf().rotationY((float)(Math.PI / 2));
                center.rotate(basis);
                orientation.premul(basis);
            }
            Vector3f corner = new Vector3f(size).mul(-.5f).rotate(orientation).add(center);
            OutpostPart part = new OutpostPart(world, block, corner, size, orientation);
            if (roll) part.setYRot(90);
            members.add(part);
            parts.add(part);
        }
    }

    /** The client receives an ordinary block display. Live fights alone own these temporary entities. */
    private static final class OutpostPart extends Display.BlockDisplay {
        private final Block material;
        private final Vector3f corner;

        OutpostPart(ServerLevel world, Block block, Vector3f corner, Vector3f size, Quaternionf orientation) {
            super(EntityType.BLOCK_DISPLAY, world);
            material = block;
            this.corner = corner;
            setNoGravity(true);
            setInvulnerable(true);
            addTag("ccec_outpost_part");
            configure(size, orientation);
        }

        @Override
        public boolean shouldBeSaved() {
            return false;
        }

        void stretch(double length) {
            configure(new Vector3f(.16f, (float)length, .16f), new Quaternionf());
        }

        private void configure(Vector3f size, Quaternionf orientation) {
            CompoundTag tag = appearance(material);
            tag.putInt(TAG_POS_ROT_INTERPOLATION_DURATION, FRAME_TICKS);
            tag.putInt(TAG_TRANSFORMATION_INTERPOLATION_DURATION, FRAME_TICKS);
            tag.putInt(TAG_TRANSFORMATION_START_INTERPOLATION, 0);
            Transformation transform = new Transformation(corner, orientation, size, new Quaternionf());
            tag.put(TAG_TRANSFORMATION, Transformation.CODEC.encodeStart(NbtOps.INSTANCE, transform).getOrThrow());
            readAdditionalSaveData(tag);
        }

        void showBlock(boolean visible) {
            readAdditionalSaveData(appearance(visible ? material : AIR));
        }

        private CompoundTag appearance(Block block) {
            CompoundTag tag = new CompoundTag();
            tag.put(TAG_BLOCK_STATE, NbtUtils.writeBlockState(block.defaultBlockState()));
            if (block == SEA_LANTERN || block == OCHRE_FROGLIGHT || block == SHROOMLIGHT
                    || block == REDSTONE_BLOCK || block == DIAMOND_BLOCK || block == CYAN_STAINED_GLASS) {
                CompoundTag light = new CompoundTag();
                light.putInt("block", 15);
                light.putInt("sky", 15);
                tag.put(TAG_BRIGHTNESS, light);
            }
            return tag;
        }
    }
}
