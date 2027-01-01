package com.example.examplemod.city;

import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.network.ReputationPayload;
import java.util.*;
import java.util.function.Function;
import net.minecraft.core.UUIDUtil;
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
        boolean privileged=player.createCommandSourceStack().hasPermission(2) || city.isAdmin(player.getUUID());
        var packet=snapshot(menu.containerId,score,now,wars.neutral(city.getId()),privileged,
                id->PlayerNames.name(server,id));
        if (!packet.equals(sent.put(menu,packet))) PacketDistributor.sendToPlayer(player,packet);
    }

    static ReputationPayload snapshot(int container,ReputationScore score,long now,boolean neutral,boolean privileged,
                                      Function<UUID,String> names) {
        double rate=ReputationRules.schedule().rate(now-score.peacefulSince)
                *(neutral?ReputationRules.NEUTRAL_BONUS.get():1);
        return new ReputationPayload(container,round(score.total()),ReputationEvents.status(score.total()),
                round(score.loss(PRODUCTION)),round(score.loss(AGGRESSION)),round(score.loss(DIPLOMACY)),
                score.paused?0:rate,score.paused,privileged,privileged?history(score,20,names):List.of());
    }

    static List<String> history(ReputationScore score,int limit,Function<UUID,String> names) {
        return score.history.stream().limit(limit).map(line->displayEntry(line,names)).toList();
    }

    // Legacy events stored the login profile between the actor separator and the points delta.
    // Resolve only that field on read, so saved history and real nicknames survive name changes.
    private static String displayEntry(String line,Function<UUID,String> names) {
        int separator=line.lastIndexOf(" · ");
        int end=line.lastIndexOf(' ');
        if (separator<0 || end<separator+3) return line;
        String actor=line.substring(separator+3,end);
        if (!PlayerDisplayNames.placeholder(null,actor)) return line;
        UUID id=PlayerDisplayNames.joinAlias(actor) ? UUIDUtil.createOfflinePlayerUUID(actor)
                : PlayerDisplayNames.id(actor);
        String name=id==null ? PlayerDisplayNames.UNKNOWN
                : PlayerDisplayNames.orElse(id,names.apply(id),PlayerDisplayNames.UNKNOWN);
        return line.substring(0,separator+3)+name+line.substring(end);
    }

    private static double round(double value) { return Math.round(value*100)/100d; }
}
