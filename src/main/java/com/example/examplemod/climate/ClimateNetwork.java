package com.example.examplemod.climate;

import com.example.examplemod.city.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.*;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class ClimateNetwork {
    enum Action { VIEW, START, CANCEL }
    record Request(BlockPos pylon,Action action,Map<CityPlot,ResourceLocation> plots) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","climate_plan"));
        public Type<Request> type(){return TYPE;}
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((buf,r)->{
            buf.writeBlockPos(r.pylon); buf.writeEnum(r.action); buf.writeVarInt(r.plots.size());
            r.plots.forEach((p,id)->{buf.writeInt(p.plotX());buf.writeInt(p.plotZ());buf.writeResourceLocation(id);});
        },buf->{
            var pos=buf.readBlockPos();var action=buf.readEnum(Action.class);
            int size=buf.readVarInt();
            if(size<0 || size>4096 || action!=Action.START && size!=0)throw new IllegalArgumentException("Invalid plot count");
            var plots=new LinkedHashMap<CityPlot,ResourceLocation>();
            for(int i=0;i<size;i++)plots.put(new CityPlot(ClimateLedger.WORLD,buf.readInt(),buf.readInt()),buf.readResourceLocation());
            return new Request(pos,action,plots);
        });
    }
    record Snapshot(BlockPos pylon,CompoundTag data) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","climate_map"));
        public Type<Snapshot> type(){return TYPE;}
        static final StreamCodec<RegistryFriendlyByteBuf,Snapshot> CODEC=StreamCodec.of((buf,r)->{
            buf.writeBlockPos(r.pylon);buf.writeNbt(r.data);
        },buf->new Snapshot(buf.readBlockPos(),buf.readNbt()));
    }
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event){
        var reg=event.registrar("climate-1");
        reg.playToServer(Request.TYPE,Request.CODEC,(r,ctx)->ctx.enqueueWork(()->handle((ServerPlayer)ctx.player(),r)));
        reg.playToClient(Snapshot.TYPE,Snapshot.CODEC,(r,ctx)->ctx.enqueueWork(()->ClimatePlanner.receive(r)));
    }

    private static void handle(ServerPlayer player, Request request){
        var level=player.serverLevel();
        var out=new CompoundTag();
        var manager=CityManager.get(level.getServer().overworld());
        var city=manager.getCityByPylon(level.dimension().location(),request.pylon);
        if(level.dimension()!=Level.OVERWORLD || city==null || !city.hasMember(player.getUUID()) ||
                !city.isPylonActive() || !request.pylon.closerToCenterThan(player.position(),8)
                || !level.getBlockState(request.pylon).is(com.example.examplemod.CreateCityExpansionCore.CITY_PYLON.get())){
            out.putString("message","Откройте карту у пилона своего города в Верхнем мире");
        }else{
            var ledger=ClimateLedger.get(level);
            out.putInt("maxSeconds", ledger.maxSeconds());
            var station=ledger.stations.get(city.getId());
            boolean owner=city.isAdmin(player.getUUID());
            out.putBoolean("owner",owner);
            String message="";
            if(request.action!=Action.VIEW && !owner)message="Изменить план может мэр или его заместитель";
            else if(request.action==Action.START)message=ledger.start(level,city,request.plots);
            else if(request.action==Action.CANCEL && station!=null && !station.plan.isEmpty()){
                ledger.cancel(station);message="План отменён";
            }
            if(station!=null && station.origin!=null){
                out.putString("origin",station.origin.toString());
                out.putInt("tier",station.tier);
                out.putLong("remaining",station.remaining);
                var options=ClimateLedger.candidates(level);
                var base=options.get(station.origin);
                var biomes=new CompoundTag();
                if(base!=null && station.tier>0){
                    var original=ClimateLedger.category(base);
                    options.forEach((id,biome)->{
                        var c=ClimateLedger.category(biome);
                        if(ClimateRules.allowed(original,c,station.tier))biomes.putIntArray(id.toString(),
                                new int[]{ClimateRules.distance(original,c),ClimateRules.weight(original,c)});
                    });
                }
                out.put("options",biomes);
            }else if(message.isEmpty())message="Соберите исследованную станцию в пределах города";
            var plots=new ListTag();
            for(var p:city.getClaimedPlots()){
                if(!p.dimension().equals(ClimateLedger.WORLD))continue;
                var entry=new CompoundTag();
                entry.putInt("x",p.plotX());entry.putInt("z",p.plotZ());
                if(ledger.committed.containsKey(p))entry.putString("current",ledger.committed.get(p).toString());
                if(station!=null && station.plan.containsKey(p))entry.putString("target",station.plan.get(p).toString());
                plots.add(entry);
            }
            out.put("plots",plots);out.putString("message",message);
        }
        PacketDistributor.sendToPlayer(player,new Snapshot(request.pylon,out));
    }
}
