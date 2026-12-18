package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** An administrative snapshot. All grid coordinates in a response belong to its single dimension. */
public record LandViewPayload(String mode, UUID cityId, String cityName, boolean owner, int slots, long balance,
                              List<Holding> holdings, UUID estateId, ResourceLocation dimension, BlockPos center,
                              List<CityPlot> area, List<CityPlot> blocked, List<CityPlot> selection,
                              List<Long> prices, String hint, String message, UUID token, long cost, Desk desk,
                              EstatePanel panel, GovernmentView government)
        implements CustomPacketPayload {
    public record Holding(UUID id, String name, int level, int size, int capacity,
                          ResourceLocation dimension, BlockPos office, String steward, boolean canGrow) {}

    public interface Staff {
        UUID session();
        UUID steward();
        List<Resident> residents();
        boolean admin();
        boolean success();
    }

    public Staff staff() { return panel == null ? desk : panel; }

    /** Only the office staff receive residents. Basic city permissions cannot be removed here. */
    public record Resident(UUID id, String name, boolean admin, boolean cityBuilder, boolean builder) {}
    public record Desk(UUID session, BlockPos pos, boolean admin, boolean canBuild, UUID steward,
                       String stewardName, boolean success, List<Resident> residents) implements Staff {
        public Desk {
            pos = pos.immutable();
            residents = List.copyOf(residents);
            if (residents.size() > 1024) throw new IllegalArgumentException("Too many office residents");
        }
    }

    public LandViewPayload {
        java.util.Objects.requireNonNull(government);
        holdings = List.copyOf(holdings);
        center = center.immutable();
        area = List.copyOf(area);
        blocked = List.copyOf(blocked);
        selection = List.copyOf(selection);
        prices = List.copyOf(prices);
    }

    public static final Type<LandViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID, "land_office_view_v4"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LandViewPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUtf(p.mode, 12);
                buf.writeUUID(p.cityId);
                buf.writeUtf(p.cityName, 256);
                buf.writeBoolean(p.owner);
                buf.writeVarInt(p.slots);
                buf.writeVarLong(p.balance);
                buf.writeCollection(p.holdings, (out, h) -> {
                    out.writeUUID(h.id);
                    out.writeUtf(h.name, 96);
                    out.writeVarInt(h.level);
                    out.writeVarInt(h.size);
                    out.writeVarInt(h.capacity);
                    out.writeResourceLocation(h.dimension);
                    out.writeBlockPos(h.office);
                    out.writeUtf(h.steward, 96);
                    out.writeBoolean(h.canGrow);
                });
                buf.writeUUID(p.estateId);
                buf.writeResourceLocation(p.dimension);
                buf.writeBlockPos(p.center);
                writePlots(buf, p.area);
                writePlots(buf, p.blocked);
                writePlots(buf, p.selection);
                buf.writeCollection(p.prices, (out, price) -> out.writeVarLong(price));
                buf.writeUtf(p.hint, 512);
                buf.writeUtf(p.message, 512);
                buf.writeUUID(p.token);
                buf.writeVarLong(p.cost);
                buf.writeNullable(p.desk, LandViewPayload::writeDesk);
                buf.writeNullable(p.panel, EstatePanel::write);
                p.government.write(buf);
            }, buf -> {
                String mode = buf.readUtf(12);
                UUID city = buf.readUUID();
                String name = buf.readUtf(256);
                boolean owner = buf.readBoolean();
                int slots = buf.readVarInt();
                long balance = buf.readVarLong();
                List<Holding> holdings = buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 1024),
                        in -> new Holding(in.readUUID(), in.readUtf(96), in.readVarInt(), in.readVarInt(), in.readVarInt(),
                                in.readResourceLocation(), in.readBlockPos(), in.readUtf(96), in.readBoolean()));
                UUID estate = buf.readUUID();
                ResourceLocation dimension = buf.readResourceLocation();
                return new LandViewPayload(mode, city, name, owner, slots, balance, holdings, estate, dimension,
                        buf.readBlockPos(), readPlots(buf, dimension), readPlots(buf, dimension), readPlots(buf, dimension),
                        buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 100), in -> in.readVarLong()),
                        buf.readUtf(512), buf.readUtf(512), buf.readUUID(), buf.readVarLong(),
                        buf.readNullable(LandViewPayload::readDesk), buf.readNullable(EstatePanel::read),
                        GovernmentView.read(buf));
            });

    private static void writeDesk(FriendlyByteBuf buf, Desk desk) {
        buf.writeUUID(desk.session);
        buf.writeBlockPos(desk.pos);
        buf.writeBoolean(desk.admin);
        buf.writeBoolean(desk.canBuild);
        buf.writeUUID(desk.steward);
        buf.writeUtf(desk.stewardName, 96);
        buf.writeBoolean(desk.success);
        writeResidents(buf, desk.residents);
    }

    static void writeResidents(FriendlyByteBuf buf, List<Resident> residents) {
        buf.writeCollection(residents, (out, r) -> {
            out.writeUUID(r.id);
            out.writeUtf(r.name, 96);
            out.writeBoolean(r.admin);
            out.writeBoolean(r.cityBuilder);
            out.writeBoolean(r.builder);
        });
    }

    private static Desk readDesk(FriendlyByteBuf buf) {
        return new Desk(buf.readUUID(), buf.readBlockPos(), buf.readBoolean(), buf.readBoolean(), buf.readUUID(),
                buf.readUtf(96), buf.readBoolean(), readResidents(buf));
    }

    static List<Resident> readResidents(FriendlyByteBuf buf) {
        return buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 1024),
                in -> new Resident(in.readUUID(), in.readUtf(96), in.readBoolean(), in.readBoolean(), in.readBoolean()));
    }

    private static void writePlots(RegistryFriendlyByteBuf buf, List<CityPlot> plots) {
        buf.writeCollection(plots, (out, plot) -> {
            out.writeInt(plot.plotX());
            out.writeInt(plot.plotZ());
        });
    }

    private static List<CityPlot> readPlots(RegistryFriendlyByteBuf buf, ResourceLocation dimension) {
        return buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 4096),
                in -> new CityPlot(dimension, in.readInt(), in.readInt()));
    }

    @Override public Type<LandViewPayload> type() { return TYPE; }
}
