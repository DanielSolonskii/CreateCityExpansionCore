package com.example.examplemod.diplomacy;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import com.example.examplemod.diplomacy.TreatyBook.*;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class DiplomacyNetwork {
    private DiplomacyNetwork() {}
    public record Request(UUID token, Command command) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(
                "createcityexpansioncore","diplomacy_request_v1"));
        private static UUID optional(RegistryFriendlyByteBuf b) { return b.readBoolean()?b.readUUID():null; }
        private static void optional(RegistryFriendlyByteBuf b,UUID id) {
            b.writeBoolean(id!=null);
            if (id!=null) b.writeUUID(id);
        }
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,p)->{
            Command c=p.command;
            b.writeUUID(p.token);
            b.writeEnum(c.action());
            optional(b,c.id());
            b.writeVarLong(c.revision());
            optional(b,c.other());
            b.writeBoolean(c.kind()!=null);
            if (c.kind()!=null) b.writeEnum(c.kind());
            optional(b,c.estate());
            b.writeVarInt(c.days());
            b.writeVarLong(c.fee());
            b.writeUtf(c.note(),160);
        },b->new Request(b.readUUID(),new Command(b.readEnum(Action.class),optional(b),b.readVarLong(),
                optional(b),b.readBoolean()?b.readEnum(Kind.class):null,optional(b),b.readVarInt(),b.readVarLong(),b.readUtf(160))));
        @Override public Type<Request> type() { return TYPE; }
    }

    public record State(CompoundTag data) implements CustomPacketPayload {
        static final Type<State> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(
                "createcityexpansioncore","diplomacy_state_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of(
                (b,p)->b.writeNbt(p.data), b->new State(b.readNbt()));
        @Override public Type<State> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("1");
        registrar.playToServer(Request.TYPE,Request.CODEC,(p,c)->c.enqueueWork(()->{
            if (c.player() instanceof ServerPlayer player) DiplomacyService.handle(player,p);
        }));
        registrar.playToClient(State.TYPE,State.CODEC,(p,c)->c.enqueueWork(()->DiplomacyClient.accept(p.data())));
    }
}
