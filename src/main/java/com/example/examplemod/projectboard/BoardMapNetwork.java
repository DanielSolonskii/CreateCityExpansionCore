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
    private static final Map<ServerPlayer,Long> nextWrite=new WeakHashMap<>();
    public record Edit(UUID nonce,UUID view,UUID world,net.minecraft.core.BlockPos pos,BoardPlan plan) implements CustomPacketPayload {
        static final Type<Edit> TYPE=new Type<>(ProjectBoards.ID.withPath("board_plan_edit"));
        static final StreamCodec<RegistryFriendlyByteBuf,Edit> CODEC=StreamCodec.of((b,e)->{
            b.writeUUID(e.nonce);b.writeUUID(e.view);b.writeUUID(e.world);b.writeBlockPos(e.pos);BoardPlan.write(b,e.plan);
        },b->new Edit(b.readUUID(),b.readUUID(),b.readUUID(),b.readBlockPos(),BoardPlan.read(b)));
        @Override public Type<Edit> type(){return TYPE;}
    }
    public record Result(UUID nonce,String status) implements CustomPacketPayload {
        static final Type<Result> TYPE=new Type<>(ProjectBoards.ID.withPath("board_plan_result"));
        static final StreamCodec<RegistryFriendlyByteBuf,Result> CODEC=StreamCodec.of((b,r)->{
            b.writeUUID(r.nonce);b.writeUtf(r.status,24);
        },b->new Result(b.readUUID(),b.readUtf(24)));
        @Override public Type<Result> type(){return TYPE;}
    }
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
            for(var pin:p.rows){
                b.writeBlockPos(pin.pos());b.writeUtf(pin.title(),48);b.writeBoolean(pin.accepting());
                b.writeEnum(pin.scope());b.writeUtf(pin.city(),128);b.writeUtf(pin.stage(),48);
                b.writeVarInt(pin.finished());b.writeBoolean(pin.completed());b.writeVarInt(pin.openings());
                b.writeEnum(pin.facility());
                b.writeNullable(pin.author(),(buf,id)->buf.writeUUID(id));
                b.writeVarInt(pin.progress());
                b.writeBoolean(pin.plan()!=null);
                if(pin.plan()!=null)BoardPlan.write(b,pin.plan());
            }
        },b->{
            var nonce=b.readUUID();long rev=b.readLong();boolean replace=b.readBoolean(),more=b.readBoolean();
            int size=b.readVarInt();if(size<0 || size>PAGE_SIZE)throw new IllegalArgumentException("Board map page size");
            var rows=new ArrayList<BoardMapIndex.Pin>(size);
            for(int i=0;i<size;i++)rows.add(new BoardMapIndex.Pin(b.readBlockPos(),b.readUtf(48),b.readBoolean(),
                    b.readEnum(BoardScope.class),b.readUtf(128),b.readUtf(48),b.readVarInt(),b.readBoolean(),b.readVarInt(),b.readEnum(BoardFacility.class),
                    b.readNullable(buf->buf.readUUID()),b.readVarInt(),b.readBoolean()?BoardPlan.read(b):null));
            return new Page(nonce,rev,replace,more,rows);
        });
        @Override public Type<Page> type(){return TYPE;}
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event){
        var channel=event.registrar("board-map-6").optional();
        channel.playToServer(Edit.TYPE,Edit.CODEC,(e,ctx)->ctx.enqueueWork(()->{
            if(!(ctx.player() instanceof ServerPlayer player))return;
            long now=Util.getMillis();
            if(now<nextWrite.getOrDefault(player,0L))return;
            nextWrite.put(player,now+250);
            var view=CityPublicAtlas.view(player,e.view());
            var level=player.serverLevel();
            String status=view!=null && view.worldId().equals(e.world()) && view.dimension().equals(level.dimension().location())
                    && !player.isSpectator() ? BoardMapIndex.get(level).edit(player,e.pos(),e.plan()) : "permission";
            PacketDistributor.sendToPlayer(player,new Result(e.nonce(),status));
        }));
        channel.playToClient(Result.TYPE,Result.CODEC,(r,ctx)->ctx.enqueueWork(()->{
            if(CityPublicDirectory.currentConnection(ctx.connection()))BoardMapOverlay.receive(r);
        }));
        channel.playToServer(Query.TYPE,Query.CODEC,(q,ctx)->ctx.enqueueWork(()->{
            if(!(ctx.player() instanceof ServerPlayer player))return;
            long now=Util.getMillis();
            if(now<nextRead.getOrDefault(player,0L))return;
            nextRead.put(player,now+100);
            var view=CityPublicAtlas.view(player,q.view());
            var level=view==null || !view.worldId().equals(q.world()) ? null :
                    player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,view.dimension()));
            var page=level==null?new Page(q.nonce(),-1,true,false,List.of()):BoardMapIndex.get(level).page(q);
            PacketDistributor.sendToPlayer(player,new Page(page.nonce(),page.revision(),page.replace(),page.more(),
                    page.rows().stream().map(p->p.forViewer(player.getUUID())).toList()));
        }));
        channel.playToClient(Page.TYPE,Page.CODEC,(p,ctx)->ctx.enqueueWork(()->{
            if(CityPublicDirectory.currentConnection(ctx.connection()))BoardMapOverlay.receive(p);
        }));
    }
}
