package ru.recreated.atlas;

import com.example.examplemod.cargo.CargoTrainRegistry;
import com.example.examplemod.cargo.center.*;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.passenger.PassengerService;
import com.example.examplemod.social.*;
import com.example.examplemod.network.NearbyScenePayload;
import com.google.gson.Gson;
import com.simibubi.create.content.trains.RailwaySavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Mod("recreated_cabinet_atlas")
@EventBusSubscriber(modid="recreated_cabinet_atlas")
public final class AtlasBridge {
    private static final Gson JSON=new Gson();
    private static final AtomicBoolean writing=new AtomicBoolean();
    private static final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Cabinet atlas writer");t.setDaemon(true);return t;});
    private static List<Rail> rails=List.of();
    record Mark(String kind,String label,String dim,double x,double z){}
    record Rail(String dim,double x,double z,double toX,double toZ){}
    record Snapshot(long time,Map<UUID,List<Mark>> viewers,List<Rail> rails){}

    private static void players(ServerPlayer actor,List<Mark> marks){
        var s=actor.getServer();
        var dim=actor.serverLevel().dimension().location().toString();
        marks.add(new Mark("self",actor.getGameProfile().getName(),dim,actor.getX(),actor.getZ()));
        var social=SocialSavedData.get(s);
        var friends=new ArrayList<ServerPlayer>();
        for(var id:social.book.contacts(actor.getUUID())){
            var f=s.getPlayerList().getPlayer(id);
            if(f==null||f==actor)continue;
            double dx=f.getX()-actor.getX(),dz=f.getZ()-actor.getZ();
            if(NearbyScenePolicy.friend(social.book.relation(actor.getUUID(),id)==SocialBook.Relation.FRIEND,
                social.sharesNearby(id),f.serverLevel()==actor.serverLevel(),f.isSpectator(),dx*dx+dz*dz))friends.add(f);
        }
        friends.sort(Comparator.comparingDouble(f->Math.hypot(f.getX()-actor.getX(),f.getZ()-actor.getZ())));
        friends.stream().limit(NearbyScenePayload.MAX_FRIENDS).forEach(f->marks.add(new Mark("friend",f.getGameProfile().getName(),dim,f.getX(),f.getZ())));
        for(var stop:PassengerService.stops(actor))marks.add(new Mark("station",stop.name(),stop.dimension().toString(),stop.stationPos().getX(),stop.stationPos().getZ()));
    }

    private static List<Rail> tracks(MinecraftServer s){
        var lines=new LinkedHashSet<Rail>();
        outer:for(var g:RailwaySavedData.load(s).getTrackNetworks().values())for(var location:g.getNodes()){
            var a=g.locateNode(location);
            if(a==null)continue;
            for(var b:g.getConnectionsFrom(a).keySet()){
                if(!a.getLocation().dimension.equals(b.getLocation().dimension)||a.getNetId()>=b.getNetId())continue;
                for(var raw:CargoRailConnections.geometry(s,new CargoRailConnections.Path(g.id,List.of(a,b)))){
                    var t=(CompoundTag)raw;
                    lines.add(new Rail(t.getString("Dimension"),t.getDouble("X"),t.getDouble("Z"),t.getDouble("ToX"),t.getDouble("ToZ")));
                    if(lines.size()>=2048)break outer;
                }
            }
        }
        return List.copyOf(lines);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var s=event.getServer();int tick=s.getTickCount();
        if(tick%40!=0||!writing.compareAndSet(false,true))return;
        try{
            if(tick%1200==40)rails=tracks(s);
            var ids=new HashSet<UUID>();
            for(var c:CityManager.get(s.overworld()).getCities())for(var m:c.getMembers())ids.add(m.getPlayerId());
            var viewers=new HashMap<UUID,List<Mark>>();
            var live=RailwaySavedData.load(s).getTrains();
            var registered=CargoTrainRegistry.get(s).registrations();
            for(var id:ids){
                var marks=new ArrayList<Mark>();viewers.put(id,marks);
                var actor=s.getPlayerList().getPlayer(id);
                if(actor!=null)players(actor,marks);
                var allowed=new LinkedHashMap<UUID,String>();
                for(var registration:registered)if(CargoOwners.train(s,OwnerRef.player(id),registration))allowed.put(registration.trainId(),registration.displayName());
                if(actor!=null)for(var line:PassengerService.publicLines(actor,actor.serverLevel().dimension().location()))allowed.putIfAbsent(line.train(),line.name());
                for(var entry:allowed.entrySet()){
                    var train=live.get(entry.getKey());if(train==null)continue;
                    for(var dim:train.getPresentDimensions())train.getPositionInDimension(dim).ifPresent(pos->marks.add(new Mark("train",entry.getValue(),dim.location().toString(),pos.getX(),pos.getZ())));
                }
            }
            var snapshot=new Snapshot(System.currentTimeMillis(),viewers,rails);
            io.execute(()->{
                try{
                    Path file=Path.of("cabinet-atlas-live.json"),tmp=file.resolveSibling("cabinet-atlas-live.tmp");
                    Files.writeString(tmp,JSON.toJson(snapshot));
                    Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                }catch(Exception ex){if(tick%1200==40)System.err.println("Cabinet atlas write failed: "+ex.getClass().getSimpleName());}
                finally{writing.set(false);}
            });
        }catch(RuntimeException|LinkageError failure){
            writing.set(false);if(tick%1200==40)System.err.println("Cabinet atlas capture failed: "+failure);
        }
    }
}

