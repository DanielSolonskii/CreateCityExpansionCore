package com.example.examplemod.auth;

import com.example.examplemod.client.LauncherSkins;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class LauncherSkinNetwork {
    public record Skin(UUID player, boolean slim, int[] pixels) implements CustomPacketPayload {
        public static final Type<Skin> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","launcher_skin"));
        static final StreamCodec<RegistryFriendlyByteBuf,Skin> CODEC=StreamCodec.of((buf,skin)->{
            buf.writeUUID(skin.player);
            buf.writeBoolean(skin.slim);
            buf.writeBoolean(skin.pixels!=null);
            if (skin.pixels!=null) for (int color:skin.pixels) buf.writeInt(color);
        },buf->{
            UUID player=buf.readUUID();
            boolean slim=buf.readBoolean();
            if (!buf.readBoolean()) return new Skin(player,false,null);
            int[] pixels=new int[4096];
            for (int i=0;i<pixels.length;i++) pixels[i]=buf.readInt();
            return new Skin(player,slim,pixels);
        });
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("skin-1").optional().playToClient(Skin.TYPE,Skin.CODEC,(skin,ctx)->
            ctx.enqueueWork(()->{
                if (com.example.examplemod.client.CityPublicDirectory.currentConnection(ctx.connection()))
                    LauncherSkins.receive(skin);
            }));
    }
}
