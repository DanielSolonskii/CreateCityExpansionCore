package com.example.examplemod.outpost;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineProvider;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/** Loaded only with Sable 2.0.6. Each fight owns a private, terrain-free Rapier scene. */
final class SableOutpostPhysics implements OutpostPhysics.OutpostRotor {
    private static final String PROVIDER = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipelineProvider";
    private final PhysicsPipeline scene;
    private final BoxPhysicsObject body;
    private final RigidBodyHandle handle;
    private final Vector3d scratch = new Vector3d();

    static OutpostPhysics.OutpostRotor open(ServerLevel level) {
        if (!PROVIDER.equals(PhysicsPipelineProvider.INSTANCE.getClass().getName())) return null;
        SubLevelPhysicsSystem world = SubLevelPhysicsSystem.get(level);
        if (world == null) return null;
        // Never install this system on the level or tick the level's actual pipeline.
        SubLevelPhysicsSystem local = new SubLevelPhysicsSystem(level);
        PhysicsPipeline scene = local.getPipeline();
        if (scene == world.getPipeline()) throw new IllegalStateException("Shared Sable scene");
        try {
            scene.init(new Vector3d(), 0.0);
            // Rapier 2.0.6 config setters are process-global. Keep the world's settings.
            return new SableOutpostPhysics(local);
        } catch (RuntimeException | LinkageError failure) {
            scene.dispose();
            throw failure;
        }
    }

    private SableOutpostPhysics(SubLevelPhysicsSystem local) {
        scene = local.getPipeline();
        // A unit cube of mass 6 has Izz = 1. Only angular impulses about Z
        // act on it. Resolve gravity into torque in OutpostPhysics: Sable 2.0.6
        // joint factories would bind to the level's scene instead of this one.
        body = new BoxPhysicsObject(new Pose3d(), new Vector3d(0.5), 6.0);
        body.onAddition(local);
        handle = new RigidBodyHandle(body, local);
    }

    @Override public void beginTick() {
        scene.prePhysicsTicks();
    }

    @Override public void rotate(double impulse, double seconds) {
        if (impulse != 0.0) handle.applyAngularImpulse(scratch.set(0, 0, impulse));
        scene.physicsTick(seconds);
        body.updatePose();
    }

    @Override public double angle() {
        Quaterniondc q = body.getPose().orientation();
        return StrictMath.atan2(2 * q.z() * q.w(), 1 - 2 * q.z() * q.z());
    }

    @Override public double speed() {
        return handle.getAngularVelocity(scratch).z;
    }

    @Override public void endTick() {
        scene.postPhysicsTicks();
        scene.tick();
    }

    @Override public void close() {
        try {
            body.onRemoved();
        } finally {
            scene.dispose();
        }
    }
}
