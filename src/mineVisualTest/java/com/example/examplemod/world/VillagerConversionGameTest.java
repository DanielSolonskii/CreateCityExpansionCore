package com.example.examplemod.world;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class VillagerConversionGameTest {
    @GameTest(template = "auger_empty")
    public static void villagerZombification(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var original = level.getDifficulty();
        var pos = new BlockPos(2, 4, 2);
        try {
            // Only the two deterministic difficulties have a guaranteed outcome.
            for (var difficulty : new Difficulty[]{Difficulty.EASY, Difficulty.HARD}) {
                server.setDifficulty(difficulty, true);
                test.assertTrue(level.getDifficulty() == difficulty, "Expected " + difficulty);
                var zombie = test.spawn(EntityType.ZOMBIE, pos.west());
                var villager = test.spawn(EntityType.VILLAGER, pos);
                villager.setVillagerData(villager.getVillagerData().setProfession(VillagerProfession.FARMER));
                villager.setVillagerXp(7);
                villager.setHealth(1);
                test.assertTrue(zombie.doHurtTarget(villager) && !villager.isAlive(), "Expected lethal hit on " + difficulty);
                var converted = test.getEntities(EntityType.ZOMBIE_VILLAGER, pos, 1);
                if (difficulty == Difficulty.EASY) {
                    test.assertTrue(converted.isEmpty(), "Unexpected conversion on Easy");
                } else {
                    test.assertTrue(converted.size() == 1, "Expected one zombie villager on Hard");
                    var result = converted.getFirst();
                    test.assertTrue(result.getVillagerData().getProfession() == VillagerProfession.FARMER
                            && result.getVillagerXp() == 7, "Conversion lost profession or XP");
                }
                zombie.discard();
            }
        } finally {
            server.setDifficulty(original, true);
        }
        test.succeed();
    }
}
