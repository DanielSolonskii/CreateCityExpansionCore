package com.example.examplemod.cargo;

import com.example.examplemod.cargo.center.CenterState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

/** Physical public counter. Orders are server-side and expose no item capability. */
public final class CargoPickupBlock extends Block {
    public CargoPickupBlock(Properties properties) {
        super(properties);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer buyer) {
            PacketDistributor.sendToPlayer(buyer, new CenterState(CargoDeliveryReceipts.pickupView(buyer, pos, true)));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
