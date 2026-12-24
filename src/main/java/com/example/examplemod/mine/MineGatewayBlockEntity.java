package com.example.examplemod.mine;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import net.minecraft.world.item.ItemStack;

public final class MineGatewayBlockEntity extends BlockEntity {

    private static final String OUTPUT_TAG = "Output";
    // Refreshed by the assembled mine, never trusted from saved block data.
    private BlockPos mine;
    private final MineGatewayBuffer output = new MineGatewayBuffer(this::setChanged);

    void bindMine(BlockPos controller) {
        mine=controller.immutable();
    }

    private MineControllerBlockEntity mineController() {
        if (mine==null || level==null || !level.hasChunkAt(mine)) return null;
        if (level.getBlockEntity(mine) instanceof MineControllerBlockEntity controller
                && controller.isCommissioned() && worldPosition.equals(controller.getVisualGateway())) return controller;
        mine=null;
        return null;
    }

    public boolean collect(net.minecraft.server.level.ServerPlayer player) {
        var controller=mineController();
        return controller!=null && MineDelivery.collect(player,controller,this);
    }

    private final IItemHandler externalOutput = new IItemHandler() {
        private IItemHandler inventory() {
            if (mineController()!=null) return output.handler();
            var input = com.example.examplemod.crystal.Crystallizer.inputAt(level, worldPosition);
            if (input == null) input = com.example.examplemod.agro.Agro.inputAt(level, worldPosition);
            if (input == null) input = com.example.examplemod.livestock.Fishery.inputAt(level,worldPosition);
            return input == null ? output.handler() : input;
        }

        @Override
        public int getSlots() {
            return inventory().getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return inventory().getStackInSlot(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (mineController()!=null) return stack;
            var input = com.example.examplemod.crystal.Crystallizer.inputAt(level, worldPosition);
            if (input == null) input = com.example.examplemod.agro.Agro.inputAt(level, worldPosition);
            if (input == null) input = com.example.examplemod.livestock.Fishery.inputAt(level,worldPosition);
            if (input != null) return input.insertItem(slot, stack, simulate);
            if (slot != 0 || !(level instanceof net.minecraft.server.level.ServerLevel server)) return stack;
            int accepted=com.example.examplemod.defense.DefenseBattery.insert(server,worldPosition,stack,simulate);
            return accepted==0?stack:stack.copyWithCount(stack.getCount()-accepted);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return inventory().extractItem(slot, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return inventory().getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            if (mineController()!=null) return false;
            var input = com.example.examplemod.crystal.Crystallizer.inputAt(level, worldPosition);
            if (input == null) input = com.example.examplemod.agro.Agro.inputAt(level, worldPosition);
            if (input == null) input = com.example.examplemod.livestock.Fishery.inputAt(level,worldPosition);
            if (input != null) return input.isItemValid(slot,stack);
            return slot==0 && level instanceof net.minecraft.server.level.ServerLevel server
                    && com.example.examplemod.defense.DefenseBattery.insert(server,worldPosition,stack,true)>0;
        }
    };

    public MineGatewayBlockEntity(BlockPos pos, BlockState state) {
        super(CreateCityExpansionCore.MINE_GATEWAY_BLOCK_ENTITY.get(), pos, state);
    }

    public MineGatewayBuffer output() {
        return output;
    }

    public IItemHandler itemHandler() {
        return externalOutput;
    }

    @Override
    protected void saveAdditional(
            CompoundTag tag,
            HolderLookup.Provider registries
    ) {
        super.saveAdditional(tag, registries);
        tag.put(OUTPUT_TAG, output.serialize(registries));
    }

    @Override
    protected void loadAdditional(
            CompoundTag tag,
            HolderLookup.Provider registries
    ) {
        super.loadAdditional(tag, registries);
        if (tag.contains(OUTPUT_TAG)) {
            output.deserialize(registries, tag.getCompound(OUTPUT_TAG));
        }
    }
}
