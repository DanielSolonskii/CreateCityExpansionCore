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
    private static final Map<Tier,Plan> plans = new EnumMap<>(Tier.class);
    public static String file(Tier tier){return FILE.replace("tier_1","tier_"+tier.level());}
    public static Plan current(){return current(Tier.I);}
    public static synchronized Plan current(Tier tier){
        return load(tier, plans, file(tier));
    }
    private static final Map<Tier,Plan> original = new EnumMap<>(Tier.class);
    static synchronized Plan legacy(Tier tier){
        return load(tier, original, file(tier).replace("/sawmill/", "/sawmill_legacy/"));
    }
    private static Plan load(Tier tier, Map<Tier,Plan> plans, String path){
        if(!plans.containsKey(tier)){
            try(var in=SawmillPlan.class.getClassLoader().getResourceAsStream(path)){
                plans.put(tier,from(MineBlueprints.decode(new String(Objects.requireNonNull(in).readAllBytes(),StandardCharsets.UTF_8)),tier));
            }catch(Exception e){throw new IllegalStateException("Cannot read "+path,e);}
        }
        return plans.get(tier);
    }
    public static synchronized void override(Plan value){
        if(value==null)plans.clear();
        else plans.put(value.tier(),value);
    }
    public static Plan from(Map<BlockPos,BlockState> blocks){return from(blocks,Tier.I);}
    public static Plan from(Map<BlockPos,BlockState> blocks,Tier tier){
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
        if(controller==null || ports!=1 || outputs!=tier.level() || saws!=1 || cells!=9)
            throw new IllegalArgumentException("Нужны контроллер биокупола, один электропорт, шлюзов: "+tier.level()+" и пила 3×3");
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
            int dx = entry.getKey().getX()-controller.getX();
            Tier added = tier.level()>=2 && dx < -5 ? Tier.II : tier==Tier.III && dx > 5 ? Tier.III : Tier.I;
            parts.add(new Part(entry.getKey(), state, added));
        }
        var result = new Plan(Structure.SAWMILL,tier,controller,parts);
        for(int i=0;i<tier.level()-1;i++) Greenhouse.locate(result,i);
        return result;
    }
}
