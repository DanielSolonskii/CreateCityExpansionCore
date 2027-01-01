package com.example.examplemod.city;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static com.example.examplemod.city.MilitaryInventory.Total;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class MilitaryStock {
    private static final Map<ServerLevel,SimpleRegionStorage> ENTITY_FILES=Collections.synchronizedMap(new WeakHashMap<>());
    private static final int VERSION=1;
    private int version;
    private final Set<UUID> completed=new HashSet<>();
    private final Map<UUID,UUID> pending=new HashMap<>();
    private final Map<UUID,Double> credits=new HashMap<>(), factors=new HashMap<>();

    public static void register(ServerLevel level,SimpleRegionStorage storage) {
        ENTITY_FILES.put(level,storage);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void start(ServerStartedEvent event) {
        var server=event.getServer();
        var data=ReputationData.get(server);
        data.stock.initialize(server,data);
    }

    // Snapshot the saved world before the first tick. No chunk generation, tickets or item extraction.
    void initialize(MinecraftServer server,ReputationData data) {
        if (version>=VERSION) return;
        var cities=CityManager.get(server.overworld());
        var inventory=new MilitaryInventory(server.registryAccess());
        boolean success=true;
        for (City city:cities.getCities()) {
            UUID id=city.getId();
            if (completed.contains(id)) continue;
            try {
                Total total=new Total();
                territory(server,city,inventory,total);
                Set<UUID> missing=new HashSet<>();
                for (var member:city.getPrimaryMembers()) {
                    UUID player=member.getPlayerId();
                    var tag=readPlayer(server,player);
                    if (tag==null) missing.add(player);
                    else inventory.player(tag,total);
                }
                long now=System.currentTimeMillis();
                double factor=ReputationRules.STOCK.get()/Math.pow(Math.max(1,data.active(city,now)),ReputationRules.POWER.get());
                var score=data.score(WarService.book(server),id,now);
                double baseline=total.points*factor;
                double credit=score.loss(ReputationScore.Axis.PRODUCTION);
                if (!missing.isEmpty()) {
                    for (UUID player:missing) pending.put(player,id);
                    factors.put(id,factor);
                    credits.put(id,Math.max(0,credit-baseline));
                }
                // Previously recorded production can refer to these very same stacks.
                ReputationData.stockCharge(score,total.count,Math.max(0,baseline-credit));
                completed.add(id);
                LogUtils.getLogger().info("Initial military stock: city={}, units={}, points={}, pending players={}",
                        id,total.count,baseline,missing.size());
            } catch (RuntimeException failure) {
                success=false;
                LogUtils.getLogger().error("Military stock incomplete for city {}. Will retry at next startup",id,failure);
            }
        }
        if (success) {
            version=VERSION;
            completed.clear();
        }
        data.setDirty();
        server.overworld().getDataStorage().save();
    }

    private static CompoundTag readPlayer(MinecraftServer server,UUID id) {
        var host=server.getWorldData().getLoadedPlayerTag();
        if (host!=null && host.hasUUID("UUID") && host.getUUID("UUID").equals(id)) return host;
        Path file=server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id+".dat");
        if (Files.notExists(file)) {
            var online=server.getPlayerList().getPlayer(id);
            return online==null?null:online.saveWithoutId(new CompoundTag());
        }
        try {
            return NbtIo.readCompressed(file,NbtAccounter.create(64L*1024*1024));
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().warn("Will inspect inventory of {} on login",id,error);
            return null;
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        var data=ReputationData.get(player.serverLevel().getServer());
        data.stock.join(player,data);
    }

    void join(ServerPlayer player,ReputationData data) {
        UUID uuid=player.getUUID(), id=pending.get(uuid);
        if (id==null) return;
        var server=player.serverLevel().getServer();
        var city=CityManager.get(server.overworld()).getMemberCity(uuid);
        if (city!=null && city.getId().equals(id) && city.hasPrimaryMember(uuid)) {
            var total=new Total();
            new MilitaryInventory(server.registryAccess()).player(player.saveWithoutId(new CompoundTag()),total);
            double credit=credits.getOrDefault(id,0d), points=total.points*factors.getOrDefault(id,1d);
            var score=data.score(WarService.book(server),id,System.currentTimeMillis());
            ReputationData.stockCharge(score,total.count,Math.max(0,points-credit));
            credits.put(id,Math.max(0,credit-points));
        }
        pending.remove(uuid);
        if (!pending.containsValue(id)) {
            credits.remove(id);
            factors.remove(id);
        }
        data.setDirty();
    }

    private record Read(ServerLevel level,ChunkPos pos, CompletableFuture<Optional<CompoundTag>> terrain,
                        CompletableFuture<Optional<CompoundTag>> entities) {}

    private static void territory(MinecraftServer server,City city,MilitaryInventory inventory,Total total) {
        var levels=new HashMap<ResourceLocation,ServerLevel>();
        for (var level:server.getAllLevels()) levels.put(level.dimension().location(),level);
        Map<ResourceLocation,Set<ChunkPos>> chunks=new HashMap<>();
        for (var plot:city.getClaimedPlots()) {
            var positions=chunks.computeIfAbsent(plot.dimension(),ignored->new LinkedHashSet<>());
            for (int x=plot.minChunkX();x<=plot.maxChunkX();x++)
                for (int z=plot.minChunkZ();z<=plot.maxChunkZ();z++) positions.add(new ChunkPos(x,z));
        }
        var batch=new ArrayList<Read>(32);
        for (var entry:chunks.entrySet()) {
            var level=Objects.requireNonNull(levels.get(entry.getKey()),"Missing dimension "+entry.getKey());
            var entities=Objects.requireNonNull(ENTITY_FILES.get(level),"Missing entity storage");
            var folder=DimensionType.getStorageFolder(level.dimension(),server.getWorldPath(LevelResource.ROOT));
            for (var pos:entry.getValue()) {
                String region="r."+pos.getRegionX()+"."+pos.getRegionZ()+".mca";
                boolean terrain=Files.exists(folder.resolve("region").resolve(region));
                boolean stored=Files.exists(folder.resolve("entities").resolve(region));
                if (!terrain && !stored) continue;
                batch.add(new Read(level,pos,terrain?level.getChunkSource().chunkMap.read(pos):null,
                        stored?entities.read(pos):null));
                if (batch.size()==32) drain(batch,city,inventory,total);
            }
        }
        drain(batch,city,inventory,total);
    }

    private static void drain(List<Read> batch,City city,MilitaryInventory inventory,Total total) {
        for (var read:batch) {
            var owners=new Total[256];
            var dimension=read.level.dimension().location();
            for (int i=0;i<256;i++) {
                int x=read.pos.getMinBlockX()+(i&15), z=read.pos.getMinBlockZ()+(i>>4);
                if (city.hasClaim(CityPlot.at(dimension,x,z))) owners[i]=total;
            }
            if (read.terrain!=null) read.terrain.join().ifPresent(tag->inventory.chunk(tag,owners));
            if (read.entities!=null) read.entities.join().ifPresent(tag->inventory.entities(tag,owners));
        }
        batch.clear();
    }

    CompoundTag save() {
        var tag=new CompoundTag();
        tag.putInt("Version",version);
        var done=new ListTag();
        for (UUID id:completed) done.add(NbtUtils.createUUID(id));
        tag.put("Completed",done);
        var waiting=new ListTag();
        pending.forEach((uuid,id)->{
            var p=new CompoundTag();
            p.putUUID("Player",uuid);
            p.putUUID("City",id);
            p.putDouble("Credit",credits.get(id));
            p.putDouble("Factor",factors.get(id));
            waiting.add(p);
        });
        tag.put("Pending",waiting);
        return tag;
    }

    void load(CompoundTag tag) {
        version=tag.getInt("Version");
        for (var value:tag.getList("Completed",Tag.TAG_INT_ARRAY)) completed.add(NbtUtils.loadUUID(value));
        for (var value:tag.getList("Pending",Tag.TAG_COMPOUND)) {
            var p=(CompoundTag)value;
            var id=p.getUUID("City");
            pending.put(p.getUUID("Player"),id);
            credits.put(id,p.getDouble("Credit"));
            factors.put(id,p.getDouble("Factor"));
        }
    }
}
