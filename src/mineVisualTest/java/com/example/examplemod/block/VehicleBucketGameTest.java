package com.example.examplemod.block;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityManager;
import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class VehicleBucketGameTest {
    @GameTest(template="auger_empty")
    public static void bucketsOnRegisteredVehicle(GameTestHelper h) {
        var level = h.getLevel();
        var owner = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "Pilot"));
        var guest = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "Visitor"));
        var city = CityManager.get(level.getServer().overworld()).createCity("Vessel", owner.getUUID(),
                new BlockPos(749008, 96, 749008));
        var start = h.absolutePos(new BlockPos(1, 25, 1));
        var end = start.east(2);
        level.setBlockAndUpdate(start, CreateCityExpansionCore.TRANSPORT_REGISTRATION_TERMINAL.get().defaultBlockState());
        ((TransportRegistrationTerminalBlockEntity) level.getBlockEntity(start)).setCityId(city.getId());
        level.setBlockAndUpdate(end, Blocks.IRON_BLOCK.defaultBlockState());
        var vessel = SubLevelAssemblyHelper.assembleBlocks(level, start, List.of(start, end), new BoundingBox3i(start, end));
        var terminal = vessel.getPlot().getCenterBlock();
        var target = terminal.east();
        var hit = new BlockHitResult(terminal.getCenter(), Direction.EAST, terminal, false);
        h.assertTrue(!SimulatedCompat.canModifySubLevelBlock(guest, level, terminal)
                && SimulatedCompat.canModifySubLevelBlock(owner, level, terminal), "Missing registered vehicle");
        for (var item : List.of(Items.WATER_BUCKET, Items.LAVA_BUCKET)) {
            var bucket = (BucketItem) item;
            h.assertTrue(!bucket.emptyContents(guest, level, target, hit, new ItemStack(item))
                    && level.getFluidState(target).isEmpty(), "Visitor poured " + item);
            h.assertTrue(bucket.emptyContents(owner, level, target, hit, new ItemStack(item))
                    && !level.getFluidState(target).isEmpty(), "Owner denied " + item);
            // removeBlock preserves a source fluid. Start the next attempt in air.
            level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
            h.assertTrue(level.getFluidState(target).isEmpty(), "Failed to clear owner fluid");
        }
        h.succeed();
    }
}
