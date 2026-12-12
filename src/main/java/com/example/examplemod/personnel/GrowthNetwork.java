package com.example.examplemod.personnel;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.menu.CityPylonMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid=Personnel.ID,bus=EventBusSubscriber.Bus.MOD)
public final class GrowthNetwork {
    record Message(int menu,CompoundTag data) implements CustomPacketPayload {
        static final Type<Message> TYPE=new Type<>(Personnel.id("city_growth"));
        static final StreamCodec<RegistryFriendlyByteBuf,Message> CODEC=StreamCodec.of(
                (b,p)->{b.writeVarInt(p.menu);b.writeNbt(p.data);},
                b->new Message(b.readVarInt(),java.util.Objects.requireNonNull(b.readNbt())));
        @Override public Type<Message> type(){return TYPE;}
    }
    public static void request(CityPylonMenu menu,String action,String id){
        var tag=new CompoundTag();tag.putString("action",action);tag.putString("id",id);
        tag.putInt("level",menu.growth.getInt("level"));
        PacketDistributor.sendToServer(new Message(menu.containerId,tag));
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event){
        event.registrar("1").playBidirectional(Message.TYPE,Message.CODEC,(p,c)->c.enqueueWork(()->{
            if(!(c.player().containerMenu instanceof CityPylonMenu menu) || menu.containerId!=p.menu)return;
            if(!(c.player() instanceof ServerPlayer player)){menu.growth=p.data;return;}
            var pos=menu.getPylonPos();
            var level=player.serverLevel();
            if(player.distanceToSqr(pos.getCenter())>64 || !(level.getBlockState(pos).getBlock() instanceof com.example.examplemod.block.CityPylonBlock))return;
            var city=CityManager.get(player.server.overworld()).getCityByPylon(level.dimension().location(),pos);
            if(city==null || !city.hasMember(player.getUUID()))return;
            var growth=CityGrowth.get(level);
            if(city.getLevel()==p.data.getInt("level"))growth.action(player,city,p.data.getString("action"),p.data.getString("id"));
            PacketDistributor.sendToPlayer(player,new Message(p.menu,growth.view(player,city)));
        }));
    }
}
