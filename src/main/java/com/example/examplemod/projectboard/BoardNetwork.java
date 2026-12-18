package com.example.examplemod.projectboard;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class BoardNetwork {
    public enum Action { SAVE, SEARCH, ROSTER, INVITE, ACCEPT, DECLINE, START_STAGE, FINISH_STAGE, SAVE_CITY, SAVE_SERVER, COMPLETE, DESIGN }
    public record Request(int menu, Action action, String text, String description, int page, UUID target) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","board_action"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarInt(r.menu);buf.writeEnum(r.action);buf.writeUtf(r.text,48);buf.writeUtf(r.description,600);
            buf.writeVarInt(r.page);buf.writeNullable(r.target,(b,id)->b.writeUUID(id));
        },buf->new Request(buf.readVarInt(),buf.readEnum(Action.class),buf.readUtf(48),buf.readUtf(600),buf.readVarInt(),buf.readNullable(b->b.readUUID())));
        @Override public Type<Request> type(){return TYPE;}
    }
    public record State(int menu, CompoundTag snapshot) implements CustomPacketPayload {
        static final Type<State> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","board_state"));
        static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarInt(r.menu);buf.writeNbt(r.snapshot);
        },buf->new State(buf.readVarInt(),buf.readNbt()));
        @Override public Type<State> type(){return TYPE;}
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var channel=event.registrar("board-6");
        channel.playToServer(Request.TYPE,Request.CODEC,(r,ctx)->ctx.enqueueWork(()->{
            if(ctx.player() instanceof ServerPlayer player && player.containerMenu instanceof BoardMenu menu && menu.containerId==r.menu) menu.handle(r,player);
        }));
        channel.playToClient(State.TYPE,State.CODEC,(r,ctx)->ctx.enqueueWork(()->{
            if(ctx.player().containerMenu instanceof BoardMenu menu && menu.containerId==r.menu) menu.state=r.snapshot;
        }));
    }
}
