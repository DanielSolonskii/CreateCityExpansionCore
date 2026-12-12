package com.example.examplemod.personnel;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;
@net.neoforged.neoforge.gametest.GameTestHolder(Personnel.ID)
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class BotanistResearchGameTest {
    @GameTest(template="auger_empty")
    public static void cityLevelAtStart(GameTestHelper h){
        var catalog=ResearchCatalog.recipes;
        var mine=catalog.get(Personnel.ID+":mine_1");
        var dome=catalog.get(Personnel.ID+":sawmill_1");
        h.assertTrue(mine.requiredCityLevel()==1 && dome.requiredCityLevel()==1,"Both tier-one projects require city level one");
        var city=new com.example.examplemod.city.City(java.util.UUID.randomUUID(),"Research test",
                java.util.UUID.randomUUID(),h.absolutePos(net.minecraft.core.BlockPos.ZERO));
        var data=new CityResearch();
        String id=Personnel.ID+":sawmill_1";
        data.toggle(city,id,dome.profession());
        h.assertTrue(data.active(city,dome.profession())!=null,"City level one can start Biodome I");

        var advanced=new ResearchCatalog.Recipe(dome.profession(),dome.structure(),dome.tier(),dome.title(),
                dome.description(),dome.workstation(),dome.ticks(),dome.materials(),2);
        data=new CityResearch();
        try{
            ResearchCatalog.recipes=java.util.Map.of(id,advanced);
            data.toggle(city,id,dome.profession());
            h.assertTrue(data.projects(city).isEmpty(),"Below-level city cannot create a project");
            city.setLevel(2);
            data.toggle(city,id,dome.profession());
            h.assertTrue(data.active(city,dome.profession())!=null,"Required city level unlocks start");
            city.setLevel(1);
            data.toggle(city,id,dome.profession());
            h.assertTrue(data.active(city,dome.profession())==null,"Existing project can be paused");
            data.toggle(city,id,dome.profession());
            h.assertTrue(data.active(city,dome.profession())!=null,"Existing project can resume below the required level");
        }finally{
            ResearchCatalog.recipes=catalog;
        }
        h.succeed();
    }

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
