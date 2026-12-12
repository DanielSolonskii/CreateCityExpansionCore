package com.example.examplemod.climate;

import com.example.examplemod.city.*;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.registries.Registries;
import java.util.*;

@net.neoforged.neoforge.gametest.GameTestHolder("createcityexpansioncore")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class ClimateGameTest {
    @GameTest(template="auger_empty")
    public static void climateTimeCommand(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var ledger = ClimateLedger.get(level);
        var profile = new com.mojang.authlib.GameProfile(UUID.randomUUID(), "ClimateTest");
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, profile);
        var server = level.getServer();
        var dispatcher = server.getCommands().getDispatcher();
        var source = player.createCommandSourceStack().withSuppressedOutput();
        String command = "ccec climate max_time";
        int old = ledger.maxSeconds();
        h.assertTrue(ClimateLedger.read(new CompoundTag(), level.registryAccess()).maxSeconds() == 86400, "Legacy default");
        h.assertTrue(dispatcher.parse(command, source).getReader().canRead(), "Non-OP denied");
        h.assertTrue(dispatcher.parse(command, server.createCommandSourceStack()).getReader().canRead(), "Console denied");
        try {
            server.getPlayerList().op(profile);
            h.assertTrue(dispatcher.execute(command, source) == old, "Read world limit");
            h.assertTrue(dispatcher.parse(command + " 0", source).getReader().canRead(), "Reject zero");
            dispatcher.execute(command + " 37", source);
            var restored = ClimateLedger.read(ledger.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            h.assertTrue(restored.maxSeconds() == 37 && ClimateRules.durationTicks(4, restored.maxSeconds()) == 740, "Saved cap");
        } finally {
            ledger.setMaxSeconds(old);
            server.getPlayerList().deop(profile);
        }
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void stationIce(GameTestHelper h) {
        var level = h.getLevel();
        var chunk = level.getChunk(-4, -3);
        var data = new ClimateLedger();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var cold = biomes.getHolderOrThrow(Biomes.SNOWY_PLAINS);
        var warm = biomes.getHolderOrThrow(Biomes.OCEAN);
        chunk.fillBiomesFromNoise((x,y,z,s) -> z == -9 ? warm : cold, level.getChunkSource().randomState().sampler());
        var ice = new BlockPos(-49, level.getSeaLevel() + 20, -41);
        h.assertTrue(cold.value().coldEnoughToSnow(ice) && !warm.value().coldEnoughToSnow(ice), "Temperature crosses freezing point");
        var outside = ice.west(5);
        var alreadyWarm = ice.south(7);
        var packed = ice.north();
        var blue = ice.north(2);
        var replaced = ice.north(3);
        for (var pos : List.of(ice, outside, alreadyWarm, replaced)) level.setBlockAndUpdate(pos, Blocks.ICE.defaultBlockState());
        level.setBlockAndUpdate(packed, Blocks.PACKED_ICE.defaultBlockState());
        level.setBlockAndUpdate(blue, Blocks.BLUE_ICE.defaultBlockState());
        data.committed.put(CityPlot.at(ClimateLedger.WORLD, -49, -41), Biomes.PLAINS.location());
        ClimateTerrain.apply(level, chunk, data);
        level.setBlockAndUpdate(replaced, Blocks.BLUE_ICE.defaultBlockState());
        var restored = ClimateLedger.read(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
        restored.snow.resume(chunk.getPos().toLong());
        restored.snow.tick(level, restored);
        h.assertTrue(level.getBlockState(ice).is(Blocks.WATER) && level.getFluidState(ice).isSource(), "Ice melts into a water source");
        h.assertTrue(level.getBlockState(outside).is(Blocks.ICE) && level.getBlockState(alreadyWarm).is(Blocks.ICE), "Unrelated ice preserved");
        h.assertTrue(level.getBlockState(packed).is(Blocks.PACKED_ICE) && level.getBlockState(blue).is(Blocks.BLUE_ICE)
                && level.getBlockState(replaced).is(Blocks.BLUE_ICE), "Packed, blue and replaced ice preserved");
        level.setBlockAndUpdate(ice, Blocks.ICE.defaultBlockState());
        ClimateTerrain.apply(level, chunk, restored);
        restored.snow.tick(level, restored);
        h.assertTrue(level.getBlockState(ice).is(Blocks.ICE), "New ice survives replay");
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void stationSnow(GameTestHelper h) {
        var level = h.getLevel();
        var chunk = level.getChunk(-4, -1);
        var data = new ClimateLedger();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var cold = biomes.getHolderOrThrow(Biomes.SNOWY_PLAINS);
        var warm = biomes.getHolderOrThrow(Biomes.PLAINS);
        chunk.fillBiomesFromNoise((x,y,z,s) -> z == -1 ? warm : cold, level.getChunkSource().randomState().sampler());
        var snow = net.minecraft.world.level.block.Blocks.SNOW.defaultBlockState()
                .setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, 3);
        var pos = new BlockPos(-49, level.getSeaLevel() + 6, -9);
        var outside = pos.west(5);
        var alreadyWarm = pos.south(7);
        var solid = pos.east();
        var altered = pos.north();
        for (var p : List.of(pos, outside, alreadyWarm, solid, altered)) {
            level.setBlockAndUpdate(p.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(p, snow);
        }
        level.setBlockAndUpdate(solid, net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState());
        data.committed.put(CityPlot.at(ClimateLedger.WORLD, -49, -9), Biomes.DESERT.location());
        ClimateTerrain.apply(level, chunk, data);
        level.setBlockAndUpdate(altered, net.minecraft.world.level.block.Blocks.SNOW.defaultBlockState());
        data.snow.tick(level, data);
        h.assertTrue(level.getBlockState(pos).getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS) == 2, "One layer at a time");
        var restored = ClimateLedger.read(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
        restored.snow.resume(chunk.getPos().toLong());
        restored.snow.tick(level, restored);
        restored.snow.tick(level, restored);
        h.assertTrue(level.isEmptyBlock(pos), "Thaw completes after reload");
        h.assertTrue(level.getBlockState(outside) == snow && level.getBlockState(alreadyWarm) == snow, "Unrelated snow preserved");
        h.assertTrue(level.getBlockState(solid).is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK)
                && level.getBlockState(altered).is(net.minecraft.world.level.block.Blocks.SNOW), "Solid and modified snow preserved");
        level.setBlockAndUpdate(pos, snow);
        ClimateTerrain.apply(level, chunk, restored);
        restored.snow.tick(level, restored);
        h.assertTrue(level.getBlockState(pos) == snow, "Replaying a plan does not melt new snow");
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void plotEdgesAndCaves(GameTestHelper h){
        var level=h.getLevel();
        var chunk=level.getChunk(-4,-4); // -64..-49 straddles the -50 boundary
        var data=new ClimateLedger();
        var plot=CityPlot.at(ClimateLedger.WORLD,-49,-49);
        data.committed.put(plot,Biomes.DESERT.location());
        var biomes=level.registryAccess().registryOrThrow(Registries.BIOME);
        var cave=biomes.getHolderOrThrow(Biomes.LUSH_CAVES);
        var plains=biomes.getHolderOrThrow(Biomes.PLAINS);
        int y=level.getSeaLevel()>>2;
        chunk.fillBiomesFromNoise((x,q,z,s)->q<y?cave:plains,level.getChunkSource().randomState().sampler());
        h.assertTrue(ClimateTerrain.apply(level,chunk,data),"Committed climate reached the boundary chunk");
        h.assertTrue(chunk.getNoiseBiome(-13,y,-13).is(Biomes.DESERT),"Quart center -50 belongs to plot -1");
        h.assertTrue(chunk.getNoiseBiome(-14,y,-13).is(Biomes.PLAINS),"Adjacent plot preserved");
        h.assertTrue(chunk.getNoiseBiome(-13,y-1,-13).is(Biomes.LUSH_CAVES),"Cave preserved");
        h.assertTrue(!ClimateTerrain.apply(level,chunk,data),"Chunk replay is idempotent");
        h.succeed();
    }

    @GameTest(template="auger_empty")
    public static void stationLifecycle(GameTestHelper h) throws ReflectiveOperationException {
        var level=h.getLevel();
        var manager=CityManager.get(level);
        var pos=new BlockPos(1225,level.getSeaLevel()+1,1225);
        var owner=UUID.randomUUID();
        var city=manager.createCity("Climate probe",owner,pos);
        var data=ClimateLedger.get(level);
        var plan=ClimateStation.plan(Tier.III);
        try{
            for(var part:plan.parts())level.setBlockAndUpdate(plan.worldPosition(part.position(),pos,Direction.EAST),part.state());
            var machine=(ClimateMachine)level.getBlockEntity(pos);
            h.assertTrue(machine.inspect(level,city)==0,"Research gate");
            manager.unlockBlueprintTier(city.getId(),Structure.CLIMATE,Tier.III);
            h.assertTrue(machine.inspect(level,city)==3,"Rotated tier III recognized");
            var station=data.stations.get(city.getId());
            var duplicate=pos.east(17);
            try{
                for(var part:plan.parts())level.setBlockAndUpdate(plan.worldPosition(part.position(),duplicate,Direction.NORTH),part.state());
                h.assertTrue(((ClimateMachine)level.getBlockEntity(duplicate)).inspect(level,city)==0,"One station per city");
            }finally{
                for(var part:plan.parts())level.removeBlock(plan.worldPosition(part.position(),duplicate,Direction.NORTH),false);
            }
            var home=city.getPylonPlot();
            var target=station.origin;
            var options=ClimateLedger.candidates(level);
            h.assertTrue(options.containsKey(target) && !options.containsKey(Biomes.DEEP_DARK.location()),"Valid climate catalog");
            var foreign=new CityPlot(ClimateLedger.WORLD,home.plotX()+1,home.plotZ());
            data.start(level,city,Map.of(foreign,target));
            h.assertTrue(station.plan.isEmpty(),"Cannot start on foreign land");
            data.start(level,city,Map.of(home,target));
            h.assertTrue(station.remaining==36000 && station.plan.size()==1,"30 minute plan");
            var saved=ClimateLedger.read(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess()).stations.get(city.getId());
            h.assertTrue(saved.plan.equals(station.plan)&&saved.remaining==36000&&saved.origin.equals(target),"Persistent active plan and native biome");
            data.cancel(station);
            h.assertTrue(station.plan.isEmpty()&&!data.committed.containsKey(home),"Cancel preserves terrain");
            manager.claimPlot(city,foreign,owner);
            data.start(level,city,Map.of(home,Biomes.TAIGA.location(),foreign,Biomes.OCEAN.location()));
            h.assertTrue(!station.plan.isEmpty(),"A new surface biome can be selected");
            long originalDuration = station.duration;
            int oldLimit = data.maxSeconds();
            try {
                data.setMaxSeconds(3);
                h.assertTrue(station.remaining == originalDuration, "Active plan keeps its duration");
                data.cancel(station);
                data.start(level,city,Map.of(home,Biomes.TAIGA.location(),foreign,Biomes.OCEAN.location()));
                h.assertTrue(station.duration == 60 && station.remaining == 60, "New plan respects world limit");
            } finally {
                data.setMaxSeconds(oldLimit);
            }
            station.remaining=2;
            machine.tick(level);
            h.assertTrue(station.remaining==2,"A disconnected port pauses the plan");
            var powerPart=plan.parts().stream().filter(p->p.block()==com.example.examplemod.CreateCityExpansionCore.MINE_POWER_PORT.get()).findFirst().orElseThrow();
            var powerPos=plan.worldPosition(powerPart.position(),pos,Direction.EAST);
            var type=com.example.examplemod.electrical.MinePowerPortDevice.class;
            var device=com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(level).getDevice(powerPos,type);
            var voltage=type.getDeclaredField("voltage");voltage.setAccessible(true);voltage.setDouble(device,500);
            var current=type.getDeclaredField("current");current.setAccessible(true);current.setDouble(device,ClimateRules.currentAmps(station.distance));
            machine.tick(level);
            h.assertTrue(station.remaining==1 && !data.committed.containsKey(home),"No early biome changes");
            machine.tick(level);
            h.assertTrue(station.plan.isEmpty() && ClimateLedger.productionBiome(level,pos).is(Biomes.TAIGA),"Completion updates biodome supply immediately");
            h.assertTrue(data.committed.get(foreign).equals(Biomes.OCEAN.location()),"Second plot receives a different ocean biome in the same commit");
            var loaded=ClimateLedger.read(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
            h.assertTrue(loaded.committed.equals(data.committed),"Committed changes survive restart for unloaded chunks");
            h.assertTrue(station.origin.equals(target),"Native climate remains stable after completion");
            var c=new ClimateRules.Category(0,0);
            h.assertTrue(!ClimateRules.allowed(c,new ClimateRules.Category(2,1),1) && ClimateRules.allowed(c,new ClimateRules.Category(2,1),2)
                && ClimateRules.allowed(c,new ClimateRules.Category(4,4),3),"Both axes constrained by tier");
            h.assertTrue(ClimateRules.currentAmps(4)==90 && ClimateRules.durationTicks(4)==72000,"Power and logarithmic duration");
            h.assertTrue(level.getRecipeManager().byKey(ResourceLocation.parse("createcityexpansioncore:climate_controller")).isPresent(),"Mechanical crafting recipe loads");
        }finally{
            for(var part:plan.parts())level.removeBlock(plan.worldPosition(part.position(),pos,Direction.EAST),false);
            if(city!=null){data.stations.remove(city.getId());city.getClaimedPlots().forEach(data.committed::remove);}
            manager.removeCityByOwner(owner);
        }
        h.succeed();
    }
}
