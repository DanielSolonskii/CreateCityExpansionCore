package com.example.examplemod.climate;

import com.example.examplemod.multiblock.BlueprintMaterials;
import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.machine.MachineDisplayBlock;
import com.example.examplemod.machine.MachineDisplaySource;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.charset.StandardCharsets;
import java.util.*;

public final class ClimateBlueprints {
    public static final List<Tier> TIERS=List.of(Tier.I,Tier.II,Tier.III);
    private static volatile Map<Tier,Plan> local;
    private static class BuiltIn {
        static final Map<Tier,Plan> PLANS=load();
        private static Map<Tier,Plan> load(){
            var sources=new EnumMap<Tier,String>(Tier.class);
            for(var tier:TIERS)try(var in=ClimateBlueprints.class.getClassLoader().getResourceAsStream(file(tier))){
                sources.put(tier,new String(Objects.requireNonNull(in).readAllBytes(),StandardCharsets.UTF_8));
            }catch(Exception e){throw new IllegalStateException(file(tier),e);}
            return parse(sources);
        }
    }
    public static String file(Tier tier){return "data/createcityexpansioncore/blueprints/climate/tier_"+tier.level()+".snbt";}
    public static Plan current(Tier tier){
        var plans=local;
        return Objects.requireNonNull((plans==null?BuiltIn.PLANS:plans).get(tier));
    }
    public static void override(Map<Tier,Plan> plans){local=plans;}

    public static Map<Tier,Plan> parse(Map<Tier,String> sources){
        var plans=new EnumMap<Tier,Plan>(Tier.class);
        var states=new TreeMap<BlockPos,BlockState>();
        var parts=new ArrayList<Part>();
        for(var tier:TIERS){
            Map<BlockPos,BlockState> additions;
            try{additions=MineBlueprints.decode(sources.get(tier));}
            catch(Exception e){throw new IllegalArgumentException("Некорректный чертёж станции "+tier,e);}
            if(additions.isEmpty())throw new IllegalArgumentException("Тир "+tier+" должен добавлять блоки");
            for(var entry:new TreeMap<>(additions).entrySet()){
                if(states.putIfAbsent(entry.getKey(),entry.getValue())!=null)
                    throw new IllegalArgumentException("Пересечение тиров у "+entry.getKey().toShortString());
                parts.add(new Part(entry.getKey(),entry.getValue(),tier));
            }
            var ports=states.entrySet().stream().filter(e->e.getValue().is(CreateCityExpansionCore.MINE_POWER_PORT.get())).toList();
            var origin=states.get(BlockPos.ZERO);
            if(origin==null || !origin.is(ClimateStation.CONTROLLER.get())
                    || states.values().stream().filter(s->s.is(ClimateStation.CONTROLLER.get())).count()!=1
                    || ports.size()!=1 || states.values().stream().filter(s->s.is(CreateCityExpansionCore.TECHNICAL_SCREEN.get())).count()!=1
                    || MachineDisplayBlock.adjacentDisplay(ports.getFirst().getKey(), MachineDisplaySource.Role.ENERGY, states::get)==null)
                throw new IllegalArgumentException("Нужны контроллер станции, один энергопорт и энергетический экран рядом с портом");
            plans.put(tier,new Plan(Structure.CLIMATE,tier,BlockPos.ZERO,parts));
        }
        return Map.copyOf(plans);
    }
    public static String additions(Tier tier, Map<BlockPos,BlockState> capture, Map<Tier,Plan> plans){
        var blocks=new HashMap<>(capture);
        if(tier!=Tier.I)for(var part:plans.get(TIERS.get(tier.ordinal()-1)).parts()){
            var actual=blocks.remove(part.position());
            if(actual==null || !BlueprintMaterials.matchesState(part.state(), actual))
                throw new IllegalArgumentException("Предыдущий тир отличается у "+part.position().toShortString());
        }
        return MineBlueprints.encode(blocks);
    }
}
