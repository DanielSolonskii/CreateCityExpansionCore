package com.example.examplemod.city;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.Direction;

public final class ReputationLiveScene {
    private ReputationLiveScene() {}

    public static void open(ServerPlayer player,java.util.List<String> log) {
        var world=player.serverLevel();
        var server=world.getServer();
        var manager=CityManager.get(server.overworld());
        var city=manager.getMemberCity(player.getUUID());
        var pylon=CreateCityExpansionCore.CITY_PYLON.get();
        if (city==null) {
            var pos=player.blockPosition().east(3);
            world.setBlockAndUpdate(pos,pylon.defaultBlockState());
            city=manager.createCity("Моржеград",player.getUUID(),world.dimension().location(),pos);
            var score=ReputationData.get(server).score(WarService.book(server),city.getId(),System.currentTimeMillis());
            score.charge(ReputationScore.Axis.PRODUCTION,112.65,false);
            score.charge(ReputationScore.Axis.AGGRESSION,75,true);
            score.charge(ReputationScore.Axis.DIPLOMACY,70,true);
            log.reversed().forEach(score::log);
        }
        var pos=city.getPylonPos();
        pylon.useWithoutItem(world.getBlockState(pos),world,pos,player,
                new BlockHitResult(pos.getCenter(),Direction.UP,pos,false));
    }
}
