package com.example.examplemod.climate;

import com.example.examplemod.city.CityPlot;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import java.util.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class ClimateTerrain {
    @SubscribeEvent public static void onLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.OVERWORLD && event.getChunk() instanceof LevelChunk chunk) {
            var data=ClimateLedger.get(level);
            var pos=chunk.getPos();
            data.snow.resume(pos.toLong());
            for(int x : new int[]{pos.getMinBlockX(),pos.getMaxBlockX()})
                for(int z : new int[]{pos.getMinBlockZ(),pos.getMaxBlockZ()})
                    if(data.committed.containsKey(CityPlot.at(ClimateLedger.WORLD,x,z))) {
                        data.queue.add(pos.toLong());
                        return;
                    }
        }
    }

    @SubscribeEvent public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension()!=Level.OVERWORLD) return;
        var data=ClimateLedger.get(level);
        if (level.getGameTime() % 4 == 0) data.snow.tick(level, data);
        var iterator=data.queue.iterator();
        var changed=new ArrayList<net.minecraft.world.level.chunk.ChunkAccess>();
        for(int i=0;i<4 && iterator.hasNext();i++){
            var pos=new ChunkPos(iterator.next());
            iterator.remove();
            var chunk=level.getChunkSource().getChunkNow(pos.x,pos.z);
            if(chunk!=null && apply(level,chunk,data))changed.add(chunk);
        }
        if(!changed.isEmpty()) level.getChunkSource().chunkMap.resendBiomesForChunks(changed);
    }

    static boolean apply(ServerLevel level, LevelChunk chunk, ClimateLedger data) {
        var registry=level.registryAccess().registryOrThrow(Registries.BIOME);
        var targets=new ArrayList<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>(16);
        for(int z=0;z<4;z++)for(int x=0;x<4;x++){
            var plot=CityPlot.at(ClimateLedger.WORLD,chunk.getPos().getMinBlockX()+4*x+2,chunk.getPos().getMinBlockZ()+4*z+2);
            var id=data.committed.get(plot);
            targets.add(id==null?null:registry.getHolder(ResourceKey.create(Registries.BIOME,id)).orElse(null));
        }
        var thawSections = new BitSet();
        for (int i = 0; i < chunk.getSectionsCount(); i++) {
            var section = chunk.getSection(i);
            if (!section.hasOnlyAir() && section.maybeHas(state -> state.is(Blocks.SNOW) || state.is(Blocks.ICE)))
                thawSections.set(i);
        }
        boolean[] changed={false};
        chunk.fillBiomesFromNoise((x,y,z,sampler)->{
            var old=chunk.getNoiseBiome(x,y,z);
            var target=targets.get((z&3)*4+(x&3));
            if(target==null || old.equals(target) || old.is(ClimateLedger.EXCLUDED))return old;
            if (thawSections.get(chunk.getSectionIndex(QuartPos.toBlock(y))))
                data.snow.capture(chunk, x, y, z, old.value(), target.value());
            changed[0]=true;
            return target;
        },level.getChunkSource().randomState().sampler());
        if(changed[0]){
            chunk.setUnsaved(true);
            if (data.snow.resume(chunk.getPos().toLong())) data.setDirty();
        }
        return changed[0];
    }
}
