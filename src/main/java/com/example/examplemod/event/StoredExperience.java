package com.example.examplemod.event;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.Vec3;

/** Once stored as fluid or items, XP has already had its chance at a pickup bonus. */
public final class StoredExperience {
    private static final String TAG = "createcityexpansioncore:stored_xp";

    public static boolean stored(ExperienceOrb orb) {
        return orb.getTags().contains(TAG);
    }

    public static ExperienceOrb mark(ExperienceOrb orb) {
        orb.addTag(TAG);
        return orb;
    }

    public static void release(ServerLevel level, Vec3 pos, int amount) {
        // Vanilla award can merge straight into an unmarked orb before EntityJoinLevelEvent.
        while (amount > 0) {
            int value = ExperienceOrb.getExperienceValue(amount);
            level.addFreshEntity(mark(new ExperienceOrb(level, pos.x, pos.y, pos.z, value)));
            amount -= value;
        }
    }
}
