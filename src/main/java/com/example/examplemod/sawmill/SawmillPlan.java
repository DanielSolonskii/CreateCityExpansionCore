package com.example.examplemod.sawmill;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.core.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.util.*;
import java.nio.charset.StandardCharsets;

public final class SawmillPlan {
    public static final String FILE="data/createcityexpansioncore/blueprints/sawmill/tier_1.snbt";
    private static volatile Plan plan;
    public static Plan current(){
        if(plan==null)synchronized(SawmillPlan.class){
            if(plan==null)try(var in=SawmillPlan.class.getClassLoader().getResourceAsStream(FILE)){
                plan=from(MineBlueprints.decode(new String(Objects.requireNonNull(in).readAllBytes(),StandardCharsets.UTF_8)));
            }catch(Exception e){throw new IllegalStateException("Cannot read sawmill blueprint",e);}
        }
        return plan;
    }
    public static void override(Plan value){plan=value;}
    public static Plan from(Map<BlockPos,BlockState> blocks){
        BlockPos controller=null;int ports=0,outputs=0,saws=0,cells=0;
        for(var entry:blocks.entrySet()){
            var s=entry.getValue();
            if(s.is(Sawmill.CONTROLLER.get())){
                if(controller!=null || s.getValue(BlockStateProperties.HORIZONTAL_FACING)!=Direction.NORTH)throw new IllegalArgumentException("Нужен один контроллер лицом на север");
                controller=entry.getKey();
            }
            if(s.is(CreateCityExpansionCore.MINE_POWER_PORT.get()))ports++;
            if(s.is(CreateCityExpansionCore.MINE_GATEWAY.get()))outputs++;
            if(s.is(Sawmill.SAW.get())){
                cells++;
                if(CircularSaw.isFoot(s)){
                    saws++;
                    for(int i=0;i<9;i++)if(!CircularSaw.matches(blocks.get(entry.getKey().offset(CircularSaw.offset(s,i))),s.setValue(CircularSaw.CELL,i)))
                        throw new IllegalArgumentException("Пила должна быть собрана целиком (3×3)");
                }
            }
        }
        if(controller==null || ports!=1 || outputs!=1 || saws!=1 || cells!=9)
            throw new IllegalArgumentException("Нужны контроллер лесопилки, один электропорт, выходной шлюз и пила 3×3");
        // Older saved blueprints contain only the casing ID. Bake their connections
        // bottom-up so the creative preview, projection and placed blocks agree.
        var sorted = new TreeMap<>(blocks);
        List<Part> parts = new ArrayList<>(sorted.size());
        for (var entry : sorted.entrySet()) {
            var state = entry.getValue();
            if (state.getBlock() instanceof BiotechBlock casing) {
                state = casing.connected(state, entry.getKey(), sorted::get);
                entry.setValue(state);
            } else if (state.is(Sawmill.SAW.get())) {
                state = state.setValue(CircularSaw.MOVING, false);
            }
            parts.add(new Part(entry.getKey(), state, Tier.I));
        }
        return new Plan(Structure.SAWMILL,Tier.I,controller,parts);
    }
}
