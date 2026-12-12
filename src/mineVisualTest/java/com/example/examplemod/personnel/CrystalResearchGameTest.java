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
public final class CrystalResearchGameTest {
    @GameTest(template="auger_empty")
    public static void engineerCrystal(GameTestHelper h) {
        var city = new City(UUID.randomUUID(),"Crystal",UUID.randomUUID(),BlockPos.ZERO);
        var data = new CityResearch();
        String id = Personnel.ID + ":crystallizer_1";
        data.toggle(city,id,"Инженер");
        h.assertTrue(data.active(city,"Инженер") == null,"Level one locked");
        city.setLevel(2);
        data.toggle(city,id,"Инженер");
        var project = data.active(city,"Инженер");
        h.assertTrue(project != null && project.recipe.structure() == Structure.CRYSTALLIZER,"Engineer at level two");
        var stock = new SimpleContainer(54);
        for (var row : project.recipe.materials()) {
            for (int left = row.count(); left > 0; left -= 64)
                stock.addItem(new ItemStack(row.type(),Math.min(64,left)));
        }
        project.advance(stock,57599);
        h.assertTrue(project.spent < project.total,"48 minutes required");
        project.advance(stock,1);
        h.assertTrue(stock.isEmpty() && project.spent == 360,"Research material totals");
        // The current survival city project caps out at II. Exercise the future level
        // with an isolated fixture while retaining the production research checks.
        class TestCity extends City {
            int level, unlocked;
            TestCity() { super(UUID.randomUUID(),"Research",UUID.randomUUID(),BlockPos.ZERO); }
            @Override public int getLevel() { return level; }
            @Override public int getUnlockedBlueprintTier(Structure type) {
                return type == Structure.CRYSTALLIZER ? unlocked : super.getUnlockedBlueprintTier(type);
            }
        }
        var target = new TestCity();
        for (int i = 1; i <= 4; i++) {
            int required = i <= 2 ? 2 : 3;
            String key = Personnel.ID + ":crystallizer_" + i;
            var stages = new CityResearch();
            target.level = required-1;
            stages.toggle(target,key,"Инженер");
            h.assertTrue(stages.active(target,"Инженер")==null,"City gate "+i);
            target.level = required;
            stages.toggle(target,key,"Инженер");
            var current = stages.active(target,"Инженер");
            h.assertTrue(current!=null && current.recipe.tier()==i,"Unlock "+i);
            int ticks = (32 + i*16)*1200;
            for (var row : current.recipe.materials()) {
                for (int left=row.count();left>0;left-=64)
                    stock.addItem(new ItemStack(row.type(),Math.min(64,left)));
            }
            current.advance(stock,ticks-1);
            h.assertTrue(current.spent<current.total,"Duration "+i);
            current.advance(stock,1);
            h.assertTrue(stock.isEmpty() && current.spent==current.total,"Finish "+i);
            target.unlocked = i;
        }
        h.succeed();
    }
}
