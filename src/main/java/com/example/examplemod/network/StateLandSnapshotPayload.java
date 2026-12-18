package com.example.examplemod.network;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.StateLand;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Public borders only. The city outline budget leaves room for 256 × 300 state cells in one packet. */
public record StateLandSnapshotPayload(ResourceLocation dimension, long revision, UUID ownState,
                                       boolean canEdit, int limit, List<Entry> states, String result, List<CityArea> cities)
        implements CustomPacketPayload {
    public static final int MAX_CITY_AREAS = 1024, MAX_CITY_CELLS = 30_000;
    public static final Type<StateLandSnapshotPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","state_land_snapshot_v2"));

    public StateLandSnapshotPayload(ResourceLocation dimension, long revision, UUID ownState,
                                    boolean canEdit, int limit, List<Entry> states, String result) {
        this(dimension,revision,ownState,canEdit,limit,states,result,List.of());
    }

    /** A remote estate's home city may have no city plots in this dimension. */
    public record CityArea(UUID cityId, UUID stateId, List<CityPlot> plots) {
        public CityArea {
            plots = List.copyOf(plots);
            if (cityId == null || plots.size()>StateLand.LIMIT) throw new IllegalArgumentException("Invalid city area");
        }
    }

    public record Entry(UUID id, String name, int color, int total, List<CityPlot> plots) {
        public Entry {
            plots = List.copyOf(plots);
            if (total < plots.size() || total > StateLand.LIMIT || name.length() > 48 || color < 0 || color > 0xffffff)
                throw new IllegalArgumentException("Invalid state land entry");
        }
    }

    public StateLandSnapshotPayload {
        states = List.copyOf(states);
        cities = List.copyOf(cities);
        if (cities.size()>MAX_CITY_AREAS || cities.stream().mapToInt(c->c.plots.size()).sum()>MAX_CITY_CELLS)
            throw new IllegalArgumentException("City outline budget exceeded");
        for (var area : cities) for (var plot : area.plots)
            if (!plot.isValid() || !plot.dimension().equals(dimension))
                throw new IllegalArgumentException("Invalid city coordinates");
        if (revision < 0 || limit != StateLand.LIMIT || states.size() > AllianceBook.MAX_ALLIANCES
                || canEdit && ownState == null) throw new IllegalArgumentException("Invalid state land snapshot");
        for (var state : states) for (var plot : state.plots)
            if (!plot.isValid() || !plot.dimension().equals(dimension))
                throw new IllegalArgumentException("Invalid state land coordinates");
    }

    public static final StreamCodec<RegistryFriendlyByteBuf,StateLandSnapshotPayload> STREAM_CODEC = StreamCodec.of(
            (buf,p) -> {
                buf.writeResourceLocation(p.dimension);
                buf.writeVarLong(p.revision);
                buf.writeBoolean(p.ownState != null);
                if (p.ownState != null) buf.writeUUID(p.ownState);
                buf.writeBoolean(p.canEdit);
                buf.writeVarInt(p.limit);
                buf.writeVarInt(p.states.size());
                for (var row : p.states) {
                    buf.writeUUID(row.id);
                    buf.writeUtf(row.name,48);
                    buf.writeInt(row.color);
                    buf.writeVarInt(row.total);
                    StateLandRequestPayload.writePlots(buf,row.plots);
                }
                buf.writeUtf(p.result,32);
                buf.writeVarInt(p.cities.size());
                for (var area : p.cities) {
                    buf.writeUUID(area.cityId);
                    buf.writeBoolean(area.stateId!=null);
                    if (area.stateId!=null) buf.writeUUID(area.stateId);
                    StateLandRequestPayload.writePlots(buf,area.plots);
                }
            }, buf -> {
                var dim = buf.readResourceLocation();
                long revision = buf.readVarLong();
                var own = buf.readBoolean() ? buf.readUUID() : null;
                boolean canEdit = buf.readBoolean();
                int limit = buf.readVarInt(), count = buf.readVarInt();
                if (count < 0 || count > AllianceBook.MAX_ALLIANCES)
                    throw new IllegalArgumentException("Invalid state count");
                var entries = new ArrayList<Entry>(count);
                for (int i=0; i<count; i++) entries.add(new Entry(buf.readUUID(),buf.readUtf(48),buf.readInt(),
                        buf.readVarInt(),StateLandRequestPayload.readPlots(buf,dim)));
                String result=buf.readUtf(32);
                int cityCount=buf.readVarInt(), remaining=MAX_CITY_CELLS;
                if (cityCount<0 || cityCount>MAX_CITY_AREAS) throw new IllegalArgumentException("Invalid city count");
                var areas=new ArrayList<CityArea>(cityCount);
                for (int i=0;i<cityCount;i++) {
                    var area=new CityArea(buf.readUUID(),buf.readBoolean()?buf.readUUID():null,
                            StateLandRequestPayload.readPlots(buf,dim));
                    remaining-=area.plots.size();
                    if (remaining<0) throw new IllegalArgumentException("City outline budget exceeded");
                    areas.add(area);
                }
                return new StateLandSnapshotPayload(dim,revision,own,canEdit,limit,entries,result,areas);
            });

    @Override public Type<StateLandSnapshotPayload> type() { return TYPE; }
}
