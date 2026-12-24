package com.example.examplemod.city;

import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.network.ReputationPayload;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.example.examplemod.city.ReputationScore.Axis.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class ReputationDelivery {
    private ReputationDelivery() {}
    private static final Map<CityPylonMenu,ReputationPayload> sent=new WeakHashMap<>();

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                // hasCity is populated only on the client. Resolve the server's pylon below.
                || !(player.containerMenu instanceof CityPylonMenu menu)
                || player.tickCount%40!=0 && sent.containsKey(menu)
                || !player.connection.hasChannel(ReputationPayload.TYPE)) return;
        var server=player.serverLevel().getServer();
        var city=CityManager.get(server.overworld()).getCityByPylon(menu.getDimensionId(),menu.getPylonPos());
        if (city==null) return;
        long now=System.currentTimeMillis();
        var wars=WarService.book(server);
        var score=ReputationData.get(server).score(wars,city.getId(),now);
        boolean privileged=player.createCommandSourceStack().hasPermission(2) || city.getOwner().equals(player.getUUID());
        var packet=snapshot(menu.containerId,score,now,wars.neutral(city.getId()),privileged);
        if (!packet.equals(sent.put(menu,packet))) PacketDistributor.sendToPlayer(player,packet);
    }

    static ReputationPayload snapshot(int container,ReputationScore score,long now,boolean neutral,boolean privileged) {
        double rate=ReputationRules.schedule().rate(now-score.peacefulSince)
                *(neutral?ReputationRules.NEUTRAL_BONUS.get():1);
        return new ReputationPayload(container,round(score.total()),ReputationEvents.status(score.total()),
                round(score.loss(PRODUCTION)),round(score.loss(AGGRESSION)),round(score.loss(DIPLOMACY)),
                score.paused?0:rate,score.paused,privileged,privileged?List.copyOf(score.history):List.of());
    }

    private static double round(double value) { return Math.round(value*100)/100d; }
}
