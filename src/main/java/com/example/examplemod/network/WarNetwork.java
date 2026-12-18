package com.example.examplemod.network;

import com.example.examplemod.city.*;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** No capture, coordinate, timer, shooter or score input is accepted from a player. */
@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class WarNetwork {
    private WarNetwork() {}
    public record Request(long token, ResourceLocation dimension, WarView.Action action, UUID war,
                          long revision, UUID opponent,long total,long available) implements CustomPacketPayload {
        public Request(long token,ResourceLocation dimension,WarView.Action action,UUID war,long revision,UUID opponent) {
            this(token,dimension,action,war,revision,opponent,-1,-1);
        }
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","war_request_v2"));
        private static UUID optional(RegistryFriendlyByteBuf b) { return b.readBoolean()?b.readUUID():null; }
        private static void optional(RegistryFriendlyByteBuf b,UUID id) {
            b.writeBoolean(id!=null);
            if (id!=null) b.writeUUID(id);
        }
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarLong(r.token);
            buf.writeResourceLocation(r.dimension);
            buf.writeEnum(r.action);
            optional(buf,r.war);
            buf.writeVarLong(r.revision);
            optional(buf,r.opponent);
            if (r.action==WarView.Action.SURRENDER) {
                buf.writeVarLong(r.total);
                buf.writeVarLong(r.available);
            }
        },buf->new Request(buf.readVarLong(),buf.readResourceLocation(),buf.readEnum(WarView.Action.class),
                optional(buf),buf.readVarLong(),optional(buf)).readQuote(buf));
        private Request readQuote(RegistryFriendlyByteBuf buf) {
            return action==WarView.Action.SURRENDER
                    ?new Request(token,dimension,action,war,revision,opponent,buf.readVarLong(),buf.readVarLong()):this;
        }
        @Override public Type<Request> type() { return TYPE; }
    }

    public record State(long token, boolean open, WarView view) implements CustomPacketPayload {
        static final Type<State> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","war_state_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarLong(r.token);
            buf.writeBoolean(r.open);
            buf.writeNbt(WarCodec.encode(r.view));
        },buf->new State(buf.readVarLong(),buf.readBoolean(),WarCodec.decode(buf.readNbt())));
        @Override public Type<State> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("1");
        registrar.playToServer(Request.TYPE,Request.CODEC,(p,c)->c.enqueueWork(()->{
            if (c.player() instanceof ServerPlayer player) WarService.handle(player,p);
        }));
        registrar.playToClient(State.TYPE,State.CODEC,(p,c)->c.enqueueWork(()->com.example.examplemod.client.WarClient.accept(p)));
    }
}
