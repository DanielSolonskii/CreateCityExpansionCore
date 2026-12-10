package com.example.examplemod.sawmill;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder(Sawmill.ID)
@PrefixGameTestTemplate(false)
public final class GreenhouseGameTest {
    @GameTest(template="auger_empty")
    public static void greenhouseUpgrades(GameTestHelper helper) {
        Plan previous=null;
        for(var tier:java.util.List.of(Tier.I,Tier.II,Tier.III)){
            var plan=BlueprintCatalog.plan(Structure.SAWMILL,tier);
            var gateway=CreateCityExpansionCore.MINE_GATEWAY.get().asItem();
            helper.assertTrue(plan.materials(false).get(gateway)==tier.level(),"One output per tier");
            helper.assertTrue(plan.materials(true).get(gateway)==1,"Only one new output per upgrade");
            if(previous!=null){
                helper.assertTrue(plan.parts().containsAll(previous.parts()),"Keep the existing dome intact");
                Greenhouse.locate(plan,tier.level()-2);
            }
            previous=plan;
        }
        helper.succeed();
    }

    @GameTest(template="auger_empty")
    public static void independentSelection(GameTestHelper helper) {
        var registry=helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        var ocean=DomeCrop.options(registry.getHolderOrThrow(Biomes.OCEAN));
        var reef=DomeCrop.options(registry.getHolderOrThrow(Biomes.WARM_OCEAN));
        helper.assertTrue(reef.size()==17,"Each live coral, fan and block must be selectable");
        var first=new Greenhouse();
        var second=new Greenhouse();
        first.cycle(ocean,null,1);
        second.cycle(ocean,first.selected,1);
        first.cycle(ocean,second.selected,-1);
        helper.assertTrue(!first.selected.equals(second.selected),"Cannot duplicate the other line");
        first.cycle(ocean,null,0);
        var restored=new Greenhouse();
        restored.load(first.save());
        helper.assertTrue(restored.save().equals(first.save()),"Keep pause and selection on reload");
        restored.cycle(reef,null,-1);
        helper.assertTrue(restored.selected.equals(reef.getLast().item()),"Reverse from unavailable crop");
        helper.succeed();
    }
}
