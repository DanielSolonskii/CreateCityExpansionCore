package com.example.examplemod.personnel;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityProject;
import com.example.examplemod.city.CityProjectType;
import com.example.examplemod.estate.Estate;
import com.example.examplemod.estate.EstateManager;
import com.example.examplemod.machine.MachineTelemetry;
import com.example.examplemod.mine.MineControllerBlockEntity;
import com.example.examplemod.mine.MineOutputMapping;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllRecipeTypes;
import com.simibubi.create.content.kinetics.fan.processing.SplashingRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Set;
import java.util.UUID;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class ZincMineGameTest {
    @GameTest(template="auger_empty")
    public static void switchCancelledMineAndDeliverZinc(GameTestHelper h) {
        var level=h.getLevel();
        checkConcentrates(h);
        var owner=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"ZincTest"),ClientInformation.createDefault());
        var manager=new CityManager();
        var pos=new BlockPos(900001,70,900001);
        var city=manager.createCity("Zinc",owner.getUUID(),level.dimension().location(),pos);
        manager.unlockBlueprintTier(city.getId(),Structure.MINE,Tier.I);
        var root=new CompoundTag();
        var towns=new CompoundTag();
        var town=new CompoundTag();
        var sites=new CompoundTag();
        root.put("towns",towns);
        towns.put(city.getId().toString(),town);
        town.put("sites",sites);
        for(String ore:new String[]{"iron","zinc"}){
            var site=new CompoundTag();
            site.putString("kind","MINE");
            site.putString("id",ore);
            site.putString("dim",level.dimension().location().toString());
            var controller=pos.east(sites.size());
            h.assertTrue(manager.addProject(city,mineProject(city,controller,ore)),"Register local "+ore+" project");
            site.putLong("pos",controller.asLong());
            site.putUUID("owner",city.getId());
            site.putUUID("token",UUID.randomUUID());
            site.putInt("tier",1);
            site.putBoolean("valid",true);
            site.putDouble("rate",1);
            var output=MineOutputMapping.outputItem(Personnel.id(ore)).orElseThrow();
            site.putString("product",BuiltInRegistries.ITEM.getKey(output).toString());
            sites.put(ore,site);
        }
        var growth=CityGrowth.load(root,level.registryAccess());
        growth.action(owner,city,"select","iron");
        var orders=town.getCompound("orders");
        h.assertTrue(orders.getCompound("MINE").getBoolean("active"),"iron order started");
        growth.action(owner,city,"cancel","MINE");
        var cards=growth.view(owner,city).getList("cards",10);
        var card=cards.stream().map(CompoundTag.class::cast).filter(c->c.getString("id").equals("zinc")).findFirst().orElseThrow();
        h.assertTrue(card.getString("reason").isEmpty() && card.getList("rows",10).getCompound(0).getString("item").equals("createcityexpansioncore:zinc_concentrate"),
                "cancelled empty iron order must not block or override the zinc offer");
        growth.action(owner,city,"select","zinc");
        var order=orders.getCompound("MINE");
        var zinc=MineOutputMapping.outputItem(Personnel.id("zinc")).orElseThrow();
        var stock=new SimpleContainer(new ItemStack(Items.RAW_IRON),new ItemStack(zinc));
        GrowthDelivery.supply(order,stock,null,true);
        h.assertTrue(stock.countItem(zinc)==0 && stock.countItem(Items.RAW_IRON)==1 && GrowthDelivery.percent(order)==0,
                "only zinc concentrate should be credited, even below one percent");
        growth.action(owner,city,"cancel","MINE");
        growth.action(owner,city,"select","iron");
        h.assertTrue(!orders.getCompound("MINE").getBoolean("active"),"one delivered item locks the product");
        growth.action(owner,city,"select","zinc");
        var resumed=orders.getCompound("MINE");
        var row=resumed.getList("rows",10).getCompound(0);
        h.assertTrue(row.getInt("used")==1,"resume must keep the original zinc credit");
        int need=row.getInt("need");
        var delivery=new SimpleContainer((need+63)/64);
        for(int i=0;i<delivery.getContainerSize();i++)delivery.setItem(i,new ItemStack(zinc,Math.min(64,need-i*64)));
        GrowthDelivery.supply(resumed,delivery,null,true);
        h.assertTrue(delivery.countItem(zinc)==1 && growth.ready(level,city),"exact credit completes the upgrade and leaves surplus");
        // Legacy save: T2 order on a controller upgraded to T3.
        manager.unlockBlueprintTier(city.getId(),Structure.MINE,Tier.II);
        manager.unlockBlueprintTier(city.getId(),Structure.MINE,Tier.III);
        resumed.putInt("tier",2);
        sites.getCompound("zinc").putInt("tier",3);
        row.putInt("used",need-1);
        growth.action(owner,city,"select","zinc#3");
        h.assertTrue(orders.getCompound("MINE")==resumed,"cannot skip the last delivery");
        row.putInt("used",need);
        var upgrade=growth.view(owner,city).getList("cards",10).stream().map(CompoundTag.class::cast)
                .filter(c->c.getString("id").equals("zinc#3")).findFirst().orElseThrow();
        h.assertTrue(upgrade.getString("reason").isEmpty() && !upgrade.getBoolean("active"),"offer T3 at full slot count "+upgrade);
        growth.action(owner,city,"select","zinc#3");
        var third=orders.getCompound("MINE");
        h.assertTrue(third.getInt("tier")==3 && GrowthDelivery.percent(third)==0,"T3 requires fresh deliveries");
        growth.action(owner,city,"cancel","MINE");
        growth.action(owner,city,"select","zinc#2");
        h.assertTrue(growth.ready(level,city),"empty cancelled T3 preserves completed T2");
        growth.action(owner,city,"select","zinc#3");
        GrowthDelivery.supply(orders.getCompound("MINE"),new SimpleContainer(new ItemStack(zinc,7)),null,true);
        var oldSave=growth.save(new CompoundTag(),level.registryAccess());
        var oldTown=oldSave.getCompound("towns").getCompound(city.getId().toString());
        oldTown.getCompound("sites").getCompound("zinc").putString("product","create:raw_zinc");
        var oldOrder=oldTown.getCompound("orders").getCompound("MINE");
        for(var tier:new CompoundTag[]{oldOrder,oldOrder.getCompound("savedTiers").getCompound("2")}){
            tier.putString("product","create:raw_zinc");
            tier.getList("rows",10).getCompound(0).putString("item","create:raw_zinc");
        }
        var reloaded=CityGrowth.load(oldSave,level.registryAccess());
        h.assertTrue(reloaded.isDirty() && oldOrder.getCompound("savedTiers").getCompound("2")
                .getList("rows",10).getCompound(0).getString("item").equals("createcityexpansioncore:zinc_concentrate"),
                "Migrate raw zinc in saved tiers");
        reloaded.action(owner,city,"select","zinc#2");
        h.assertTrue(reloaded.ready(level,city) && mineCard(reloaded,owner,city).getInt("tier")==2,"restore T2 after reload");
        reloaded.action(owner,city,"select","zinc#3");
        var migrated=mineCard(reloaded,owner,city).getList("rows",10).getCompound(0);
        h.assertTrue(migrated.getInt("used")==7 && migrated.getString("item").equals("createcityexpansioncore:zinc_concentrate"),
                "resume partial T3 without duplicating T2");
        deliverThroughEngineer(h,owner,zinc);
        checkControllerReload(h,owner,zinc);
        h.succeed();
    }

    private static void checkConcentrates(GameTestHelper h) {
        var level=h.getLevel();
        var recipes=level.getRecipeManager();
        for(String metal:new String[]{"iron","copper","gold","zinc"}){
            var output=MineOutputMapping.outputItem(Personnel.id(metal)).orElseThrow();
            h.assertTrue(BuiltInRegistries.ITEM.getKey(output).equals(Personnel.id(metal+"_concentrate")),
                    "Expected mine concentrate for "+metal);
            var input=new SingleRecipeInput(new ItemStack(output));
            h.assertTrue(AllRecipeTypes.CRUSHING.find(input,level).isEmpty() && AllRecipeTypes.MILLING.find(input,level).isEmpty(),
                    "Mine output must skip Create ore crushing for "+metal);
            var ingot=ResourceLocation.parse((metal.equals("zinc")?"create:":"minecraft:")+metal+"_ingot");
            var smelting=recipes.getRecipeFor(RecipeType.SMELTING,input,level).orElseThrow().value();
            var blasting=recipes.getRecipeFor(RecipeType.BLASTING,input,level).orElseThrow().value();
            for(var recipe:java.util.List.of(smelting,blasting)){
                var result=recipe.getResultItem(level.registryAccess());
                h.assertTrue(recipe.getExperience()==0 && result.getCount()==1 && BuiltInRegistries.ITEM.getKey(result.getItem()).equals(ingot),
                        "Expected one ingot without furnace XP for "+metal);
            }
            var wash=AllRecipeTypes.SPLASHING.<SingleRecipeInput,SplashingRecipe>find(input,level).orElseThrow().value();
            var washed=wash.getRollableResultsAsItemStacks();
            h.assertTrue(washed.getFirst().getCount()==9 && washed.stream().noneMatch(stack ->
                    BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals("create:experience_nugget")),
                    "Washing concentrate must yield nine nuggets without XP for "+metal);
        }
        h.assertTrue(AllRecipeTypes.CRUSHING.find(new SingleRecipeInput(new ItemStack(Items.RAW_IRON)),level).isPresent(),
                "Normal ore should keep its Create recipe");
        for(String path:new String[]{"industrial_blasting/steel_from_iron_concentrate","vat_machine_recipe/arc_furnace_steel_from_iron_concentrate"})
            h.assertTrue(recipes.byKey(Personnel.id(path)).isPresent(),"Missing steel recipe "+path);
    }

    private static void checkControllerReload(GameTestHelper h,ServerPlayer owner,Item zinc) {
        var level=h.getLevel();
        var pos=h.absolutePos(new BlockPos(2,8,2));
        var cities=new CityManager();
        var city=cities.createCity("ZincReload",owner.getUUID(),level.dimension().location(),pos);
        cities.unlockBlueprintTier(city.getId(),Structure.MINE,Tier.I);
        var project=mineProject(city,pos,"zinc");
        city.addProject(project);
        level.setBlockAndUpdate(pos,CreateCityExpansionCore.MINE_CONTROLLER.get().defaultBlockState());
        try {
            var mine=(MineControllerBlockEntity)level.getBlockEntity(pos);
            var saved=new CompoundTag();
            saved.putUUID("CityId",city.getId());
            saved.putUUID("ProjectId",project.projectId());
            saved.putString("ActiveDepositId",project.depositId().toString());
            saved.putString("SpecializedResource",project.resourceId().toString());
            saved.putBoolean("Commissioned",true);
            mine.loadWithComponents(saved,level.registryAccess());
            CityGrowth.produced(level,mine,city.getId(),"MINE",1,zinc,1);
            var growth=CityGrowth.get(level);
            var snapshot=mine.saveWithoutMetadata(level.registryAccess());
            mine.loadWithComponents(snapshot,level.registryAccess());
            h.assertTrue(mine.telemetry()==MachineTelemetry.EMPTY && mineCard(growth,owner,city).getString("reason").isEmpty(),
                    "A cold controller must keep its last verified production status");
            var broken=new CompoundTag();
            broken.putString("Message","Incomplete");
            mine.publishTelemetry(MachineTelemetry.read(broken));
            h.assertTrue(!mineCard(growth,owner,city).getString("reason").isEmpty(),"A broken mine passed the assembly check");
            mine.loadWithComponents(snapshot,level.registryAccess());
            h.assertTrue(!mineCard(growth,owner,city).getString("reason").isEmpty(),"Reloading revived a broken mine");
        } finally {
            level.removeBlock(pos,false);
        }
    }

    private static CityProject mineProject(City city,BlockPos controller,String ore) {
        return new CityProject(UUID.randomUUID(),city.getId(),CityProjectType.INDUSTRIAL_MINE,
                city.getPylonDimension(),controller,city.getOwner(),Personnel.id("test_"+ore),Personnel.id(ore),1);
    }

    private static CompoundTag mineCard(CityGrowth growth,ServerPlayer owner,City city) {
        return growth.view(owner,city).getList("cards",10).stream().map(CompoundTag.class::cast)
                .filter(c->c.getString("kind").equals("MINE")).findFirst().orElseThrow();
    }

    private static void deliverThroughEngineer(GameTestHelper h,ServerPlayer owner,Item zinc) {
        var level=h.getLevel();
        var manager=CityManager.get(level.getServer().overworld());
        var remote=h.absolutePos(new BlockPos(12000,70,0));
        var city=manager.createCity("ZincSupply",owner.getUUID(),level.dimension().location(),remote.west(1000));
        var plot=CityPlot.at(level.dimension().location(),remote);
        var estate=new Estate(UUID.randomUUID(),city.getId(),"Цинковый рудник",plot.dimension(),remote.above(),1,Set.of(plot));
        var floor=h.absolutePos(new BlockPos(2,95,2));
        var base=floor.above().east(2);
        try {
            manager.unlockBlueprintTier(city.getId(),Structure.MINE,Tier.I);
            // Register production at a remote mine. Viewing and finishing a program must not load it.
            var project=mineProject(city,remote,"zinc");
            var mine=new MineControllerBlockEntity(remote,CreateCityExpansionCore.MINE_CONTROLLER.get().defaultBlockState());
            var saved=new CompoundTag();
            saved.putUUID("CityId",city.getId());
            saved.putUUID("ProjectId",project.projectId());
            saved.putString("ActiveDepositId",project.depositId().toString());
            saved.putString("SpecializedResource",project.resourceId().toString());
            saved.putBoolean("Commissioned",true);
            mine.loadWithComponents(saved,level.registryAccess());
            h.assertTrue(mine.isCommissioned() && !level.isLoaded(remote),"Expected a saved remote zinc mine");
            CityGrowth.produced(level,mine,city.getId(),"MINE",1,zinc,16.010206309407437);
            var growth=CityGrowth.get(level);
            var card=mineCard(growth,owner,city);
            var id=card.getString("id");
            growth.action(owner,city,"select",id);
            h.assertTrue(!id.isEmpty() && !card.getString("reason").isEmpty() && growth.view(owner,city).getInt("count")==0,
                    "Unregistered mine in the wilderness was offered or selected");
            h.assertTrue(manager.addProject(city,project),"Register remote zinc mine");
            growth.action(owner,city,"select",id);
            h.assertTrue(manager.territoryAt(plot).isWilderness() && !mineCard(growth,owner,city).getString("reason").isEmpty()
                    && growth.view(owner,city).getInt("count")==0,"A project alone must not qualify a mine in the wilderness");
            var other=manager.createCity("ZincNeighbour",UUID.randomUUID(),level.dimension().location(),remote);
            h.assertTrue(other!=null,"The remote mine should be in unclaimed territory");
            try {
                growth.action(owner,city,"select",id);
                h.assertTrue(!mineCard(growth,owner,city).getString("reason").isEmpty() && growth.view(owner,city).getInt("count")==0,
                        "A city project must not permit use of another city's land");
            } finally {
                manager.removeCityByOwner(other.getOwner());
            }
            var neighbour=manager.createCity("ZincFar",UUID.randomUUID(),level.dimension().location(),remote.east(1000));
            var foreign=new Estate(UUID.randomUUID(),neighbour.getId(),"Сосед",plot.dimension(),remote.above(),1,Set.of(plot));
            try {
                h.assertTrue(manager.estates().reserve(foreign,neighbour.getOwner())==EstateManager.Reservation.OK,"Reserve foreign estate");
                growth.action(owner,city,"select",id);
                h.assertTrue(!mineCard(growth,owner,city).getString("reason").isEmpty() && growth.view(owner,city).getInt("count")==0,
                        "A city project must not permit use of another city's estate");
            } finally {
                manager.estates().release(foreign.id(),neighbour.getOwner());
                manager.removeCityByOwner(neighbour.getOwner());
            }
            h.assertTrue(manager.estates().reserve(estate,owner.getUUID())==EstateManager.Reservation.OK
                    && manager.territoryAt(plot).city()==city && !city.hasClaim(plot),"Expected an estate outside the city core");
            h.assertTrue(mineCard(growth,owner,city).getString("reason").isEmpty(),"Registered mine in own estate not offered");
            growth.action(owner,city,"select",id);
            h.assertTrue(mineCard(growth,owner,city).getBoolean("active"),"Registered mine in own estate not selected");

            var member=h.makeMockPlayer(GameType.SURVIVAL);
            city.addMember(member.getUUID());
            level.setBlockAndUpdate(floor,Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(base.below(),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(floor.above().west(),StaffWorkBlocks.TEST_BENCH.get().defaultBlockState());
            level.setBlockAndUpdate(floor.above().north(),StaffWorkBlocks.COMPUTER.get().defaultBlockState());
            var block=StaffWorkBlocks.CABINET.get();
            level.setBlockAndUpdate(base,block.defaultBlockState());
            block.setPlacedBy(level,base,block.defaultBlockState(),null,block.asItem().getDefaultInstance());
            var terminal=Personnel.TERMINAL.get();
            var hit=new BlockHitResult(floor.getCenter(),Direction.UP,floor,false);
            var use=new UseOnContext(level,member,InteractionHand.MAIN_HAND,terminal.getDefaultInstance(),hit);
            h.assertTrue(terminal.useOn(use).consumesAction(),"Engineer placement failed");
            var engineer=StaffComputers.get(level).cabinetOwner(level,base);
            h.assertTrue(engineer!=null && level.getEntity(engineer) instanceof StaffNpc npc
                    && npc.settings().getString("profession").equals("Инженер")
                    && npc.settings().getUUID("city").equals(city.getId()),"Engineer must own the city's cabinet");

            var plate=(CabinetPlate)level.getBlockEntity(base);
            owner.setPos(base.getCenter().add(0,0,1));
            var menu=plate.createMenu(1,owner.getInventory());
            try {
                var panels=growth.cabinet(level,plate,owner,0);
                h.assertTrue(panels.size()==1 && panels.getCompound(0).getBoolean("valid"),"Missing active mine in engineer cabinet");
                var panel=panels.getCompound(0);
                var row=panel.getList("rows",10).getCompound(0);
                int button=panel.getInt("button"),need=row.getInt("need");
                h.assertTrue(button>=2 && row.getString("item").equals("createcityexpansioncore:zinc_concentrate") && need==9607,"Wrong zinc target or manual button");
                plate.setItem(0,new ItemStack(Items.RAW_IRON));
                int delivered=0;
                for(int batch:new int[]{3003,3392,3213}) {
                    for(int slot=1,left=batch;left>0;slot++,left-=64)plate.setItem(slot,new ItemStack(zinc,Math.min(64,left)));
                    h.assertTrue(menu.clickMenuButton(owner,button),"Manual zinc delivery button rejected");
                    delivered+=batch;
                    var updated=growth.cabinet(level,plate,owner,0).getCompound(0).getList("rows",10).getCompound(0);
                    h.assertTrue(updated.getInt("used")==Math.min(delivered,need) && plate.countItem(zinc)==Math.max(0,delivered-need)
                            && plate.countItem(Items.RAW_IRON)==1,"Manual submission lost progress or consumed surplus");
                    if(delivered<need){
                        growth.action(owner,city,"finish","");
                        h.assertTrue(city.getLevel()==1 && !growth.ready(level,city),"Incomplete zinc program allowed an early upgrade");
                    }
                }
                h.assertTrue(plate.countItem(zinc)==1 && growth.ready(level,city),"Completed zinc delivery failed");
                manager.removeProject(city,project.projectId());
                growth.action(owner,city,"finish","");
                h.assertTrue(city.getLevel()==1 && !growth.ready(level,city)
                        && !growth.cabinet(level,plate,owner,0).getCompound(0).getBoolean("valid"),
                        "Removing a remote mine project must pause its program and block promotion");
                h.assertTrue(manager.addProject(city,project) && growth.ready(level,city),"Restoring the project lost delivered zinc");
                growth.action(owner,city,"finish","");
                h.assertTrue(city.getLevel()==2 && growth.cabinet(level,plate,owner,0).isEmpty() && !level.isLoaded(remote),
                        "Finishing the zinc program must promote the city and clear the cabinet program");
            } finally {
                menu.removed(owner);
                plate.clearContent();
            }
        } finally {
            level.getEntitiesOfClass(StaffNpc.class,new AABB(floor.above())).forEach(StaffNpc::discard);
            for(var pos:new BlockPos[]{base,base.below(),floor.above().west(),floor.above().north(),floor})
                level.removeBlock(pos,false);
            manager.estates().release(estate.id(),owner.getUUID());
            manager.removeCityByOwner(owner.getUUID());
        }
    }
}
