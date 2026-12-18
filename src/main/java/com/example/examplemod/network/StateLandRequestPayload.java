package com.example.examplemod.network;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.StateLand;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** One dimension and one revision for the entire, atomic selection. */
public record StateLandRequestPayload(Action action, ResourceLocation dimension, UUID stateId,
                                      long revision, List<CityPlot> plots) implements CustomPacketPayload {
    public enum Action { VIEW, CLAIM, RELEASE }

    public static final Type<StateLandRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","state_land_request_v1"));

    public StateLandRequestPayload {
        Objects.requireNonNull(action);
        Objects.requireNonNull(dimension);
        plots = List.copyOf(plots);
        if (revision < 0 || (action == Action.VIEW ? stateId != null || !plots.isEmpty()
                : stateId == null || plots.isEmpty()) || plots.size() > StateLand.LIMIT
                || plots.stream().anyMatch(p -> !dimension.equals(p.dimension()) || !p.isValid()))
            throw new IllegalArgumentException("Invalid state land request");
    }

    public static StateLandRequestPayload view(ResourceLocation dimension) {
        return new StateLandRequestPayload(Action.VIEW, dimension, null, 0, List.of());
    }

    static List<CityPlot> readPlots(RegistryFriendlyByteBuf buf, ResourceLocation dimension) {
        int size = buf.readVarInt();
        if (size < 0 || size > StateLand.LIMIT) throw new IllegalArgumentException("Invalid plot count");
        var plots = new ArrayList<CityPlot>(size);
        for (int i = 0; i < size; i++) plots.add(new CityPlot(dimension,buf.readInt(),buf.readInt()));
        return plots;
    }

    static void writePlots(RegistryFriendlyByteBuf buf, List<CityPlot> plots) {
        buf.writeVarInt(plots.size());
        for (var plot : plots) buf.writeLong(plot.packedXZ());
    }

    public static final StreamCodec<RegistryFriendlyByteBuf,StateLandRequestPayload> STREAM_CODEC = StreamCodec.of(
            (buf,p) -> {
                buf.writeEnum(p.action);
                buf.writeResourceLocation(p.dimension);
                if (p.action != Action.VIEW) buf.writeUUID(p.stateId);
                buf.writeVarLong(p.revision);
                writePlots(buf,p.plots);
            }, buf -> {
                var action = buf.readEnum(Action.class);
                var dim = buf.readResourceLocation();
                return new StateLandRequestPayload(action, dim, action == Action.VIEW ? null : buf.readUUID(),
                        buf.readVarLong(),readPlots(buf,dim));
            });

    @Override public Type<StateLandRequestPayload> type() { return TYPE; }
}
