package com.example.examplemod.personnel;

import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;

@GameTestHolder(Personnel.ID)
@PrefixGameTestTemplate(false)
public final class PersonnelGameTest {
    @GameTest(template="auger_empty")
    public static void multiModelCatalogAndVisualProgram(GameTestHelper helper) throws Exception {
        Path temp=Files.createTempDirectory("personnel-pack-test");
        Path pack=Files.createDirectory(temp.resolve("model_workers"));
        Path model=pack.resolve("worker.bbmodel"), copy=pack.resolve("guest.bbmodel"), program=pack.resolve("personnel.lua");
        try (var data=Personnel.class.getResourceAsStream("/personnel-fixtures/worker.bbmodel")) {
            Files.copy(data,model); Files.copy(model,copy);
            Files.writeString(program,"""
                assert(io == nil and os == nil and luajava == nil and require == nil)
                npc.option("Uniform","On","visible","models.worker.Body",true)
                for i=0,4 do
                    npc.keyframe("Wave",1,"loop","models.worker.Body","rotation",i/4,0,10*math.sin(i),0)
                end
                """);
            helper.assertTrue(StaffPack.entries(temp).equals(java.util.List.of(pack)),"One package entry, no child bbmodel entries");
            var dataJson=com.google.gson.JsonParser.parseString(new String(StaffPack.read(pack),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            helper.assertTrue(dataJson.getAsJsonArray("outliner").size()==2,"Both component models");
            helper.assertTrue(dataJson.getAsJsonObject("personnel_options").has("Uniform"),"Lua visual action");
            var clip=dataJson.getAsJsonArray("animations").get(0).getAsJsonObject();
            helper.assertTrue(clip.getAsJsonObject("animators").entrySet().iterator().next().getValue().getAsJsonObject().getAsJsonArray("keyframes").size()==5,"Generated Lua keys");
        } finally {Files.deleteIfExists(program);Files.deleteIfExists(copy);Files.deleteIfExists(model);Files.deleteIfExists(pack);Files.deleteIfExists(temp);}
        helper.succeed();
    }
    private static void cabinet(net.minecraft.server.level.ServerLevel level,net.minecraft.core.BlockPos base){
        level.setBlockAndUpdate(base.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var block=StaffWorkBlocks.CABINET.get();
        var state=block.defaultBlockState();
        level.setBlockAndUpdate(base,state);
        block.setPlacedBy(level,base,state,null,block.asItem().getDefaultInstance());
    }

    @GameTest(template="auger_empty")
    public static void cabinetColourAndPlacement(GameTestHelper helper){
        var level=helper.getLevel();
        var base=helper.absolutePos(new net.minecraft.core.BlockPos(2,52,2));
        var player=helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var block=StaffWorkBlocks.CABINET.get();
        var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
        var stack=block.asItem().getDefaultInstance();
        var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(base.below()),net.minecraft.core.Direction.UP,base.below(),false);
        level.setBlockAndUpdate(base.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var place=new net.minecraft.world.item.context.BlockPlaceContext(new net.minecraft.world.item.context.UseOnContext(level,player,hand,stack,hit));
        level.setBlockAndUpdate(base.above(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        helper.assertTrue(block.getStateForPlacement(place)==null,"Cabinet needs two clear blocks");
        level.removeBlock(base.above(),false);
        helper.assertTrue(((net.minecraft.world.item.BlockItem)block.asItem()).place(place).consumesAction() && SampleCabinet.complete(level,base),"Places both cabinet halves");
        for (var front : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var normal=net.minecraft.world.phys.Vec3.atLowerCornerOf(front.getNormal());
            var across=net.minecraft.world.phys.Vec3.atLowerCornerOf(front.getClockWise().getNormal());
            var center=net.minecraft.world.phys.Vec3.atCenterOf(base).add(normal.scale(.5)).add(across.scale(3.71/16)).add(0,-1.125/16,0);
            var eye=center.add(normal.scale(2)).add(across.scale(.6));
            var click=new net.minecraft.world.phys.BlockHitResult(center,front,base,false);
            var state=level.getBlockState(base).setValue(SampleCabinet.FACING,front);
            helper.assertTrue(SampleCabinet.hitsPlate(state,base,eye,click),"Angled click hits plaque facing "+front);
            helper.assertTrue(!SampleCabinet.hitsPlate(state,base,eye,new net.minecraft.world.phys.BlockHitResult(center.add(0,.2,0),front,base,false)),"Door click misses plaque");
            helper.assertTrue(!SampleCabinet.hitsPlate(state,base,eye,new net.minecraft.world.phys.BlockHitResult(center,front.getOpposite(),base,false)),"Back click misses plaque");
            helper.assertTrue(!SampleCabinet.hitsPlate(state.setValue(SampleCabinet.HALF,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),base,eye,click),"Upper half has no plaque");
        }
        var storage=(CabinetPlate)block.getMenuProvider(level.getBlockState(base),level,base);
        helper.assertTrue(storage!=null && storage==block.getMenuProvider(level.getBlockState(base.above()),level,base.above()),"Both halves share storage");
        helper.assertTrue(storage.createMenu(1,player.getInventory()).getRowCount()==6 && storage.getContainerSize()==54,"Double chest capacity");
        var visitor=helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var secondMenu=storage.createMenu(2,visitor.getInventory());
        helper.assertTrue(storage.getUpdateTag(level.registryAccess()).getBoolean("open"),"Cabinet viewers open the doors");
        storage.stopOpen(player);
        helper.assertTrue(storage.getUpdateTag(level.registryAccess()).getBoolean("open"),"One remaining viewer holds the doors open");
        secondMenu.removed(visitor);
        helper.assertTrue(!storage.getUpdateTag(level.registryAccess()).getBoolean("open"),"Last viewer closes the doors");
        storage.setItem(53,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.AMETHYST_SHARD,13));
        var restored=new CabinetPlate(base,level.getBlockState(base));
        restored.loadWithComponents(storage.saveWithoutMetadata(level.registryAccess()),level.registryAccess());
        helper.assertTrue(restored.getItem(53).getCount()==13 && !storage.getUpdateTag(level.registryAccess()).contains("Items"),"Last slot persists privately");
        var gem=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EMERALD,12);
        gem.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Образец"));
        storage.setItem(2,gem);
        var mirror=new CabinetPlate(base,level.getBlockState(base));
        mirror.loadWithComponents(storage.getUpdateTag(level.registryAccess()),level.registryAccess());
        helper.assertTrue(mirror.displayItem(0).isEmpty() && mirror.displayItem(2).getCount()==1 &&
                net.minecraft.world.item.ItemStack.isSameItemSameComponents(gem,mirror.displayItem(2)) && mirror.getItem(53).isEmpty(),"Display preserves slot and appearance, private stock stays server-side");
        visitor.setPos(base.getX()+.5,base.getY(),base.getZ()+1);
        helper.assertTrue(secondMenu.clickMenuButton(visitor,1) && secondMenu.showsInstruments(),"Inventory control selects the instrument kit");
        restored.loadWithComponents(storage.saveWithoutMetadata(level.registryAccess()),level.registryAccess());
        helper.assertTrue(restored.showsInstruments() && restored.getItem(2).getCount()==12 && restored.getItem(53).getCount()==13,"Instrument mode and all stacks survive reload");
        mirror.loadWithComponents(storage.getUpdateTag(level.registryAccess()),level.registryAccess());
        helper.assertTrue(mirror.showsInstruments() && mirror.displayItem(2).isEmpty(),"Instrument mode reaches observers");
        helper.assertTrue(secondMenu.clickMenuButton(visitor,0) && !storage.showsInstruments(),"Can switch back to samples");
        mirror.loadWithComponents(storage.getUpdateTag(level.registryAccess()),level.registryAccess());
        helper.assertTrue(!mirror.showsInstruments() && mirror.displayItem(2).is(net.minecraft.world.item.Items.EMERALD),"Previous exhibit returns to the same position");
        storage.setItem(3,storage.removeItemNoUpdate(2));
        mirror.loadWithComponents(storage.getUpdateTag(level.registryAccess()),level.registryAccess());
        helper.assertTrue(mirror.displayItem(2).isEmpty() && mirror.displayItem(3).is(net.minecraft.world.item.Items.EMERALD),"Moving a stack moves its exhibit");
        storage.removeItem(3,12);
        mirror.loadWithComponents(storage.getUpdateTag(level.registryAccess()),level.registryAccess());
        helper.assertTrue(mirror.displayItem(3).isEmpty(),"Removing the last sample clears its shelf position");
        var dye=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BLUE_DYE,2);
        var upperHit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(base.above()),net.minecraft.core.Direction.NORTH,base.above(),false);
        block.useItemOn(dye,level.getBlockState(base.above()),level,base.above(),player,hand,upperHit);
        helper.assertTrue(dye.getCount()==1 && level.getBlockState(base).getValue(SampleCabinet.ENAMEL)==net.minecraft.world.item.DyeColor.BLUE &&
                level.getBlockState(base.above()).getValue(SampleCabinet.ENAMEL)==net.minecraft.world.item.DyeColor.BLUE,"Dye on upper paints both halves");
        var sprayer=com.example.examplemod.CreateCityExpansionCore.PANEL_PAINTER.get().getDefaultInstance();
        block.useItemOn(sprayer,level.getBlockState(base),level,base,player,hand,hit);
        helper.assertTrue(level.getBlockState(base.above()).getValue(SampleCabinet.ENAMEL)==com.example.examplemod.machine.PanelPainterItem.color(sprayer),"Sprayer paints both halves");
        level.destroyBlock(base.above(),false);
        helper.assertTrue(level.getBlockState(base).isAir(),"No orphan lower half");
        var drops=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(base).inflate(1));
        helper.assertTrue(drops.stream().map(e->e.getItem()).filter(i->i.is(net.minecraft.world.item.Items.AMETHYST_SHARD)).mapToInt(i->i.getCount()).sum()==13,"Breaking the upper half drops stored samples once");
        helper.succeed();
    }
    @GameTest(template="auger_empty")
    public static void creativePlacement(GameTestHelper helper) {
        var level=helper.getLevel();
        var floor=helper.absolutePos(new net.minecraft.core.BlockPos(2,2,2));
        level.setBlockAndUpdate(floor,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(floor.north(),StaffWorkBlocks.COMPUTER.get().defaultBlockState());
        level.setBlockAndUpdate(floor.south(),StaffWorkBlocks.TEST_BENCH.get().defaultBlockState());
        var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(floor),
                net.minecraft.core.Direction.UP,floor,false);
        var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
        var terminal=Personnel.TERMINAL.get();
        var stack=terminal.getDefaultInstance();
        cabinet(level,floor.west().above());
        for (var mode:java.util.List.of(net.minecraft.world.level.GameType.SURVIVAL,net.minecraft.world.level.GameType.CREATIVE)) {
            var player=helper.makeMockPlayer(mode);
            var use=new net.minecraft.world.item.context.UseOnContext(level,player,hand,stack,hit);
            var result=terminal.useOn(use);
            helper.assertTrue(result.consumesAction()==mode.isCreative(),"Creation requires creative mode");
        }
        helper.assertTrue(level.getBlockState(floor.north()).getValue(StaffComputerBlock.OCCUPIED),"Claim lights the computer");
        helper.assertTrue(level.getBlockState(floor.west().above()).getValue(SampleCabinet.ASSIGNMENT)==SampleCabinet.Assignment.ENGINEER && level.getBlockState(floor.west().above(2)).getLightEmission()==7,"Cabinet plaque and shelf light: ENGINEER");
        helper.assertTrue(level.getBlockEntity(floor.south()) instanceof StaffBench,"Bench animation has a block entity");
        var npcs=level.getEntitiesOfClass(StaffNpc.class,new net.minecraft.world.phys.AABB(floor.above()));
        helper.assertTrue(npcs.size()==1,"One NPC at placement point");
        var npc=npcs.getFirst();
        helper.assertTrue(npc.getX()==floor.getX()+0.5 && npc.getZ()==floor.getZ()+0.5,"Centered on block");
        helper.assertTrue(npc.settings().getBoolean("tracking") && npc.settings().getString("profession").equals("Инженер"),"Default engineer tracks players");
        var base=floor.west().above();
        var claims=StaffComputers.get(level);
        claims.rename(level,npc,"Анна");
        helper.assertTrue(npc.hasCustomName() && npc.isCustomNameVisible() && "Анна".equals(npc.getCustomName().getString()),"Vanilla NPC name is visible");
        helper.assertTrue(level.getBlockEntity(base) instanceof CabinetPlate plate && plate.label().equals("Анна")
                && level.getBlockState(base).getValue(SampleCabinet.ASSIGNMENT)==SampleCabinet.Assignment.CUSTOM,"Cabinet uses the custom label");
        var restored=StaffComputers.load(claims.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        helper.assertTrue(restored.cabinetName(npc.getUUID()).equals("Анна"),"Cabinet name survives save");
        claims.rename(level,npc,"");
        helper.assertTrue(!npc.hasCustomName() && !npc.isCustomNameVisible() && ((CabinetPlate)level.getBlockEntity(base)).label().isEmpty()
                && level.getBlockState(base).getValue(SampleCabinet.ASSIGNMENT)==SampleCabinet.Assignment.ENGINEER,"Reset restores the profession");
        var next=floor.east(2);
        var nextHit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(next),
                net.minecraft.core.Direction.UP,next,false);
        var creative=helper.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        var nextUse=new net.minecraft.world.item.context.UseOnContext(level,creative,hand,stack,nextHit);
        level.setBlockAndUpdate(next,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        Terminal.select(stack,"Ботаник","");
        var secondComputer=next.north();
        level.setBlockAndUpdate(secondComputer,StaffWorkBlocks.COMPUTER.get().defaultBlockState());
        helper.assertTrue(terminal.useOn(nextUse).consumesAction(),"Creative placement works without a botanist bench");
        helper.assertTrue(!level.getBlockState(secondComputer).getValue(StaffComputerBlock.OCCUPIED),
                "Placement without a matching bench does not claim a computer");
        level.getEntitiesOfClass(StaffNpc.class,new net.minecraft.world.phys.AABB(next.above())).getFirst().discard();
        level.setBlockAndUpdate(next.south(),StaffWorkBlocks.GRAFTING_TABLE.get().defaultBlockState());
        helper.assertTrue(terminal.useOn(nextUse).consumesAction(),"An occupied cabinet does not block creative placement");
        helper.assertTrue(!level.getBlockState(secondComputer).getValue(StaffComputerBlock.OCCUPIED),
                "An unassigned botanist does not take another specialist's equipment");
        level.getEntitiesOfClass(StaffNpc.class,new net.minecraft.world.phys.AABB(next.above())).getFirst().discard();
        var saved=StaffComputers.get(level).save(new CompoundTag(),level.registryAccess());
        helper.assertTrue(StaffComputers.load(saved,level.registryAccess()).claim(level,next.above(),"Ботаник",java.util.UUID.randomUUID()).contains("шкаф"),"Cabinet reservation survives reload");
        npc.discard();
        helper.assertTrue(level.getBlockState(floor.west().above()).getValue(SampleCabinet.ASSIGNMENT)==SampleCabinet.Assignment.FREE && level.getBlockState(floor.west().above(2)).getLightEmission()==0,"Cabinet plaque and shelf light: FREE");
        helper.assertTrue(!level.getBlockState(floor.north()).getValue(StaffComputerBlock.OCCUPIED),"Removing employee switches the computer off");
        helper.assertTrue(terminal.useOn(nextUse).consumesAction(),"Botanist can claim the released computer");
        helper.assertTrue(level.getBlockState(floor.west().above()).getValue(SampleCabinet.ASSIGNMENT)==SampleCabinet.Assignment.BOTANIST && level.getBlockState(floor.west().above(2)).getLightEmission()==7,"Cabinet plaque and shelf light: BOTANIST");
        level.setBlockAndUpdate(floor.north(),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(floor.south(),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(next.south(),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        Terminal.select(stack,"Горожанин","");
        helper.assertTrue(terminal.useOn(new net.minecraft.world.item.context.UseOnContext(level,creative,hand,stack,hit)).consumesAction(),
                "Citizen needs no equipment");
        var citizen=level.getEntitiesOfClass(StaffNpc.class,new net.minecraft.world.phys.AABB(floor.above())).getFirst();
        claims.rename(level,citizen,"Иван");
        helper.assertTrue(citizen.isCustomNameVisible() && citizen.getCustomName().getString().equals("Иван") && claims.cabinetName(citizen.getUUID()).isEmpty(),"Citizen name needs no cabinet");
        claims.rename(level,citizen,"");
        helper.assertTrue(!citizen.hasCustomName() && !citizen.isCustomNameVisible(),"Citizen name can be cleared");
        helper.succeed();
    }
    @GameTest(template="auger_empty")
    public static void cityPlacementAndQuotas(GameTestHelper helper){
        var level=helper.getLevel();
        var owner=helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var member=helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var outsider=helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var floor=helper.absolutePos(new net.minecraft.core.BlockPos(2,82,2));
        var cities=com.example.examplemod.city.CityManager.get(level.getServer().overworld());
        var city=cities.createCity("Personnel test",owner.getUUID(),floor);
        helper.assertTrue(city!=null,"Created a city");
        try {
            city.addMember(member.getUUID());
            var terminal=Personnel.TERMINAL.get();
            var stack=terminal.getDefaultInstance();
            java.util.function.BiFunction<net.minecraft.world.entity.player.Player,Integer,Boolean> place=(player,index)->{
                var pos=floor.offset(index%4*2,0,index/4*2);
                level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                for(int dy=1;dy<=2;dy++)level.setBlockAndUpdate(pos.above(dy),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),net.minecraft.core.Direction.UP,pos,false);
                return terminal.useOn(new net.minecraft.world.item.context.UseOnContext(level,player,net.minecraft.world.InteractionHand.MAIN_HAND,stack,hit)).consumesAction();
            };
            helper.assertTrue(!place.apply(outsider,0),"Survival requires membership");
            helper.assertTrue(!place.apply(member,0),"Specialist requires work blocks");
            level.setBlockAndUpdate(floor.above().north(8),StaffWorkBlocks.COMPUTER.get().defaultBlockState());
            level.setBlockAndUpdate(floor.above().south(8).east(),StaffWorkBlocks.TEST_BENCH.get().defaultBlockState());
            helper.assertTrue(!place.apply(member,0),"Diagonal outside sphere is excluded");
            level.setBlockAndUpdate(floor.above().west(),StaffWorkBlocks.TEST_BENCH.get().defaultBlockState());
            helper.assertTrue(!place.apply(member,0),"Missing cabinet rejects a specialist");
            cabinet(level,floor.above().west(8));
            helper.assertTrue(place.apply(member,0) && !place.apply(owner,1),"Members share the engineer slot");
            var npc=level.getEntitiesOfClass(StaffNpc.class,new net.minecraft.world.phys.AABB(floor.above())).getFirst();
            helper.assertTrue(CityStaff.mayEdit(level,owner,npc) && !CityStaff.mayEdit(level,outsider,npc),"City edit permission");
            var pc=floor.above().north(8);
            var researchPc=(ResearchComputer)level.getBlockEntity(pc);
            var research=CityResearch.get(level);
            var mine=com.example.examplemod.multiblock.BlueprintCatalog.Structure.MINE;
            var tier=com.example.examplemod.multiblock.BlueprintCatalog.Tier.I;
            var storage=(CabinetPlate)level.getBlockEntity(floor.above().west(8));
            helper.assertTrue(city.getUnlockedBlueprintTier(mine)==0,"Mine I starts locked");
            for (int i=0; i<ResearchCatalog.recipes.size() && !"Шахта".equals(researchPc.screen.getString("title")); i++)
                researchPc.click(level,member,76,8);
            helper.assertTrue("Шахта".equals(researchPc.screen.getString("title")), "Mine can be selected on the engineer monitor");
            researchPc.click(level,outsider,76,70);
            helper.assertTrue(research.active(city,"Инженер")==null,"Outsider cannot start a city research");
            researchPc.click(level,member,76,70);
            var project=research.active(city,"Инженер");
            helper.assertTrue(project!=null && project.total==384 && project.recipe.ticks()==38400,"Engineer loads the mine research definition");
            var steel=project.recipe.materials().get(0).type();
            var iron=project.recipe.materials().get(1).type();
            var copper=project.recipe.materials().get(2).type();
            storage.setItem(0,new net.minecraft.world.item.ItemStack(steel,64));
            storage.setItem(53,new net.minecraft.world.item.ItemStack(copper,1));
            research.run(level.getServer(),40);
            var timers=CityResearch.panel(level,storage);
            helper.assertTrue(timers.getString("remainingTime").equals("31:58") && timers.getString("supplyTime").equals("5:23"),"Both timers account for partial work on the next unit");
            researchPc.click(level,member,12,70);
            helper.assertTrue(researchPc.screen.getString("remainingTime").equals(timers.getString("remainingTime")) && researchPc.screen.getString("supplyTime").equals(timers.getString("supplyTime")),"Monitor and cabinet show identical times");
            research.run(level.getServer(),60);
            helper.assertTrue(storage.getItem(53).isEmpty() && storage.getItem(0).getCount()==64 && project.spent==1,"Last slot across all materials is consumed before the exhibit");
            storage.removeItem(0,64);
            research.run(level.getServer(),100_000_000L);
            helper.assertTrue(CityResearch.panel(level,storage).getString("supplyTime").equals("0:00"),"No usable supplies means zero funded time");
            helper.assertTrue(project.elapsed==100,"Waiting for supplies does not accrue time");
            researchPc.click(level,owner,76,70);
            var savedResearch=CityResearch.load(research.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            var resumed=savedResearch.projects(city).values().iterator().next();
            helper.assertTrue(!resumed.active && resumed.elapsed==100 && resumed.used[2]==1,"Paused research and frozen recipe survive reload");
            researchPc.click(level,member,76,70);
            storage.setItem(0,new net.minecraft.world.item.ItemStack(steel,64));
            storage.setItem(53,new net.minecraft.world.item.ItemStack(copper,63));
            for(int slot=49;slot<=52;slot++)storage.setItem(slot,new net.minecraft.world.item.ItemStack(iron,64));
            timers=CityResearch.panel(level,storage);
            helper.assertTrue(timers.getString("remainingTime").equals("31:55") && timers.getString("supplyTime").equals("31:55"),"A full supply covers exactly the remaining time");
            var requirements=timers.getList("rows",10);
            helper.assertTrue(requirements.size()==3 && requirements.getCompound(2).getInt("used")==1 && requirements.getCompound(2).getInt("stock")==63,"Cabinet separates stock and used materials");
            // Restore without ticking either the NPC or its workstation. Two wires fund ten seconds.
            var snapshot=research.save(new CompoundTag(),level.registryAccess());
            var offlineCityResearch=CityResearch.load(snapshot,level.registryAccess());
            var savedStock=offlineCityResearch.cabinets.get(CityResearch.key(level,storage.getBlockPos()));
            savedStock.clearContent();
            savedStock.setItem(53,new net.minecraft.world.item.ItemStack(copper,2));
            long later=snapshot.getLong("savedAt")+86_400_000L;
            offlineCityResearch.resumeOffline(level.getServer(),later);
            var offline=offlineCityResearch.active(city,"Инженер");
            helper.assertTrue(offline.elapsed==300 && offline.used[2]==3 && savedStock.isEmpty(),"A day offline spends only the two available items");
            savedStock.setItem(53,new net.minecraft.world.item.ItemStack(copper,1));
            offlineCityResearch.resumeOffline(level.getServer(),later);
            offlineCityResearch.run(level.getServer(),99);
            helper.assertTrue(offline.spent==3 && offline.elapsed==399,"Refill cannot spend idle time or replay catch-up");
            offlineCityResearch.run(level.getServer(),1);
            helper.assertTrue(offline.spent==4 && savedStock.isEmpty(),"Refill resumes at the normal rate");

            research.run(level.getServer(),38299);
            helper.assertTrue(city.getUnlockedBlueprintTier(mine)==0 && project.spent==383,"No early unlock");
            research.run(level.getServer(),1);
            helper.assertTrue(city.getUnlockedBlueprintTier(mine)==1 && storage.isEmpty() && research.projects(city).isEmpty(),"Complete exactly at tick 38400");
            cities.lockBlueprintTier(city.getId(),mine,tier);
            researchPc.click(level,member,76,70);
            helper.assertTrue(research.active(city,"Инженер").spent==0,"Revoked access starts fresh");
            level.setBlockAndUpdate(pc.east(2),StaffWorkBlocks.COMPUTER.get().defaultBlockState());
            level.setBlockAndUpdate(floor.above().north(),StaffWorkBlocks.GRAFTING_TABLE.get().defaultBlockState());
            var restoredClaims=StaffComputers.load(StaffComputers.get(level).save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            helper.assertTrue(restoredClaims.claim(level,floor.above(),"Ботаник",java.util.UUID.randomUUID())!=null,"Saved computer stays occupied");
            Terminal.select(stack,"Ботаник","");
            cabinet(level,floor.above().east(8));
            helper.assertTrue(place.apply(member,1),"Botanist uses another computer and cabinet");
            level.setBlockAndUpdate(pc,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            helper.assertTrue(npc.isAlive(),"Removing furniture keeps the specialist");
            level.setBlockAndUpdate(pc,StaffWorkBlocks.COMPUTER.get().defaultBlockState());
            npc.discard();
            Terminal.select(stack,"Инженер","");
            helper.assertTrue(place.apply(owner,0),"Discard releases the computer at radius eight");
            level.getEntitiesOfClass(StaffNpc.class,new net.minecraft.world.phys.AABB(floor.above())).getFirst().discard();
            level.setBlockAndUpdate(floor.above().north(2),StaffWorkBlocks.COMPUTER.get().defaultBlockState());
            helper.assertTrue(place.apply(owner,0),"Discard releases the slot");
            String variant="builtin/market_shopper";
            helper.assertTrue(Terminal.select(stack,"Горожанин",variant),"Choose citizen tile");
            helper.assertTrue(!Terminal.select(stack,"Ботаник",variant) && Terminal.profession(stack).equals("Горожанин"),"Reject foreign model atomically");
            for(int i=2;i<12;i++){
                helper.assertTrue(place.apply(member,i),"Citizen slot "+(i-1));
                var box=new net.minecraft.world.phys.AABB(floor.offset(i%4*2,1,i/4*2));
                var placed=level.getEntitiesOfClass(StaffNpc.class,box).getFirst();
                helper.assertTrue(placed.settings().getString("model").equals(variant),"Repeat placement keeps chosen model");
            }
            helper.assertTrue(!place.apply(owner,12),"Eleventh citizen rejected");
            var jobs=java.util.List.of("Животновод","Повар","Оружейник");
            var stations=java.util.List.of(StaffWorkBlocks.DAIRY_BENCH,StaffWorkBlocks.PRESERVING_KETTLE,StaffWorkBlocks.ARMORER_BENCH);
            for(int i=0;i<jobs.size();i++){
                String job=jobs.get(i);
                Terminal.select(stack,job,"");
                level.setBlockAndUpdate(floor.offset(i*2,1,9),StaffWorkBlocks.COMPUTER.get().defaultBlockState());
                cabinet(level,floor.offset(i*2,1,10));
                helper.assertTrue(!place.apply(member,12+i),"Unique workstation required for "+job);
                level.setBlockAndUpdate(floor.offset(i*2,1,8),stations.get(i).get().defaultBlockState());
                helper.assertTrue(place.apply(member,12+i),"Places "+job);
                var workplace=floor.offset(i*2,1,8);
                helper.assertTrue(level.getBlockState(workplace).getValue(SpecialistStation.WORKING),"Assigned station runs for "+job);
                var assignments=StaffComputers.get(level).save(new CompoundTag(),level.registryAccess());
                helper.assertTrue(StaffComputers.load(assignments,level.registryAccess()).working(level,workplace,
                        (SpecialistStation.Block)stations.get(i).get()),"Station assignment survives reload for "+job);
                helper.assertTrue(!place.apply(owner,15),"Shared city quota for "+job);
            }
            var quotas=CityStaff.get(level).quotas(city.getId());
            for(String job:StaffCatalog.JOBS){
                var quota=quotas.getCompound(job);
                int used=job.equals("Горожанин")?10:1;
                helper.assertTrue(quota.getInt("used")==used && quota.getInt("limit")==CityStaff.limit(job),"Terminal quota for "+job);
            }
            helper.assertTrue(CityStaff.get(level).quotas(java.util.UUID.randomUUID()).getCompound("Горожанин").getInt("used")==0,"City counters isolated");
            var saved=CityStaff.get(level).save(new CompoundTag(),level.registryAccess());
            var restored=CityStaff.load(saved,level.registryAccess());
            helper.assertTrue(!restored.reserve(city.getId(),"Горожанин",java.util.UUID.randomUUID()),"City roster survives reload");
            helper.assertTrue(restored.reserve(java.util.UUID.randomUUID(),"Горожанин",java.util.UUID.randomUUID()),"Other city has its own quota");
            for(int i=0;i<jobs.size();i++){
                var pos=floor.offset(i*2,1,6);
                level.getEntitiesOfClass(StaffNpc.class,new net.minecraft.world.phys.AABB(pos)).getFirst().discard();
                helper.assertTrue(!level.getBlockState(floor.offset(i*2,1,8)).getValue(SpecialistStation.WORKING),"Released station stops for "+jobs.get(i));
            }
        } finally {
            // All fixtures share the overworld. Release the entire 50x50 plot before the next test runs.
            cities.removeCityByOwner(owner.getUUID());
        }
        helper.assertTrue(cities.getCityAt(level.dimension().location(),floor)==null,"Personnel fixture released its plot");
        helper.succeed();
    }
    @GameTest(template="auger_empty")
    public static void catalogAndNpcPersistence(GameTestHelper helper) throws Exception {
        var level=helper.getLevel();
        var server=level.getServer();
        var root=StaffCatalog.root(server);
        var shared=root.resolve("test-shared.bbmodel");
        var exclusive=root.resolve("Инженер/test-field.bbmodel");
        try (var asset=Personnel.class.getResourceAsStream("/personnel-fixtures/worker.bbmodel")) {
            byte[] bytes=asset.readAllBytes();
            Files.createDirectories(exclusive.getParent());
            Files.write(shared,bytes);
            Files.write(exclusive,bytes);
            StaffCatalog.reload(server);
            helper.assertTrue(StaffCatalog.allowed("Ботаник","test-shared.bbmodel"),"Shared model is available");
            helper.assertTrue(!StaffCatalog.allowed("Ботаник","Инженер/test-field.bbmodel"),"Profession model is restricted");
            for (var job:StaffCatalog.JOBS) helper.assertTrue(StaffCatalog.allowed(job,"builtin/"+StaffCatalog.builtin(job)),"Jar fallback");
            var npc=Personnel.NPC.get().create(level);
            var settings=new CompoundTag();
            settings.putString("profession","Инженер");
            settings.putString("model","Инженер/test-field.bbmodel");
            var pose=new CompoundTag();
            pose.putIntArray("head",new int[]{15,-35,0});
            settings.put("pose",pose);
            npc.configure(settings);
            var restored=Personnel.NPC.get().create(level);
            restored.load(npc.saveWithoutId(new CompoundTag()));
            helper.assertTrue(restored.settings().equals(settings),"Saved NPC retains profession, model and bone pose");
            var legacy = npc.saveWithoutId(new CompoundTag());
            legacy.getCompound("Personnel").putString("model", "builtin/engineer_field");
            restored.load(legacy);
            settings.putString("model", "builtin/plant_mechanic");
            helper.assertTrue(restored.settings().equals(settings), "Retired built-in model is replaced without losing NPC settings");
            helper.assertTrue(!StaffCatalog.allowed("Инженер", "builtin/engineer_field"), "Retired model is hidden from the catalog");
            helper.assertTrue(!restored.isPushable() && !restored.hurt(level.damageSources().generic(),10),"Static NPC ignores damage and pushing");
        } finally {
            Files.deleteIfExists(exclusive);
            Files.deleteIfExists(shared);
            StaffCatalog.reload(server);
        }
        helper.succeed();
    }
}
