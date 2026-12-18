package com.example.examplemod.city;

import com.example.examplemod.network.StateLandRequestPayload;
import net.minecraft.Util;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Snapshot requests are map-driven, never sent on movement or a world tick. */
public final class StateLandService {
    private StateLandService() {}

    public static void handle(ServerPlayer player, StateLandRequestPayload request) {
        var budget = player.getPersistentData();
        long second = Util.getMillis()/1000;
        if (budget.getLong("CCECBorderSecond") != second) {
            budget.putLong("CCECBorderSecond",second);
            budget.putInt("CCECBorderRequests",0);
        }
        int sent = budget.getInt("CCECBorderRequests");
        if (sent >= 4) {
            PacketDistributor.sendToPlayer(player,StateLand.unavailable(request.dimension(),"busy"));
            return;
        }
        budget.putInt("CCECBorderRequests",sent+1);
        var server = player.serverLevel().getServer();
        for (var level : server.getAllLevels()) {
            if (!level.dimension().location().equals(request.dimension())) continue;
            var land = CityManager.get(server.overworld()).stateLand();
            PacketDistributor.sendToPlayer(player,land.request(player.getUUID(),request,
                    plot -> CityRelocation.allowedPlot(player,level,plot)));
            return;
        }
        PacketDistributor.sendToPlayer(player,StateLand.unavailable(request.dimension(),"invalid"));
    }
}
