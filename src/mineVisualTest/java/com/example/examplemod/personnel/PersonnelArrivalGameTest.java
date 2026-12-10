package com.example.examplemod.personnel;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public class PersonnelArrivalGameTest {
    @GameTest(template="auger_empty")
    public static void oneShotOverridesLoop(GameTestHelper test) {
        var key = new StaffMotion.Key(0, new org.joml.Vector3f(1,0,0), "linear");
        var track = new StaffMotion.Track("Head", "rotation", java.util.List.of(key));
        var clip = new StaffMotion.Clip(1, "loop", java.util.List.of(track));
        var transforms = new java.util.HashMap<String,StaffMotion.Transform>();
        StaffMotion.sample(clip, .5f, new CompoundTag(), transforms, "once");
        test.assertTrue(transforms.containsKey("Head"), "Selected clip animates during playback");
        transforms.clear();
        StaffMotion.sample(clip, 1.1f, new CompoundTag(), transforms, "once");
        test.assertTrue(transforms.isEmpty(), "Looping source returns to base pose after one pass");
        test.succeed();
    }

    @GameTest(template="auger_empty")
    public static void arrivalAndClick(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(BlockPos.ZERO).above(40);
        var npc = Personnel.NPC.get().create(world);
        npc.moveTo(pos.getX()+.5, pos.getY(), pos.getZ()+.5, 0, 0);
        npc.beginArrival();
        test.assertTrue(npc.arrivalOffset(0) == 32, "Open sky arrival");
        world.setBlockAndUpdate(pos.above(4), Blocks.STONE.defaultBlockState());
        npc.beginArrival();
        float start = npc.arrivalOffset(0);
        test.assertTrue(start > 0 && start <= 4 - npc.getBbHeight() + .001f, "Ceiling bounds");
        var style = new CompoundTag();
        style.putString("$playback", "click");
        style.putString("$clip", "wave");
        var settings = new CompoundTag();
        settings.put("style", style);
        npc.configure(settings);
        test.assertTrue(npc.clickSeconds(0) < 0, "Dormant before first interaction");
        var player = test.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        npc.interact(player, InteractionHand.MAIN_HAND);
        test.assertTrue(npc.clickSeconds(0) == 0, "First interaction starts playback");
        test.runAfterDelay(12, () -> {
            test.assertTrue(npc.arrivalOffset(0) == 0 && npc.blockPosition().equals(pos), "Landed at selected position");
            test.assertTrue(npc.clickSeconds(0) > 0, "Playback clock advances");
            npc.interact(player, InteractionHand.MAIN_HAND);
            test.assertTrue(npc.clickSeconds(0) == 0, "Another interaction restarts playback");
            style.putString("$clip", "dance");
            npc.configure(settings);
            test.assertTrue(npc.clickSeconds(0) < 0, "Changing the clip disarms playback");
            test.succeed();
        });
    }
}
