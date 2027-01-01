package com.example.examplemod.policy;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class ProtectionCapGameTest {
    @GameTest(template = "auger_empty")
    public static void enchantmentCap(GameTestHelper h) {
        for (int epf : new int[]{0, 10, 20, 21, 23, 24, 100}) {
            float damage = CombatRules.getDamageAfterMagicAbsorb(100, epf);
            h.assertTrue(Math.abs(damage - Math.max(5, 100 - 4 * epf)) < 0.001F,
                    "Wrong protection at EPF " + epf + ", remaining damage " + damage);
        }
        var target = new Zombie(h.getLevel());
        float armored = CombatRules.getDamageAfterAbsorb(target, 100, target.damageSources().generic(), 100, 0);
        h.assertTrue(Math.abs(armored - 20) < 0.001F, "The regular armor cap must remain 80%");
        h.succeed();
    }
}
