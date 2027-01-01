package com.example.examplemod.territory;

import net.minecraft.core.BlockPos;

/** CBC carriages have no block controller. They must never get the stationary return path. */
public interface MountedCannon {
    BlockPos ccec$mount();
}
