package com.example.examplemod.climate;

import com.example.examplemod.sound.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

final class ClimateStationAudio {
    private static final WeakHashMap<ClimateMachine, Hum> HUMS = new WeakHashMap<>();

    private static boolean running(ClimateMachine machine) {
        return machine.telemetry().assembled() && "RUNNING".equals(machine.telemetry().state());
    }

    static void update(ClimateMachine machine) {
        var client = Minecraft.getInstance();
        if (!running(machine) || client.player == null || client.level == null) return;
        Vec3 listener = client.gameRenderer.getMainCamera().getPosition();
        if (listener.distanceToSqr(Vec3.atCenterOf(machine.getBlockPos())) > 52 * 52) return;

        var sounds = client.getSoundManager();
        var hum = HUMS.get(machine);
        long now = client.level.getGameTime();
        if (hum == null || hum.isStopped() || (now - hum.started >= 20 && !sounds.isActive(hum))) {
            Vec3 center = Vec3.atCenterOf(machine.getBlockPos().relative(machine.facing().getOpposite(), 5).above(5));
            if (listener.distanceToSqr(center) <= 32 * 32) {
                var next = new Hum(machine, center, now);
                HUMS.put(machine, next);
                sounds.play(next);
            }
        }
        var tip = ClimateMastRenderer.dischargeStartingAt(machine);
        if (tip != null && listener.distanceToSqr(Vec3.atCenterOf(tip)) <= 32 * 32) {
            client.level.playLocalSound(tip.getX() + .5, tip.getY() + .95, tip.getZ() + .5,
                    ModSounds.CLIMATE_ARC.get(), SoundSource.BLOCKS, .44f, 1f, false);
        }
    }

    private static final class Hum extends AbstractTickableSoundInstance {
        private final WeakReference<ClimateMachine> owner;
        private final long started;

        Hum(ClimateMachine machine, Vec3 center, long started) {
            super(ModSounds.CLIMATE_HUM.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.owner = new WeakReference<>(machine);
            this.started = started;
            x = center.x;
            y = center.y;
            z = center.z;
            looping = true;
            volume = .007f;
            pitch = .88f;
        }

        @Override public void tick() {
            var client = Minecraft.getInstance();
            var machine = owner.get();
            if (machine == null || machine.isRemoved() || client.level == null || machine.getLevel() != client.level) {
                stop();
                return;
            }
            boolean audible = running(machine)
                    && client.gameRenderer.getMainCamera().getPosition().distanceToSqr(x,y,z) <= 32 * 32;
            float load = machine.intensity() / 8f;
            float target = audible ? .15f + .22f * load : 0f;
            volume = Mth.approach(volume, target, audible ? .007f : .012f);
            pitch = Mth.approach(pitch, audible ? .92f + .17f * load : .88f, .004f);
            if (volume == 0) stop();
        }
    }
}
