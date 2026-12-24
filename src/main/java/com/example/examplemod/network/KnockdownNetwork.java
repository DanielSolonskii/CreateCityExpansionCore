package com.example.examplemod.network;

import com.example.examplemod.city.KnockdownRules.Action;
import com.example.examplemod.city.KnockdownService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="createcityexpansioncore", bus=EventBusSubscriber.Bus.MOD)
public final class KnockdownNetwork {
    private KnockdownNetwork() {}

    public record Input(int target, Action action) implements CustomPacketPayload {
        static final Type<Input> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","knock_input"));
        static final StreamCodec<RegistryFriendlyByteBuf,Input> CODEC = StreamCodec.of(
                (b,p) -> { b.writeVarInt(p.target); b.writeEnum(p.action); },
                b -> new Input(b.readVarInt(), b.readEnum(Action.class)));
        public Type<Input> type() { return TYPE; }
    }

    // Zero remaining clears a marker. Only the actor sees the progress of a finishing move.
    public record View(int target, int remaining, boolean ally, Action action, int elapsed, boolean calling)
            implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","knock_view"));
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC = StreamCodec.of(
                (b,p) -> {
                    b.writeVarInt(p.target); b.writeVarInt(p.remaining); b.writeBoolean(p.ally);
                    b.writeEnum(p.action); b.writeVarInt(p.elapsed); b.writeBoolean(p.calling);
                }, b -> new View(b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readEnum(Action.class),
                                b.readVarInt(), b.readBoolean()));
        public Type<View> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Input.TYPE, Input.CODEC, (p,c) -> c.enqueueWork(() -> {
            if (c.player() instanceof ServerPlayer player) KnockdownService.handle(player,p);
        }));
        registrar.playToClient(View.TYPE, View.CODEC, (p,c) -> c.enqueueWork(() ->
                com.example.examplemod.client.KnockdownClient.accept(p)));
    }
}
