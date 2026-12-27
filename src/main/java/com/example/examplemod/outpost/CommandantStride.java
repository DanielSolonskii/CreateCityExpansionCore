package com.example.examplemod.outpost;

import net.minecraft.world.phys.Vec3;

/** Server-tick gait. All anchors are in world space, including during turns. */
final class CommandantStride {
    record Leg(Vec3 hip, Vec3 knee, Vec3 ankle, double footYaw, double footPitch) {}

    private static final double HIP = 3.55, OFFSET = .88, SOLE = .46;
    private static final double THIGH = 1.67, SHIN = 1.57;
    // Keep a little flex at full extension so the knee never flips through straight.
    private static final double REACH = THIGH + SHIN - .02;
    private final Leg[] legs = new Leg[2];
    private final Vec3[] feet = new Vec3[2];
    private final double[] footYaw = new double[2];
    private Vec3 previousBase;
    private double previousYaw;
    private int swing = -1, next, contact = -1;
    private int elapsed, duration;
    private double lift, takeoffY, clearance, pitch;

    Leg leg(int index) { return legs[index]; }
    double lift() { return lift; }
    boolean landed(int index) { return contact == index; }

    void tick(Vec3 base, double yaw, boolean stunned, boolean ramming) {
        contact = -1;
        if (previousBase == null || base.distanceToSqr(previousBase) > 2.3 * 2.3) {
            placeFeet(base, yaw, stunned);
        }
        Vec3 motion = new Vec3(base.x - previousBase.x, 0, base.z - previousBase.z);
        double turn = angleDelta(yaw, previousYaw);
        previousBase = base;
        previousYaw = yaw;

        if (swing < 0 && !stunned) planStep(base, yaw, motion, turn, ramming);
        double arc = 0;
        if (swing >= 0) arc = swingFoot(base, yaw, motion, turn, stunned);

        Vec3 left = footRoot(base, yaw, 0);
        Vec3 right = footRoot(base, yaw, 1);
        double ceiling = Math.min(reachableLift(left, feet[0]), reachableLift(right, feet[1]));
        if (!Double.isFinite(ceiling)) {
            // A forced displacement may invalidate even the fully crouched stance.
            placeFeet(base, yaw, stunned);
        } else {
            // The hips dip at weight transfer and rise as the swing foot passes underneath.
            double target = stunned ? -.55 : swing < 0 && contact < 0 ? 0
                    : (ramming ? -.18 : -.045) - .13 * (1 - arc);
            lift = Math.min(ceiling, lift + (target - lift) * (stunned ? .24 : .38));
        }
        Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        legs[0] = solveLeg(0, left, forward);
        legs[1] = solveLeg(1, right, forward);
    }

    private void placeFeet(Vec3 base, double yaw, boolean stunned) {
        previousBase = base;
        previousYaw = yaw;
        swing = contact = -1;
        next = 0;
        lift = stunned ? -.55 : 0;
        pitch = 0;
        for (int i = 0; i < 2; i++) {
            feet[i] = footRoot(base, yaw, i);
            footYaw[i] = yaw;
        }
    }

    /** A neutral ankle directly below the corresponding hip. */
    private static Vec3 footRoot(Vec3 base, double yaw, int i) {
        double side = i == 0 ? -OFFSET : OFFSET;
        return base.add(side * Math.cos(yaw), SOLE, side * Math.sin(yaw));
    }

    private void planStep(Vec3 base, double yaw, Vec3 motion, double turn, boolean ramming) {
        double speed = motion.length() + OFFSET * Math.abs(turn);
        double drift = footRoot(base, yaw, next).distanceTo(feet[next]);
        if (speed < .045 && drift < .25 && Math.abs(angleDelta(yaw, footYaw[next])) < .28) {
            int other = 1 - next;
            if (footRoot(base, yaw, other).distanceTo(feet[other]) < .25
                    && Math.abs(angleDelta(yaw, footYaw[other])) < .28) return;
            next = other;
        }
        swing = next;
        elapsed = 0;
        takeoffY = feet[swing].y;
        // Bound both the distance travelled and the rotation during a single support.
        double rate = Math.max(speed / 1.38, Math.abs(turn) / .70);
        duration = speed < .045 ? 6 : (int)Math.round(Math.clamp(1 / rate, 3, 10));
        clearance = ramming ? .54 : Math.clamp(.22 + speed * 1.15, .24, .48);
    }

    private double swingFoot(Vec3 base, double yaw, Vec3 motion, double turn, boolean stunned) {
        int i = swing;
        // A sudden charge can start halfway through a slow step. Land early before
        // the pinned leg would drag the pelvis down beyond a natural squat.
        Vec3 support = footRoot(base.add(motion), yaw + turn, 1 - i);
        if (stunned || support.distanceToSqr(feet[1 - i]) > 1.55 * 1.55) {
            duration = Math.min(duration, elapsed + (stunned ? 2 : 1));
        }
        double before = (double) elapsed / duration;
        double phase = (double) ++elapsed / duration;
        // Predict mid-stance, recomputing the destination if the pilot changes course.
        // Consume only the remaining fraction of the cubic ease, so a moving goal
        // cannot drag the foot that is currently bearing weight.
        double ahead = stunned ? 0 : duration - elapsed + duration * .46;
        double targetYaw = yaw + turn * ahead;
        Vec3 goal = footRoot(base.add(motion.scale(ahead)), targetYaw, i);
        double previous = before * before * (3 - 2 * before);
        double blend = phase * phase * (3 - 2 * phase);
        double fraction = (blend - previous) / (1 - previous);
        double arc = 16 * phase * phase * (1 - phase) * (1 - phase);
        Vec3 horizontal = feet[i].lerp(goal, fraction);
        double height = takeoffY + (goal.y - takeoffY) * blend + clearance * arc;
        feet[i] = new Vec3(horizontal.x, height, horizontal.z);
        footYaw[i] += angleDelta(targetYaw, footYaw[i]) * fraction;
        pitch = clearance * arc * (1.05 - 1.7 * phase);
        if (elapsed == duration) {
            feet[i] = goal;
            contact = i;
            next = 1 - i;
            swing = -1;
        }
        return arc;
    }

    private static double angleDelta(double yaw, double reference) {
        return Math.IEEEremainder(yaw - reference, Math.PI * 2);
    }

    private static double reachableLift(Vec3 root, Vec3 ankle) {
        double dx = ankle.x - root.x, dz = ankle.z - root.z;
        return Math.sqrt(REACH * REACH - dx * dx - dz * dz) + ankle.y - root.y - (HIP - SOLE);
    }

    private Leg solveLeg(int i, Vec3 root, Vec3 forward) {
        Vec3 hip = root.add(0, HIP - SOLE + lift, 0);
        Vec3 axis = feet[i].subtract(hip);
        double length = axis.length();
        axis = axis.scale(1 / length);
        // The two bone spheres meet in a circle. Pick its forward-most point.
        Vec3 pole = forward.subtract(axis.scale(forward.dot(axis))).normalize();
        double along = (THIGH * THIGH - SHIN * SHIN + length * length) / (2 * length);
        double radius = Math.sqrt(Math.max(0, THIGH * THIGH - along * along));
        Vec3 knee = hip.add(axis.scale(along)).add(pole.scale(radius));
        return new Leg(hip, knee, feet[i], footYaw[i], swing == i ? pitch : 0);
    }
}
