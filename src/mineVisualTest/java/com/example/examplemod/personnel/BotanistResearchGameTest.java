package com.example.examplemod.personnel;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;
@net.neoforged.neoforge.gametest.GameTestHolder(Personnel.ID)
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class BotanistResearchGameTest {
    @GameTest(template="auger_empty")
    public static void mixedLogs(GameTestHelper h){
        var r=ResearchCatalog.recipes.get(Personnel.ID+":sawmill_1");
        var p=new CityResearch.Project(r);p.active=true;
        var box=new SimpleContainer(12);
        box.setItem(0,new ItemStack(Items.OAK_LOG,25));box.setItem(1,new ItemStack(Items.BIRCH_LOG,39));
        for(int i=1;i<4;i++)box.setItem(i+1,new ItemStack(r.materials().get(i).type(),r.materials().get(i).count()));
        h.assertTrue(r.profession().equals("Ботаник") && r.ticks()==28800 && p.stock(box,0)==64,"Mixed log basket");
        p.advance(box,28799);h.assertTrue(p.spent<p.total,"Research finishes on time");
        p.advance(box,1);h.assertTrue(p.spent==168 && box.isEmpty(),"All four ingredients consumed");
        h.succeed();
    }
}
