package com.example.examplemod.electrical;

import com.example.examplemod.machine.MachinePanels;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import com.example.examplemod.machine.MachineDisplayBlockEntity;
import com.example.examplemod.machine.MachineDisplaySource;
import com.example.examplemod.mine.MineControllerBlockEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import com.example.examplemod.mine.MineGatewayBlockEntity;

public class MineGatewayBlock extends Block implements EntityBlock {

    public MineGatewayBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(MachinePanels.COLOR, MachinePanels.DEFAULT_COLOR));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MachinePanels.COLOR);
    }

    @Override protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack,
            BlockState state, net.minecraft.world.level.Level level, BlockPos pos, net.minecraft.world.entity.player.Player player,
            net.minecraft.world.InteractionHand hand, net.minecraft.world.phys.BlockHitResult hit) {
        if (!stack.is(com.example.examplemod.defense.DefenseBattery.SHELL.get())) return super.useItemOn(stack,state,level,pos,player,hand,hit);
        if (level instanceof net.minecraft.server.level.ServerLevel server) {
            var city=com.example.examplemod.city.CityManager.get(server).getCityAt(level.dimension().location(),pos);
            if(city==null || !city.hasMember(player.getUUID())) return net.minecraft.world.ItemInteractionResult.FAIL;
            int accepted=com.example.examplemod.defense.DefenseBattery.insert(server,pos,stack,false);
            if(accepted==0)return net.minecraft.world.ItemInteractionResult.FAIL;
            stack.shrink(accepted);
        }
        return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        // Consume an empty-hand click locally too, so it cannot also place a block from the off hand.
        if (level.isClientSide && player.getMainHandItem().isEmpty()) {
            for (var face : Direction.values()) {
                var cell=pos.relative(face);
                if (level.hasChunkAt(cell) && level.getBlockEntity(cell) instanceof MachineDisplayBlockEntity screen
                        && screen.displayRole()==MachineDisplaySource.Role.OUTPUT
                        && screen.boundController() instanceof MineControllerBlockEntity mine
                        && pos.equals(mine.getVisualGateway())) return InteractionResult.SUCCESS;
            }
        }
        if (player instanceof ServerPlayer user && level.getBlockEntity(pos) instanceof MineGatewayBlockEntity gate
                && gate.collect(user)) return InteractionResult.CONSUME;
        return InteractionResult.PASS;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MineGatewayBlockEntity(pos, state);
    }
}
