package com.example.examplemod.personnel;

import com.example.examplemod.city.*;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.UUID;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class CityGrowthGameTest {
    @GameTest(template="auger_empty")
    public static void plotsAndProjects(GameTestHelper h){
        var m=new CityManager();
        var owner=UUID.randomUUID();
        var city=m.createCity("Growth",owner,BlockPos.ZERO);
        var dim=city.getPylonDimension();
        for(int level=1;level<=3;level++){
            city.setLevel(level);
            int cap=new int[]{25,49,100}[level-1];
            h.assertTrue(city.plotLimit()==cap,"plot progression");
            for(int i=city.getClaimedPlotCount();i<cap;i++)
                h.assertTrue(m.claimPlot(city,CityPlot.at(dim,i*50,0),owner)==CityClaimResult.CLAIMED,"claim "+i);
            h.assertTrue(m.claimPlot(city,CityPlot.at(dim,cap*50,0),owner)==CityClaimResult.LIMIT_REACHED,"limit "+cap);
        }
        for(int i=0;i<80;i++)h.assertTrue(city.addProject(new CityProject(UUID.randomUUID(),city.getId(),
                CityProjectType.INDUSTRIAL_MINE,dim,new BlockPos(i,0,0),owner,dim,dim,1)),"project "+i);
        var registry=h.getLevel().registryAccess();
        var copy=CityManager.load(m.save(new CompoundTag(),registry),registry).getCity(city.getId());
        h.assertTrue(copy.getLevel()==3 && copy.getClaimedPlotCount()==100 && copy.getProjects().size()==80,"persist all projects, level and claims");
        h.succeed();
    }
    private static CompoundTag site(String kind,String product,double rate){
        var s=new CompoundTag();s.putString("kind",kind);s.putString("product",product);s.putDouble("rate",rate);
        s.putBoolean("valid",true);s.putInt("tier",1);return s;
    }
    @GameTest(template="auger_empty")
    public static void mixedDeliveries(GameTestHelper h){
        var l=h.getLevel();var id=UUID.randomUUID();
        var stock=new SimpleContainer(54);
        var order=site("AGROLAB","",0);
        order.put("rows",GrowthDelivery.targets(l,id,order));
        stock.setItem(53,new ItemStack(Items.WHEAT,10));stock.setItem(0,new ItemStack(Items.CARROT,20));
        GrowthDelivery.supply(order,stock,null,false);
        h.assertTrue(stock.countItem(Items.WHEAT)==10,"preview cannot consume");
        GrowthDelivery.supply(order,stock,null,true);
        var rows=order.getList("rows",10);
        for(var row:rows)h.assertTrue(((CompoundTag)row).getInt("used")==40,"shared weighted credit");
        var fish=site("FISHERY","minecraft:cod",32);
        fish.put("rows",GrowthDelivery.targets(l,id,fish));
        var row=fish.getList("rows",10).getCompound(0);
        h.assertTrue(row.getInt("need")==19200,"10 hours of cod");
        row.putInt("used",19195);
        stock.setItem(53,new ItemStack(Items.COD,4));stock.setItem(0,new ItemStack(Items.COD,20));
        GrowthDelivery.supply(fish,stock,null,true);
        h.assertTrue(stock.getItem(53).isEmpty() && stock.countItem(Items.COD)==19 && GrowthDelivery.percent(fish)==100,"last slots first, no surplus");
        var quarry=site("QUARRY","",0);
        quarry.put("rows",GrowthDelivery.targets(l,id,quarry));
        stock.setItem(53,new ItemStack(Items.STONE,64));
        GrowthDelivery.supply(quarry,stock,null,true);
        var first=quarry.getList("rows",10).getCompound(0);
        h.assertTrue(first.getInt("used")*600==first.getInt("need"),"one minute of quarry production");
        var project=new CityResearch.Project(ResearchCatalog.recipes.get(Personnel.ID+":quarry_1"));
        var ingredient=project.recipe.materials().get(0);
        stock.setItem(53,new ItemStack(ingredient.type(),Math.min(64,ingredient.count())));
        h.assertTrue(GrowthDelivery.available(stock,project)[53]==0,"research has priority");
        h.succeed();
    }
    @GameTest(template="auger_empty")
    public static void cityPrograms(GameTestHelper h){
        var l=h.getLevel();
        var player=new ServerPlayer(l.getServer(),l,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GrowthTest"),ClientInformation.createDefault());
        var m=new CityManager();var pos=new BlockPos(900001,70,900001);
        var city=m.createCity("Growth",player.getUUID(),l.dimension().location(),pos);
        var tag=new CompoundTag();var towns=new CompoundTag();tag.put("towns",towns);
        var town=new CompoundTag();towns.put(city.getId().toString(),town);
        var sites=new CompoundTag();town.put("sites",sites);
        for(var kind:new Structure[]{Structure.MINE,Structure.SAWMILL,Structure.POULTRY,Structure.CRYSTALLIZER}){
            m.unlockBlueprintTier(city.getId(),kind,Tier.I);
            var site=site(kind.name(),"minecraft:stone",1);
            site.putString("id",kind.name());site.putString("dim",l.dimension().location().toString());
            site.putLong("pos",pos.asLong());sites.put(kind.name(),site);
        }
        var data=CityGrowth.load(tag,l.registryAccess());
        data.action(player,city,"select","MINE");data.action(player,city,"select","SAWMILL");
        var orders=town.getCompound("orders");
        h.assertTrue(CityGrowth.active(orders)==1,"one direction for second level");
        var row=orders.getCompound("MINE").getList("rows",10).getCompound(0);
        row.putInt("used",600);
        data.action(player,city,"cancel","MINE");
        h.assertTrue(!data.ready(l,city),"cancel");
        data.action(player,city,"select","MINE");
        h.assertTrue(data.ready(l,city),"resume keeps delivery");
        data.action(player,city,"finish","");
        h.assertTrue(city.getLevel()==2 && !l.hasChunkAt(pos),"promotion does not load chunks");
        for(String kind:new String[]{"MINE","SAWMILL","POULTRY"}){
            data.action(player,city,"select",kind);
            var order=town.getCompound("orders").getCompound(kind);
            h.assertTrue(GrowthDelivery.percent(order)==0,"new stage starts empty");
            fill(order);
        }
        h.assertTrue(!data.ready(l,city),"advanced direction required");
        data.action(player,city,"cancel","POULTRY");data.action(player,city,"select","CRYSTALLIZER");
        fill(town.getCompound("orders").getCompound("CRYSTALLIZER"));
        h.assertTrue(data.ready(l,city),"level II technology qualifies");
        sites.getCompound("MINE").putBoolean("valid",false);
        h.assertTrue(!data.ready(l,city),"broken production pauses completion");
        sites.getCompound("MINE").putBoolean("valid",true);
        var saved=CityGrowth.load(data.save(new CompoundTag(),l.registryAccess()),l.registryAccess());
        saved.action(player,city,"finish","");
        h.assertTrue(city.getLevel()==3,"third level after reload");
        h.succeed();
    }
    @GameTest(template="auger_empty")
    public static void cabinetDelivery(GameTestHelper h){
        var l=h.getLevel();
        var owner=new ServerPlayer(l.getServer(),l,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GrowthOwner"),ClientInformation.createDefault());
        var member=h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var m=CityManager.get(l.getServer().overworld());
        var remote=h.absolutePos(new BlockPos(11000,70,0));
        var city=m.createCity("Supply",owner.getUUID(),l.dimension().location(),remote);
        try{
            city.addMember(member.getUUID());
            m.unlockBlueprintTier(city.getId(),Structure.MINE,Tier.I);
            var floor=h.absolutePos(new BlockPos(2,95,2));
            var base=floor.above().east(2);
            var stone=net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            l.setBlockAndUpdate(floor,stone);l.setBlockAndUpdate(base.below(),stone);
            l.setBlockAndUpdate(floor.above().west(),StaffWorkBlocks.TEST_BENCH.get().defaultBlockState());
            l.setBlockAndUpdate(floor.above().north(),StaffWorkBlocks.COMPUTER.get().defaultBlockState());
            var block=StaffWorkBlocks.CABINET.get();
            l.setBlockAndUpdate(base,block.defaultBlockState());
            block.setPlacedBy(l,base,block.defaultBlockState(),null,block.asItem().getDefaultInstance());
            var hit=new net.minecraft.world.phys.BlockHitResult(floor.getCenter(),net.minecraft.core.Direction.UP,floor,false);
            var terminal=Personnel.TERMINAL.get();
            h.assertTrue(terminal.useOn(new net.minecraft.world.item.context.UseOnContext(l,member,net.minecraft.world.InteractionHand.MAIN_HAND,terminal.getDefaultInstance(),hit)).consumesAction(),"NPC placement");
            var plate=(CabinetPlate)l.getBlockEntity(base);
            var tag=new CompoundTag();var towns=new CompoundTag();tag.put("towns",towns);
            var town=new CompoundTag();towns.put(city.getId().toString(),town);
            var sites=new CompoundTag();town.put("sites",sites);
            var site=site("MINE","minecraft:iron_ore",1);
            site.putString("id","mine");site.putString("dim",l.dimension().location().toString());
            site.putLong("pos",remote.asLong());sites.put("mine",site);
            var data=CityGrowth.load(tag,l.registryAccess());
            data.action(owner,city,"select","mine");
            plate.setItem(53,new ItemStack(Items.IRON_ORE,10));
            data.cabinet(l,plate,null,-1);
            h.assertTrue(plate.countItem(Items.IRON_ORE)==10,"automatic submission is opt-in");
            var panel=data.cabinet(l,plate,owner,0);
            h.assertTrue(panel.size()==1,"engineer has a program");
            int button=panel.getCompound(0).getInt("button");
            data.cabinet(l,plate,owner,button);
            h.assertTrue(plate.isEmpty(),"manual submission from last slot");
            data.cabinet(l,plate,owner,button+1);
            plate.setItem(0,new ItemStack(Items.IRON_ORE,8));
            data.cabinet(l,plate,null,-1);
            h.assertTrue(plate.isEmpty() && town.getCompound("orders").getCompound("MINE").getList("rows",10).getCompound(0).getInt("used")==18,"automatic submission from display slot");
            l.getEntitiesOfClass(StaffNpc.class,new net.minecraft.world.phys.AABB(floor.above())).forEach(StaffNpc::discard);
        }finally{m.removeCityByOwner(owner.getUUID());}
        h.succeed();
    }
    private static void fill(CompoundTag order){
        for(var t:order.getList("rows",10)){var row=(CompoundTag)t;row.putInt("used",row.getInt("need"));}
    }
}
