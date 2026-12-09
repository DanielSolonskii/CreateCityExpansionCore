package com.example.examplemod.projectboard;

import com.example.examplemod.network.CommunityStatePayload;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class BoardReminders {
    private static final long TEN_MINUTES=20*60*10;
    private static final WeakHashMap<ServerGamePacketListenerImpl,Long> next=new WeakHashMap<>();

    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var server=event.getServer();
        long tick=server.overworld().getGameTime();
        if(tick%1200!=0)return;
        CompoundTag notice=null;
        for(var player:server.getPlayerList().getPlayers()){
            long due=next.computeIfAbsent(player.connection,c->tick+Math.max(0,TEN_MINUTES-player.tickCount));
            if(tick<due)continue;
            if(notice==null){
                notice=new CompoundTag();
                var boards=BoardMapIndex.communityFeed(server,true);
                if(boards.isEmpty())return;
                var board=boards.getCompound(0);
                for(var raw:board.getList("Requests",Tag.TAG_COMPOUND)){
                    var request=(CompoundTag)raw;
                    if(request.getInt("Payable")<=0)continue;
                    notice.putString("BoardReminder",board.getString("Title"));
                    notice.putString("Item",request.getString("Item"));
                    notice.putInt("Payable",request.getInt("Payable"));
                    notice.putLong("Price",request.getLong("Price"));
                    break;
                }
                if(!notice.contains("BoardReminder"))return;
            }
            PacketDistributor.sendToPlayer(player,new CommunityStatePayload(notice));
            next.put(player.connection,Long.MAX_VALUE);
        }
    }
}
