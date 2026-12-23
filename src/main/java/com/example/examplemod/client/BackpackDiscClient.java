package com.example.examplemod.client;

import com.example.examplemod.compat.BackpackDiscPlayback.Sound;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.HashMap;
import java.util.Map;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class BackpackDiscClient {
    private static final Map<Integer, SoundInstance> active = new HashMap<>();

    public static void accept(Sound message) {
        var mc = Minecraft.getInstance();
        var previous = active.remove(message.entity());
        if (previous != null) mc.getSoundManager().stop(previous);
        if (message.source().isEmpty() || mc.level == null || !ModList.get().isLoaded("customdiscs")) return;
        if (!(mc.level.getEntity(message.entity()) instanceof Player owner)) return;
        try {
            // CustomDiscs handles spatial audio, player movement, cache and download preferences.
            var factory = Class.forName("com.motvard.customdiscs.client.audio.CustomDiscSoundInstance")
                    .getMethod("forStorage", Vec3.class, int.class, String.class, String.class, String.class);
            var sound = (SoundInstance) factory.invoke(null, owner.position(), owner.getId(),
                    message.source(), message.stamp(), message.title());
            mc.getSoundManager().play(sound);
            active.put(owner.getId(), sound);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            LogUtils.getLogger().warn("Cannot play backpack disc with this version of CustomDiscs", e);
        }
    }

    @SubscribeEvent public static void cleanup(ClientTickEvent.Post event) {
        if (active.isEmpty()) return;
        var mc = Minecraft.getInstance();
        active.entrySet().removeIf(entry -> {
            if (mc.level == null || mc.level.getEntity(entry.getKey()) == null) {
                mc.getSoundManager().stop(entry.getValue());
                return true;
            }
            return !mc.getSoundManager().isActive(entry.getValue());
        });
    }
}
