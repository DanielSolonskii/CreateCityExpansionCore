package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.CityBoundaryRenderer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Optional extension of a local snapshot. Sovereignty never implies a city, office or build permission. */
@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public record StateBoundaryPayload(CityBoundariesPayload local, Map<CityPlot, Country> marks)
        implements CustomPacketPayload {
    public static final int RADIUS = 3;
    private static final int MAX_MARKS = (2 * RADIUS + 1) * (2 * RADIUS + 1);
    public static final Type<StateBoundaryPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID, "state_boundaries"));

    public record Country(UUID id, String name, int colour) {
        public Component title() {
            return Component.translatableWithFallback("gui.createcityexpansioncore.alliance.territory",
                    "State of %s", name).withColor(colour & 0xffffff);
        }
    }

    public StateBoundaryPayload {
        marks = Map.copyOf(marks);
        var centre = CityPlot.at(local.dimension(), local.anchor());
        for (var plot : marks.keySet()) {
            if (!plot.isValid() || !plot.dimension().equals(local.dimension()) || Math.abs(plot.plotX() - centre.plotX()) > RADIUS
                    || Math.abs(plot.plotZ() - centre.plotZ()) > RADIUS)
                throw new IllegalArgumentException("State mark outside local boundaries");
        }
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, StateBoundaryPayload> CODEC = StreamCodec.of((buf, data) -> {
        CityBoundariesPayload.STREAM_CODEC.encode(buf, data.local);
        buf.writeVarInt(data.marks.size());
        data.marks.forEach((plot, country) -> {
            buf.writeVarInt(plot.plotX());
            buf.writeVarInt(plot.plotZ());
            buf.writeUUID(country.id());
            buf.writeUtf(country.name(), 128);
            buf.writeInt(country.colour());
        });
    }, buf -> {
        var local = CityBoundariesPayload.STREAM_CODEC.decode(buf);
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_MARKS) throw new IllegalArgumentException("State boundary count");
        var marks = new HashMap<CityPlot, Country>();
        for (int i = 0; i < size; i++) {
            var plot = new CityPlot(local.dimension(), buf.readVarInt(), buf.readVarInt());
            var country = new Country(buf.readUUID(), buf.readUtf(128), buf.readInt());
            if (marks.put(plot, country) != null) throw new IllegalArgumentException("Duplicate state mark");
        }
        return new StateBoundaryPayload(local, marks);
    });

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("state-boundaries-1").optional().playToClient(TYPE, CODEC,
                (packet, ctx) -> ctx.enqueueWork(() -> CityBoundaryRenderer.acceptStates(packet)));
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
