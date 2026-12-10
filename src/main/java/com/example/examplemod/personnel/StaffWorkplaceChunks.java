package com.example.examplemod.personnel;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;

@EventBusSubscriber(modid=Personnel.ID)
final class StaffWorkplaceChunks {
    // Old chunks may contain stands without block entities and computers without an occupied state.
    @SubscribeEvent public static void load(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var computer = StaffWorkBlocks.COMPUTER.get();
        var bench = StaffWorkBlocks.TEST_BENCH.get();
        var table = StaffWorkBlocks.GRAFTING_TABLE.get();
        var cabinet = StaffWorkBlocks.CABINET.get();
        int baseX = chunk.getPos().getMinBlockX(), baseZ = chunk.getPos().getMinBlockZ();
        for (int i=0; i<chunk.getSections().length; i++) {
            var section = chunk.getSection(i);
            if (!section.maybeHas(state -> state.is(computer) || state.is(bench) || state.is(table) || state.getBlock() instanceof SpecialistStation.Block || state.is(cabinet))) continue;
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y=0; y<16; y++) for (int z=0; z<16; z++) for (int x=0; x<16; x++) {
                var state = section.getBlockState(x,y,z);
                if (state.is(computer) || state.getBlock() instanceof SpecialistStation.Block || (state.is(cabinet) && state.getValue(SampleCabinet.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER)) {
                    var pos = new BlockPos(baseX+x,baseY+y,baseZ+z);
                    level.scheduleTick(pos,state.getBlock(),1);
                } else if (state.is(bench) || state.is(table)) {
                    chunk.getBlockEntity(new BlockPos(baseX+x,baseY+y,baseZ+z),LevelChunk.EntityCreationType.IMMEDIATE);
                }
            }
        }
    }
}
