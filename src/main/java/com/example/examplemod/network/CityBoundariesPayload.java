package com.example.examplemod.network;

import com.example.examplemod.city.CityPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Nearby public boundaries plus the viewer's own building flag. No roster or account data. */
public record CityBoundariesPayload(ResourceLocation dimension, BlockPos anchor, List<CityView> cities)
        implements CustomPacketPayload {
    public static final int MAX_CITIES = 32, MAX_PLOTS = 4096;
    public static final int OFFICE_RANGE = 32;

    /** Only an already loaded, nearby, physically present desk can have a position. */
    public record EstateInfo(String cityName, int level, BlockPos office) {
        public EstateInfo {
            if (level < 1 || level > 4) throw new IllegalArgumentException("Invalid estate level");
            if (office != null) office = office.immutable();
        }
    }

    public record CityView(UUID id, String name, int colour, boolean canBuild, Set<CityPlot> plots, EstateInfo estate) {
        public CityView { plots = Set.copyOf(plots); }
        public CityView(UUID id, String name, int colour, boolean canBuild, Set<CityPlot> plots) {
            this(id, name, colour, canBuild, plots, null);
        }
    }

    public CityBoundariesPayload {
        anchor = anchor.immutable();
        cities = List.copyOf(cities);
        for (var city : cities) {
            if (city.estate() == null || city.estate().office() == null) continue;
            var office = city.estate().office();
            if (office.distSqr(anchor) > OFFICE_RANGE * OFFICE_RANGE || !city.plots().contains(CityPlot.at(dimension, office)))
                throw new IllegalArgumentException("Invalid local office position");
        }
    }

    public static final Type<CityBoundariesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            "createcityexpansioncore", "city_boundaries_v2"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CityBoundariesPayload> STREAM_CODEC = StreamCodec.of((b, p) -> {
        b.writeResourceLocation(p.dimension);
        b.writeBlockPos(p.anchor);
        b.writeVarInt(p.cities.size());
        for (var city : p.cities) {
            b.writeUUID(city.id);
            b.writeUtf(city.name, 128);
            b.writeInt(city.colour);
            b.writeBoolean(city.canBuild);
            b.writeVarInt(city.plots.size());
            for (var plot : city.plots) {
                b.writeVarInt(plot.plotX());
                b.writeVarInt(plot.plotZ());
            }
            b.writeBoolean(city.estate != null);
            if (city.estate != null) {
                b.writeUtf(city.estate.cityName, 128);
                b.writeVarInt(city.estate.level);
                b.writeBoolean(city.estate.office != null);
                if (city.estate.office != null) b.writeBlockPos(city.estate.office);
            }
        }
    }, b -> {
        var dim = b.readResourceLocation();
        var anchor = b.readBlockPos();
        int count = b.readVarInt();
        if (count < 0 || count > MAX_CITIES) throw new IllegalArgumentException("Boundary city budget");
        List<CityView> cities = new ArrayList<>();
        int total = 0;
        for (int i = 0; i < count; i++) {
            UUID id = b.readUUID();
            String name = b.readUtf(128);
            int colour = b.readInt();
            boolean access = b.readBoolean();
            int n = b.readVarInt();
            if (n < 0 || n > MAX_PLOTS - total) throw new IllegalArgumentException("Boundary plot budget");
            total += n;
            Set<CityPlot> plots = new HashSet<>();
            for (int j = 0; j < n; j++) {
                var plot = new CityPlot(dim, b.readVarInt(), b.readVarInt());
                if (!plot.isValid()) throw new IllegalArgumentException("Invalid boundary plot");
                plots.add(plot);
            }
            var estate = b.readBoolean() ? new EstateInfo(b.readUtf(128), b.readVarInt(),
                    b.readBoolean() ? b.readBlockPos() : null) : null;
            cities.add(new CityView(id, name, colour, access, plots, estate));
        }
        return new CityBoundariesPayload(dim, anchor, cities);
    });

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
