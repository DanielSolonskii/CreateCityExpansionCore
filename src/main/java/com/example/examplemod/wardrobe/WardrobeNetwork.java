package com.example.examplemod.wardrobe;

import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.wardrobe.WardrobeClient;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

// Both wardrobe protocols are optional. A dedicated server neither advertises nor accepts them.
@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class WardrobeNetwork {
    public enum Action { INSPECT, SAVE }

    public record Request(Action action, int sequence, int outfit) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("wardrobe_request_v2"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buf, value) -> { buf.writeEnum(value.action); buf.writeVarInt(value.sequence); buf.writeByte(value.outfit); },
                buf -> new Request(buf.readEnum(Action.class), buf.readVarInt(), buf.readUnsignedByte()));
        @Override public Type<Request> type() { return TYPE; }
    }

    /** sequence is zero for unsolicited changes and nonzero for replies to a specific screen. */
    public record State(UUID character, int unlocked, int equipped, int minutes, int flowers, int sequence) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("wardrobe_state_v2"));
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeUUID(value.character);
                    buf.writeByte(value.unlocked);
                    buf.writeByte(value.equipped);
                    buf.writeVarInt(value.minutes);
                    buf.writeByte(value.flowers);
                    buf.writeVarInt(value.sequence);
                },
                buf -> new State(buf.readUUID(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readVarInt(), buf.readUnsignedByte(), buf.readVarInt()));
        @Override public Type<State> type() { return TYPE; }
    }

    // Keep v2 byte-for-byte compatible. Extended clients submit the entire draft in one request.
    public record StyleRequest(Request request, WardrobeStyle style) implements CustomPacketPayload {
        public static final Type<StyleRequest> TYPE = new Type<>(id("wardrobe_request_v3"));
        static final StreamCodec<RegistryFriendlyByteBuf, StyleRequest> CODEC = StreamCodec.of(
                (buf, value) -> { Request.CODEC.encode(buf, value.request); value.style.write(buf); },
                buf -> new StyleRequest(Request.CODEC.decode(buf), WardrobeStyle.read(buf)));
        @Override public Type<StyleRequest> type() { return TYPE; }
    }

    public record StyleState(State state, WardrobeStyle style) implements CustomPacketPayload {
        public static final Type<StyleState> TYPE = new Type<>(id("wardrobe_state_v3"));
        static final StreamCodec<RegistryFriendlyByteBuf, StyleState> CODEC = StreamCodec.of(
                (buf, value) -> { State.CODEC.encode(buf, value.state); value.style.write(buf); },
                buf -> new StyleState(State.CODEC.decode(buf), WardrobeStyle.read(buf)));
        @Override public Type<StyleState> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("wardrobe-2").optional();
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) WardrobeServer.handle(player, request);
        }));
        registrar.playToClient(State.TYPE, State.CODEC, (state, ctx) -> ctx.enqueueWork(() -> {
            if (CityPublicDirectory.currentConnection(ctx.connection())) WardrobeClient.receive(state);
        }));
        var extended = event.registrar("wardrobe-3").optional();
        extended.playToServer(StyleRequest.TYPE, StyleRequest.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) WardrobeServer.handle(player, packet.request, packet.style);
        }));
        extended.playToClient(StyleState.TYPE, StyleState.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (CityPublicDirectory.currentConnection(ctx.connection())) WardrobeClient.receive(packet.state, packet.style);
        }));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", path);
    }
}
