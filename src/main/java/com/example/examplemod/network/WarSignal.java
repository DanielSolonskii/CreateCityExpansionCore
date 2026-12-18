package com.example.examplemod.network;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView.Phase;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Small, personal, server-authored battlefield signal. Contains no maps or opponent coordinates. */
@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public record WarSignal(UUID war, Phase phase, boolean attacking, String attackers, String defenders,
                        CityPlot target, BlockPos anchor, String locality, int allies, int foes,
                        int seconds, int waitSeconds, String directive, int gained, int lost, String cue)
        implements CustomPacketPayload {
    private static final Type<WarSignal> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(
            "createcityexpansioncore","war_signal"));
    @Override public Type<WarSignal> type() { return TYPE; }
    public static net.minecraft.network.chat.Component world(ResourceLocation id) {
        return switch (id.toString()) {
            case "minecraft:overworld","minecraft:the_nether","minecraft:the_end" ->
                net.minecraft.network.chat.Component.translatable("gui.createcityexpansioncore.war.hud."+id.getPath());
            default -> net.minecraft.network.chat.Component.literal(id.toString());
        };
    }

    public static WarSignal end(String cue) {
        return new WarSignal(new UUID(0,0),Phase.FINISHED,false,"","",null,null,"",0,0,0,0,"",-1,0,cue);
    }
    public static final StreamCodec<RegistryFriendlyByteBuf,WarSignal> CODEC=StreamCodec.of((buf,s)->{
        buf.writeUUID(s.war);
        buf.writeEnum(s.phase);
        buf.writeBoolean(s.attacking);
        buf.writeUtf(s.attackers);
        buf.writeUtf(s.defenders);
        buf.writeBoolean(s.target!=null);
        if (s.target!=null) {
            buf.writeResourceLocation(s.target.dimension());
            buf.writeVarInt(s.target.plotX());
            buf.writeVarInt(s.target.plotZ());
            buf.writeBlockPos(s.anchor);
        }
        buf.writeUtf(s.locality);
        buf.writeVarInt(s.allies);
        buf.writeVarInt(s.foes);
        buf.writeVarInt(s.seconds);
        buf.writeVarInt(s.waitSeconds);
        buf.writeUtf(s.directive);
        buf.writeVarInt(s.gained);
        buf.writeVarInt(s.lost);
        buf.writeUtf(s.cue);
    },buf->{
        var id=buf.readUUID();
        var phase=buf.readEnum(Phase.class);
        boolean attacking=buf.readBoolean();
        String first=buf.readUtf(),second=buf.readUtf();
        var plot=buf.readBoolean()?new CityPlot(buf.readResourceLocation(),buf.readVarInt(),buf.readVarInt()):null;
        var anchor=plot==null?null:buf.readBlockPos();
        return new WarSignal(id,phase,attacking,first,second,plot,anchor,buf.readUtf(),buf.readVarInt(),buf.readVarInt(),
                buf.readVarInt(),buf.readVarInt(),buf.readUtf(),buf.readVarInt(),buf.readVarInt(),buf.readUtf());
    });

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE,CODEC,(signal,context)->context.enqueueWork(
                ()->com.example.examplemod.client.WarHud.accept(signal)));
    }
}
