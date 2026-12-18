package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import java.util.*;

public record CityDirectoryPayload(UUID token, BlockPos anchor, ResourceLocation dimension, int offset, int total,
                                   List<ResourceLocation> dimensions, List<CityPublicProfile> cities, UUID viewId,
                                   UUID requestId, UUID worldId, UUID memberCityId,
                                   List<CityPublicProfile> remoteOwners) implements CustomPacketPayload {
    // At most 1024 * (192 UTF-8 bytes + 200 plot bytes + 32 bytes of metadata) plus 32 city identities.
    public static final int MAX_ESTATES_PER_PAGE = 1024;
    public static final Type<CityDirectoryPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "city_directory_v2"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CityDirectoryPayload> STREAM_CODEC = StreamCodec.of(CityDirectoryPayload::encode, CityDirectoryPayload::decode);
    public CityDirectoryPayload(UUID token, BlockPos anchor, ResourceLocation dimension, int offset, int total,
                                List<ResourceLocation> dimensions, List<CityPublicProfile> cities, UUID viewId,
                                UUID requestId, UUID worldId, UUID memberCityId) {
        this(token, anchor, dimension, offset, total, dimensions, cities, viewId, requestId, worldId, memberCityId, List.of());
    }
    public CityDirectoryPayload(UUID token, BlockPos anchor, ResourceLocation dimension, int offset, int total,
                                List<ResourceLocation> dimensions, List<CityPublicProfile> cities) {
        this(token, anchor, dimension, offset, total, dimensions, cities, RequestCityDirectoryPayload.NEW,
                RequestCityDirectoryPayload.NEW, RequestCityDirectoryPayload.NEW, RequestCityDirectoryPayload.NEW);
    }
    public CityDirectoryPayload {
        dimensions = List.copyOf(dimensions);
        cities = List.copyOf(cities);
        remoteOwners = List.copyOf(remoteOwners);
        long count = (long)cities.size() + remoteOwners.size();
        if (offset < 0 || total < offset || offset + count > total || count > CityDirectoryPager.PAGE_SIZE || dimensions.size() > 256)
            throw new IllegalArgumentException("Invalid directory page");
        if (cities.stream().anyMatch(c -> !c.dimension().equals(dimension))) throw new IllegalArgumentException("Mixed directory dimensions");
        if (remoteOwners.stream().anyMatch(c -> c.dimension().equals(dimension) || c.estates().isEmpty()))
            throw new IllegalArgumentException("Invalid remote owner");
        Set<UUID> identities = new HashSet<>();
        Set<UUID> estates = new HashSet<>();
        for (var group : List.of(cities, remoteOwners)) for (var city : group) {
            if (!identities.add(city.id())) throw new IllegalArgumentException("Repeated city");
            for (var estate : city.estates()) {
                if (!dimension.equals(estate.dimension()) || !estates.add(estate.id()) || estates.size() > MAX_ESTATES_PER_PAGE)
                    throw new IllegalArgumentException("Invalid estate page");
            }
        }
    }

    /** A remote pylon is only an owner for this map. It must not enter the local pylon list. */
    public int entryCount() { return cities.size() + remoteOwners.size(); }
    private static void encode(RegistryFriendlyByteBuf b, CityDirectoryPayload p) {
        b.writeUUID(p.viewId); b.writeUUID(p.requestId); b.writeUUID(p.worldId); b.writeUUID(p.memberCityId);
        b.writeUUID(p.token); BlockPos.STREAM_CODEC.encode(b, p.anchor); b.writeResourceLocation(p.dimension);
        b.writeVarInt(p.offset); b.writeVarInt(p.total); b.writeVarInt(p.dimensions.size());
        for (var dim : p.dimensions) b.writeResourceLocation(dim);
        b.writeVarInt(p.cities.size());
        b.writeVarInt(p.remoteOwners.size());
        for (var group : List.of(p.cities, p.remoteOwners)) for (var c : group) {
            b.writeUUID(c.id()); b.writeUtf(c.name(), 128); b.writeResourceLocation(c.dimension()); BlockPos.STREAM_CODEC.encode(b, c.pos());
            b.writeInt(c.colour()); b.writeVarInt(c.residents()); b.writeVarInt(c.plots()); b.writeBoolean(c.own()); b.writeBoolean(c.editable());
            b.writeVarLong(c.revision()); b.writeUtf(c.identity().description(), CityIdentity.MAX_DESCRIPTION); b.writeUtf(c.identity().pixels(), CityIdentity.PIXELS);
            b.writeByte(c.estates().size());
            for (var estate : c.estates()) {
                b.writeUUID(estate.id());
                b.writeUtf(estate.name(), 96);
                b.writeBlockPos(estate.office());
                b.writeByte(estate.level());
                b.writeByte(estate.plots().size());
                // A connected 100-cell holding spans at most 99 steps from its office on either axis.
                var origin = CityPlot.at(p.dimension, estate.office());
                for (var plot : estate.plots().stream().sorted().toList()) {
                    b.writeByte(plot.plotX() - origin.plotX());
                    b.writeByte(plot.plotZ() - origin.plotZ());
                }
            }
        }
    }
    private static CityDirectoryPayload decode(RegistryFriendlyByteBuf b) {
        UUID viewId = b.readUUID(), requestId = b.readUUID(), worldId = b.readUUID(), memberCityId = b.readUUID();
        UUID token = b.readUUID(); BlockPos anchor = BlockPos.STREAM_CODEC.decode(b); var dimension = b.readResourceLocation();
        int offset = b.readVarInt(), total = b.readVarInt(), count = b.readVarInt();
        if (offset < 0 || total < 0 || offset > total || count < 0 || count > 256) throw new IllegalArgumentException("Invalid directory header");
        List<ResourceLocation> dimensions = new ArrayList<>(); for (int i = 0; i < count; i++) dimensions.add(b.readResourceLocation());
        count = b.readVarInt();
        int remote = b.readVarInt();
        if (count < 0 || remote < 0 || (long)count + remote > CityDirectoryPager.PAGE_SIZE || (long)offset + count + remote > total)
            throw new IllegalArgumentException("Invalid directory page");
        List<CityPublicProfile> cities = new ArrayList<>();
        List<CityPublicProfile> owners = new ArrayList<>();
        int remaining = MAX_ESTATES_PER_PAGE;
        for (int i = 0; i < count + remote; i++) {
            var city = readProfile(b, dimension, remaining);
            remaining -= city.estates().size();
            (i < count ? cities : owners).add(city);
        }
        return new CityDirectoryPayload(token, anchor, dimension, offset, total, dimensions, cities, viewId, requestId, worldId, memberCityId, owners);
    }

    private static CityPublicProfile readProfile(RegistryFriendlyByteBuf b, ResourceLocation dimension, int remaining) {
        UUID city = b.readUUID();
        String name = b.readUtf(128);
        var home = b.readResourceLocation();
        var pos = b.readBlockPos();
        int colour = b.readInt(), residents = b.readVarInt(), plots = b.readVarInt();
        boolean own = b.readBoolean(), editable = b.readBoolean();
        long revision = b.readVarLong();
        var identity = new CityIdentity(b.readUtf(CityIdentity.MAX_DESCRIPTION), b.readUtf(CityIdentity.PIXELS));
        int count = b.readUnsignedByte();
        if (count > 100 || count > remaining) throw new IllegalArgumentException("Too many estates");
        List<EstatePublicProfile> estates = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID id = b.readUUID();
            String title = b.readUtf(96);
            var office = b.readBlockPos();
            int level = b.readUnsignedByte(), cells = b.readUnsignedByte();
            if (cells == 0 || cells > 100) throw new IllegalArgumentException("Invalid estate size");
            var origin = CityPlot.at(dimension, office);
            Set<CityPlot> area = new HashSet<>();
            for (int j = 0; j < cells; j++) {
                if (!area.add(origin.offset(b.readByte(), b.readByte())))
                    throw new IllegalArgumentException("Duplicate estate plot");
            }
            estates.add(new EstatePublicProfile(id, city, title, dimension, office, level, area));
        }
        return new CityPublicProfile(city, name, home, pos, colour, residents, plots, own, editable, revision, identity, estates);
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
