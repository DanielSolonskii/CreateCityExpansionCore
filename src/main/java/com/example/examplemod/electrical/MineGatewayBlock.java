package com.example.examplemod.electrical;

import com.example.examplemod.machine.MachinePanels;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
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
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MineGatewayBlockEntity(pos, state);
    }
}
