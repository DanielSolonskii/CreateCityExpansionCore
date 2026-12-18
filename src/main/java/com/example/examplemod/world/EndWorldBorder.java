package com.example.examplemod.world;

import net.minecraft.network.protocol.game.ClientboundSetBorderCenterPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class EndWorldBorder {
    // Vanilla copies Overworld border changes to the End, whose island and arrival are fixed.
    static boolean center(WorldBorder border) {
        if (border.getCenterX() == 0 && border.getCenterZ() == 0) return false;
        border.setCenter(0, 0);
        return true;
    }

    @SubscribeEvent
    public static void beforeTick(LevelTickEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel end && end.dimension() == Level.END
                && center(end.getWorldBorder())) {
            end.players().forEach(EndWorldBorder::sendCenter);
        }
    }

    // PlayerList.sendLevelInfo always initializes the client with the Overworld border.
    private static void sendCenter(ServerPlayer player) {
        player.connection.send(new ClientboundSetBorderCenterPacket(player.level().getWorldBorder()));
    }

    private static void onArrival(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.level().dimension() == Level.END) {
            if (center(player.level().getWorldBorder())) {
                player.serverLevel().players().forEach(EndWorldBorder::sendCenter);
            } else {
                sendCenter(player);
            }
        }
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) { onArrival(event); }
    @SubscribeEvent public static void change(PlayerEvent.PlayerChangedDimensionEvent event) { onArrival(event); }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event) { onArrival(event); }
}
