package com.example.examplemod.network;

import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.screen.ReputationScreen;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server snapshot for the open pylon. History never crosses the wire for a public view. */
@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public record ReputationPayload(int container,double total,String status,double production,double aggression,
                                double diplomacy,double daily,boolean paused,boolean privileged,List<String> events)
        implements CustomPacketPayload {
    public ReputationPayload {
        events=privileged?List.copyOf(events.subList(0,Math.min(20,events.size()))):List.of();
    }
    public static final Type<ReputationPayload> TYPE=new Type<>(
            ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","city_reputation"));
    @Override public Type<ReputationPayload> type() { return TYPE; }

    public static final StreamCodec<RegistryFriendlyByteBuf,ReputationPayload> CODEC=StreamCodec.of((buf,p)->{
        buf.writeVarInt(p.container);
        buf.writeDouble(p.total);
        buf.writeUtf(p.status,64);
        buf.writeDouble(p.production);
        buf.writeDouble(p.aggression);
        buf.writeDouble(p.diplomacy);
        buf.writeDouble(p.daily);
        buf.writeBoolean(p.paused);
        buf.writeBoolean(p.privileged);
        buf.writeCollection(p.events,(b,s)->b.writeUtf(s,256));
    },buf->new ReputationPayload(buf.readVarInt(),buf.readDouble(),buf.readUtf(64),buf.readDouble(),
            buf.readDouble(),buf.readDouble(),buf.readDouble(),buf.readBoolean(),buf.readBoolean(),
            buf.readList(b->b.readUtf(256))));

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(TYPE,CODEC,(packet,ctx)->ctx.enqueueWork(()->{
            if (CityPublicDirectory.currentConnection(ctx.connection())) ReputationScreen.receive(packet);
        }));
    }
}
