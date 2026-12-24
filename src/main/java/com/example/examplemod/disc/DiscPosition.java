package com.example.examplemod.disc;

import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

public final class DiscPosition {
    private static final boolean SABLE = ModList.get().isLoaded("sable");

    private DiscPosition() {}

    public static Vec3 world(Level level, BlockPos pos) {
        Vec3 center = pos.getCenter();
        return SABLE ? SableCompanion.INSTANCE.projectOutOfSubLevel(level, center) : center;
    }
}
