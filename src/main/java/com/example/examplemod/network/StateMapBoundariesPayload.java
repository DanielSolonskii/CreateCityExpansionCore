package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.CityBoundaryRenderer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** One local snapshot for both HUDs. Only colour and relative cells are needed beyond the arrival radius. */
@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public record StateMapBoundariesPayload(StateBoundaryPayload local, List<Region> regions) implements CustomPacketPayload {
    // At 160 px and 1/8 px per block the half-width is 640 blocks. Leave room for movement between updates.
    public static final int RADIUS = 16;
    private static final int LIMIT = (2 * RADIUS + 1) * (2 * RADIUS + 1);
    public static final Type<StateMapBoundariesPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "state_map_boundaries"));

    public record Region(int colour, List<CityPlot> cells) {
        public Region {
            cells = List.copyOf(cells);
            if (cells.isEmpty()) throw new IllegalArgumentException("Empty country outline");
        }
    }

    public StateMapBoundariesPayload {
        regions = List.copyOf(regions);
        var anchor = centre(local);
        var seen = new HashSet<CityPlot>();
        for (var region : regions) for (var plot : region.cells) {
            if (!plot.isValid() || !plot.dimension().equals(anchor.dimension()) || !seen.add(plot)
                    || Math.abs(plot.plotX()-anchor.plotX()) > RADIUS || Math.abs(plot.plotZ()-anchor.plotZ()) > RADIUS)
                throw new IllegalArgumentException("Invalid country cell");
        }
    }

    private static CityPlot centre(StateBoundaryPayload snapshot) {
        return CityPlot.at(snapshot.local().dimension(), snapshot.local().anchor());
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, StateMapBoundariesPayload> CODEC = StreamCodec.of((buf, data) -> {
        StateBoundaryPayload.CODEC.encode(buf, data.local);
        var anchor = centre(data.local);
        buf.writeVarInt(data.regions.size());
        for (var region : data.regions) {
            buf.writeInt(region.colour);
            buf.writeVarInt(region.cells.size());
            for (var cell : region.cells) {
                buf.writeByte(cell.plotX()-anchor.plotX());
                buf.writeByte(cell.plotZ()-anchor.plotZ());
            }
        }
    }, buf -> {
        var local = StateBoundaryPayload.CODEC.decode(buf);
        var anchor = centre(local);
        int count = buf.readVarInt(), remaining = LIMIT;
        if (count < 0 || count > LIMIT) throw new IllegalArgumentException("Country count");
        var regions = new ArrayList<Region>(count);
        for (int i=0; i<count; i++) {
            int colour = buf.readInt(), size = buf.readVarInt();
            if (size < 1 || size > remaining) throw new IllegalArgumentException("Country area");
            remaining -= size;
            var cells = new ArrayList<CityPlot>(size);
            for (int j=0; j<size; j++) cells.add(anchor.offset(buf.readByte(), buf.readByte()));
            regions.add(new Region(colour, cells));
        }
        return new StateMapBoundariesPayload(local, regions);
    });

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("state-map-boundaries-1").optional().playToClient(TYPE, CODEC,
                (packet, ctx) -> ctx.enqueueWork(() -> CityBoundaryRenderer.acceptMap(packet)));
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
