package com.example.examplemod.territory;

import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

public final class LandInventory {
    private LandInventory() {}

    public static Object guardLinkedInventory(InvManipulationBehaviour transfer, Object handler) {
        if (handler == null || !(transfer.getWorld() instanceof ServerLevel level)) return handler;
        var target = transfer.getTarget().getConnectedPos();
        if (!LandGuard.canTransfer(level, transfer.getPos(), target)) return null;
        // A capability cached before a land purchase may still span two chest halves.
        if (handler instanceof InvWrapper wrapper && wrapper.getInv() instanceof CompoundContainer) {
            if (!level.hasChunkAt(target)) return null;
            var state = level.getBlockState(target);
            if (state.getBlock() instanceof ChestBlock && (state.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                    || !LandGuard.sameDomain(level, target, target.relative(ChestBlock.getConnectedDirection(state))))) {
                return level.getBlockEntity(target) instanceof ChestBlockEntity chest ? new InvWrapper(chest) : null;
            }
        }
        return handler;
    }
}
