package com.example.examplemod.projectboard;

import java.util.*;
import com.example.examplemod.city.CityPublicAtlas;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.screen.BoardMapOverlay;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class BoardMapNetwork {
    static final int PAGE_SIZE=256;
    private static final Map<ServerPlayer,Long> nextRead=new WeakHashMap<>();
    public record Query(UUID nonce,UUID view,UUID world,long revision,Long after) implements CustomPacketPayload {
        public static final Type<Query> TYPE=new Type<>(ProjectBoards.ID.withPath("board_map_query"));
        static final StreamCodec<RegistryFriendlyByteBuf,Query> CODEC=StreamCodec.of((b,q)->{
            b.writeUUID(q.nonce);b.writeUUID(q.view);b.writeUUID(q.world);b.writeLong(q.revision);
            b.writeNullable(q.after,(buf,n)->buf.writeLong(n));
        },b->new Query(b.readUUID(),b.readUUID(),b.readUUID(),b.readLong(),b.readNullable(buf->buf.readLong())));
        @Override public Type<Query> type(){return TYPE;}
    }
    public record Page(UUID nonce,long revision,boolean replace,boolean more,List<BoardMapIndex.Pin> rows) implements CustomPacketPayload {
        static final Type<Page> TYPE=new Type<>(ProjectBoards.ID.withPath("board_map_page"));
        static final StreamCodec<RegistryFriendlyByteBuf,Page> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.nonce);b.writeLong(p.revision);b.writeBoolean(p.replace);b.writeBoolean(p.more);
            b.writeVarInt(p.rows.size());
            for(var pin:p.rows){b.writeBlockPos(pin.pos());b.writeUtf(pin.title(),48);b.writeBoolean(pin.accepting());}
        },b->{
            var nonce=b.readUUID();long rev=b.readLong();boolean replace=b.readBoolean(),more=b.readBoolean();
            int size=b.readVarInt();if(size<0 || size>PAGE_SIZE)throw new IllegalArgumentException("Board map page size");
            var rows=new ArrayList<BoardMapIndex.Pin>(size);
            for(int i=0;i<size;i++)rows.add(new BoardMapIndex.Pin(b.readBlockPos(),b.readUtf(48),b.readBoolean()));
            return new Page(nonce,rev,replace,more,rows);
        });
        @Override public Type<Page> type(){return TYPE;}
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event){
        var channel=event.registrar("board-map-1").optional();
        channel.playToServer(Query.TYPE,Query.CODEC,(q,ctx)->ctx.enqueueWork(()->{
            if(!(ctx.player() instanceof ServerPlayer player))return;
            long now=Util.getMillis();
            if(now<nextRead.getOrDefault(player,0L))return;
            nextRead.put(player,now+100);
            var view=CityPublicAtlas.view(player,q.view());
            var level=view==null || !view.worldId().equals(q.world()) ? null :
                    player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,view.dimension()));
            var page=level==null?new Page(q.nonce(),-1,true,false,List.of()):BoardMapIndex.get(level).page(q);
            PacketDistributor.sendToPlayer(player,page);
        }));
        channel.playToClient(Page.TYPE,Page.CODEC,(p,ctx)->ctx.enqueueWork(()->{
            if(CityPublicDirectory.currentConnection(ctx.connection()))BoardMapOverlay.receive(p);
        }));
    }
}
