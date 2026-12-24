package com.example.examplemod.city;

import com.example.examplemod.network.CampaignNetwork.*;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public final class CampaignService {
    private CampaignService() {}
    static boolean allowed(ServerPlayer player) {
        if (player instanceof FakePlayer) return false;
        var limits=player.getPersistentData();
        long second=Util.getMillis()/1000;
        if (limits.getLong("CampaignWindow")!=second) {
            limits.putLong("CampaignWindow",second); limits.putInt("CampaignRequests",0);
        }
        int count=limits.getInt("CampaignRequests");
        if (count>=5) return false;
        limits.putInt("CampaignRequests",count+1);
        return true;
    }
    public static void atlas(ServerPlayer player,AtlasRequest request) {
        var server=player.getServer();
        if(server==null || !allowed(player)) return;
        var frame=WarService.book(server).atlas(request.dimension(),request.filter(),request.index());
        PacketDistributor.sendToPlayer(player,new AtlasReply(request.token(),request.dimension(),frame));
    }
    public static void handle(ServerPlayer player,Order r) {
        var server=player.getServer();
        if (server==null || !allowed(player)) return;
        var book=WarService.book(server);
        long now=System.currentTimeMillis(),before=book.updates();
        var online=WarService.presence(server,book);
        var actor=player.getUUID();
        boolean viewing=r.command()==WarSettlement.Command.VIEW;
        String result=viewing?"view":r.inspect()!=null?"invalid":
                book.negotiate(r.command(),actor,r.war(),r.revision(),r.terms(),online,now);
        if (before!=book.updates()) WarService.announce(server,book,online,now);
        var raw=WarIntel.project(book.view(actor,player.level().dimension().location(),online,now,"view"));
        var battles=raw.battles().stream().filter(b->b.id().equals(r.war())).toList();
        var side=book.represented(actor,r.war());
        boolean current=java.util.Objects.equals(side,raw.own());
        var view=new WarView(raw.dimension(),side,current && raw.commander(),raw.sides(),battles,raw.landRevision(),
                raw.result(),now,List.of(),current?raw.debt():0);
        var campaign=r.inspect()==null?book.campaign(r.war()):null;
        if (r.inspect()==null && campaign==null && viewing) result="missing";
        var page=campaign==null?null:campaign.page(r.page(),id->{
            var match=server.getPlayerList().getPlayer(id);
            if (match!=null) return match.getGameProfile().getName();
            var cache=server.getProfileCache();
            return cache==null?"":cache.get(id).map(com.mojang.authlib.GameProfile::getName).orElse("");
        });
        var settlement=campaign==null?null:book.settlement(actor,r.war(),now);
        var changes=r.inspect()==null?List.<WarSettlement.Change>of():book.transfers(r.inspect());
        int pages=Math.max(1,Math.ceilDiv(changes.size(),WarCampaign.PAGE));
        int index=Math.clamp(r.page(),0,pages-1)*WarCampaign.PAGE;
        PacketDistributor.sendToPlayer(player,new Reply(r.token(),result,view,WarIntel.roster(page,raw.own()),settlement,
                changes.subList(index,Math.min(index+WarCampaign.PAGE,changes.size())),pages));
    }
}
