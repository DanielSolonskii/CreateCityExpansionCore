package com.example.examplemod.defense;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.BlueprintMaterials;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class DefensePlans {
    public static final List<Tier> TIERS=List.of(Tier.I,Tier.II,Tier.III,Tier.IV);
    private final Map<Tier,Plan> plans=new EnumMap<>(Tier.class);
    final Map<BlockPos,Part> parts=new HashMap<>();
    final BlockPos gateway, screen;
    private static volatile DefensePlans local;
    private static class BuiltIn {
        static final DefensePlans plans=load(false);
        private static DefensePlans load(boolean original){
            var sources=new EnumMap<Tier,String>(Tier.class);
            for(var tier:TIERS)try(var in=DefensePlans.class.getClassLoader().getResourceAsStream(original ? file(tier).replace("tier_", "original_") : file(tier))){
                sources.put(tier,new String(Objects.requireNonNull(in).readAllBytes(),StandardCharsets.UTF_8));
            }catch(Exception e){throw new IllegalStateException(file(tier),e);}
            return new DefensePlans(sources);
        }
    }
    private static class Original {
        static final DefensePlans plans=BuiltIn.load(true);
    }
    public static Plan forAssembly(Tier tier, boolean original){
        return original && local==null ? Original.plans.plan(tier) : current().plan(tier);
    }
    public static String file(Tier tier){return "data/createcityexpansioncore/blueprints/defense/tier_"+tier.level()+".snbt";}
    public static DefensePlans current(){var override=local;return override==null?BuiltIn.plans:override;}
    public static void override(DefensePlans next){local=next;}
    public Plan plan(Tier tier){return Objects.requireNonNull(plans.get(tier));}
    public DefensePlans(Map<Tier,String> sources){
        var all=new ArrayList<Part>();
        for(var tier:TIERS){
            Map<BlockPos,BlockState> layer;
            try{layer=MineBlueprints.decode(sources.get(tier));}catch(Exception e){throw new IllegalArgumentException("Invalid defense blueprint "+tier,e);}
            if(layer.isEmpty())throw new IllegalArgumentException("Empty defense tier "+tier);
            for(var e:new TreeMap<>(layer).entrySet()){
                var part=new Part(e.getKey(),e.getValue(),tier);
                if(parts.putIfAbsent(e.getKey(),part)!=null)throw new IllegalArgumentException("Overlapping defense tiers at "+e.getKey());
                all.add(part);
            }
            plans.put(tier,new Plan(Structure.DEFENSE,tier,BlockPos.ZERO,all));
        }
        if(!BlockPos.ZERO.equals(unique(DefenseBattery.CONTROLLER.get())))throw new IllegalArgumentException("Battery controller must be the anchor");
        gateway=unique(CreateCityExpansionCore.MINE_GATEWAY.get());
        screen=unique(CreateCityExpansionCore.TECHNICAL_SCREEN.get());
        if(screen.distManhattan(gateway)!=1)throw new IllegalArgumentException("Place technical screen beside gateway");
    }
    private BlockPos unique(net.minecraft.world.level.block.Block block){
        var cells=parts.values().stream().filter(p->p.state().is(block)).toList();
        if(cells.size()!=1 || cells.getFirst().addedIn()!=Tier.I)throw new IllegalArgumentException("Expected one "+block+" in tier I");
        return cells.getFirst().position();
    }
    public String additions(Tier tier,Map<BlockPos,BlockState> captured){
        var next=new HashMap<>(captured);
        if(tier!=Tier.I)for(var part:plan(TIERS.get(tier.ordinal()-1)).parts()){
            var existing=next.remove(part.position());
            if(existing==null || !BlueprintMaterials.matchesState(part.state(),existing))
                throw new IllegalArgumentException("Предыдущий тир отличается у "+part.position().toShortString());
        }
        return MineBlueprints.encode(next);
    }
    BlockPos world(BlockPos local,BlockPos anchor,net.minecraft.core.Direction facing){
        return plan(Tier.I).worldPosition(local,anchor,facing);
    }
}
