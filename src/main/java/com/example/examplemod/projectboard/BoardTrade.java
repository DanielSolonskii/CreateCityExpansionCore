package com.example.examplemod.projectboard;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class BoardTrade {
    public enum Action { FUND, REFUND, CREATE, DELIVER, TAKE, CLOSE, POST, CLAIM, SUBMIT, RETURN, PAY, CANCEL, RELEASE,
        SUPPLY, INTAKE, OUTPUT, MIXED }
    public record Request(int menu,int revision,Action action,UUID order,int quantity,long price,int slot,ResourceLocation item,String text) implements CustomPacketPayload {
        public Request(int menu,int revision,Action action,UUID order,int quantity,long price,int slot,ResourceLocation item){
            this(menu,revision,action,order,quantity,price,slot,item,"");
        }
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","board_trade"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((buf,r)->{
            buf.writeVarInt(r.menu);buf.writeVarInt(r.revision);buf.writeEnum(r.action);
            buf.writeNullable(r.order,(b,id)->b.writeUUID(id));buf.writeVarInt(r.quantity);
            buf.writeVarLong(r.price);buf.writeVarInt(r.slot);buf.writeNullable(r.item,(b,id)->b.writeResourceLocation(id));
            buf.writeUtf(r.text,96);
        },buf->new Request(buf.readVarInt(),buf.readVarInt(),buf.readEnum(Action.class),buf.readNullable(b->b.readUUID()),
                buf.readVarInt(),buf.readVarLong(),buf.readVarInt(),buf.readNullable(b->b.readResourceLocation()),buf.readUtf(96)));
        @Override public Type<Request> type(){return TYPE;}
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event){
        event.registrar("board-trade-4").playToServer(Request.TYPE,Request.CODEC,(r,ctx)->ctx.enqueueWork(()->{
            if(ctx.player() instanceof ServerPlayer player && player.containerMenu instanceof BoardMenu menu && menu.containerId==r.menu)menu.trade(r,player);
        }));
    }
}
