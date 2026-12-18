package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityPlot;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A preview request or a one-use confirmation. The client cannot specify price, level or payer. */
public record LandActionPayload(String action, UUID cityId, UUID estateId, String name, int x, int z,
                                List<CityPlot> plots, UUID token, UUID deskSession, UUID subject) implements CustomPacketPayload {
    public static final UUID NONE = new UUID(0, 0);
    public static final Type<LandActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID, "land_office_request_v2"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LandActionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUtf(p.action, 12);
                buf.writeUUID(p.cityId);
                buf.writeUUID(p.estateId);
                buf.writeUtf(p.name, 96);
                buf.writeInt(p.x);
                buf.writeInt(p.z);
                buf.writeCollection(p.plots, (out, plot) -> {
                    out.writeResourceLocation(plot.dimension());
                    out.writeInt(plot.plotX());
                    out.writeInt(plot.plotZ());
                });
                buf.writeUUID(p.token);
                buf.writeUUID(p.deskSession);
                buf.writeUUID(p.subject);
            }, buf -> new LandActionPayload(buf.readUtf(12), buf.readUUID(), buf.readUUID(), buf.readUtf(96),
                    buf.readInt(), buf.readInt(), buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, 100),
                    in -> new CityPlot(in.readResourceLocation(), in.readInt(), in.readInt())),
                    buf.readUUID(), buf.readUUID(), buf.readUUID()));

    public LandActionPayload(String action, UUID cityId, UUID estateId, String name, int x, int z,
                             List<CityPlot> plots, UUID token) {
        this(action, cityId, estateId, name, x, z, plots, token, NONE, NONE);
    }

    public LandActionPayload withDesk(UUID session, UUID target) {
        return new LandActionPayload(action, cityId, estateId, name, x, z, plots, token, session, target);
    }

    public LandActionPayload {
        plots = List.copyOf(plots);
        if (plots.size() > 100) throw new IllegalArgumentException("Too many land plots");
    }

    public static LandActionPayload open(boolean move) {
        return new LandActionPayload(move ? "MOVE" : "OPEN", NONE, NONE, "", 0, 0, List.of(), NONE);
    }

    @Override public Type<LandActionPayload> type() { return TYPE; }
}
