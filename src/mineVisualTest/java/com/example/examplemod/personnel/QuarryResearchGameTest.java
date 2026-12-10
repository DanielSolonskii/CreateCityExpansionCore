package com.example.examplemod.personnel;

import com.example.examplemod.city.City;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.UUID;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class QuarryResearchGameTest {
    @GameTest(template="auger_empty")
    public static void engineerQuarry(GameTestHelper h){
        var city=new City(UUID.randomUUID(),"Research",UUID.randomUUID(),BlockPos.ZERO);
        var data=new CityResearch();
        String id=Personnel.ID+":quarry_1";
        data.toggle(city,id,"Инженер");
        var project=data.active(city,"Инженер");
        h.assertTrue(project!=null && project.recipe.structure()==Structure.QUARRY && project.recipe.requiredCityLevel()==1,"Engineer offers Quarry I to level one city");
        var stock=new SimpleContainer(4);
        for(int i=0;i<project.recipe.materials().size();i++){
            var row=project.recipe.materials().get(i);stock.setItem(i,new ItemStack(row.type(),row.count()));
        }
        project.advance(stock,38399);h.assertTrue(project.spent<project.total,"Research lasts 32 minutes");
        project.advance(stock,1);h.assertTrue(project.spent==104 && stock.isEmpty(),"All plates, drills and polished andesite consumed");
        h.succeed();
    }
}
