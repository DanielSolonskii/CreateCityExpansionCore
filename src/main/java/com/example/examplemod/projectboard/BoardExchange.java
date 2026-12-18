package com.example.examplemod.projectboard;

import com.example.examplemod.client.screen.BoardExchangeScreen;
import com.example.examplemod.economy.EconomyManager;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class BoardExchange {
    private static final WeakHashMap<ServerPlayer,Long> next=new WeakHashMap<>();

    public record Query(UUID nonce,int tab,int page,int size,UUID site,UUID job) implements CustomPacketPayload {
        static final Type<Query> TYPE=new Type<>(ProjectBoards.ID.withPath("board_exchange"));
        static final StreamCodec<RegistryFriendlyByteBuf,Query> CODEC=StreamCodec.of((buf,q)->{
            buf.writeUUID(q.nonce);
            buf.writeVarInt(q.tab);
            buf.writeVarInt(q.page);
            buf.writeVarInt(q.size);
            buf.writeNullable(q.site,(b,id)->b.writeUUID(id));
            buf.writeNullable(q.job,(b,id)->b.writeUUID(id));
        },buf->new Query(buf.readUUID(),buf.readVarInt(),buf.readVarInt(),buf.readVarInt(),
                buf.readNullable(b->b.readUUID()),buf.readNullable(b->b.readUUID())));
        public Type<Query> type(){return TYPE;}
    }

    public record Reply(UUID nonce,CompoundTag data) implements CustomPacketPayload {
        static final Type<Reply> TYPE=new Type<>(ProjectBoards.ID.withPath("board_exchange_page"));
        static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=StreamCodec.of((buf,r)->{
            buf.writeUUID(r.nonce);
            buf.writeNbt(r.data);
        },buf->new Reply(buf.readUUID(),buf.readNbt()));
        public Type<Reply> type(){return TYPE;}
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event){
        var channel=event.registrar("board-exchange-1");
        channel.playToServer(Query.TYPE,Query.CODEC,(q,ctx)->ctx.enqueueWork(()->{
            if(!(ctx.player() instanceof ServerPlayer player))return;
            long now=Util.getMillis();
            if(now<next.getOrDefault(player,0L))return;
            next.put(player,now+100);
            var ledger=EconomyManager.get(player.serverLevel().getServer().overworld()).projects().boards();
            PacketDistributor.sendToPlayer(player,new Reply(q.nonce(),ledger.exchange(player,q)));
        }));
        channel.playToClient(Reply.TYPE,Reply.CODEC,(r,ctx)->ctx.enqueueWork(()->BoardExchangeScreen.receive(r)));
    }
}
