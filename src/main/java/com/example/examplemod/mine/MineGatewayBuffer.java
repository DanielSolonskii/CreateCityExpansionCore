package com.example.examplemod.mine;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;

public final class MineGatewayBuffer {

    public static final int SLOT_COUNT = GatewayInventory.CAPACITY;
    private final GatewayInventory handler;

    public MineGatewayBuffer(Runnable changedCallback) {
        handler = new GatewayInventory(changedCallback);
    }

    public ItemStackHandler handler() {
        return handler;
    }

    public boolean canInsert(ItemStack stack) {
        return stack.getCount() <= totalCapacity()-itemCount() && insertAcrossSlots(stack.copy(), true).isEmpty();
    }

    public void insertExact(ItemStack stack) {
        if (!canInsert(stack)) throw new IllegalStateException("Gateway is full");
        ItemStack remainder = insertAcrossSlots(stack.copy(), false);
        if (!remainder.isEmpty()) {
            throw new IllegalStateException(
                    "Gateway capacity changed during an atomic mine operation"
            );
        }
    }

    public int itemCount() {
        return handler.count();
    }

    public int totalCapacity() {
        return GatewayInventory.CAPACITY;
    }

    public CompoundTag serialize(HolderLookup.Provider registries) {
        java.util.List<MineGatewayStoredStack> stacks = new java.util.ArrayList<>();
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!stack.isEmpty()) {
                stacks.add(new MineGatewayStoredStack(
                        slot,
                        BuiltInRegistries.ITEM.getKey(stack.getItem()),
                        stack.getCount()
                ));
            }
        }
        return MineGatewayStorageCodec.save(stacks);
    }

    public void deserialize(
            HolderLookup.Provider registries,
            CompoundTag tag
    ) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            handler.setStackInSlot(slot, ItemStack.EMPTY);
        }
        for (MineGatewayStoredStack stored : MineGatewayStorageCodec.load(tag)) {
            if (stored.count()>totalCapacity()-itemCount()) continue;
            BuiltInRegistries.ITEM.getOptional(stored.itemId()).filter(item -> stored.count()<=item.getDefaultMaxStackSize()).ifPresent(item ->
                    handler.setStackInSlot(
                            stored.slot(),
                            new ItemStack(item, stored.count())
                    )
            );
        }
    }

    private ItemStack insertAcrossSlots(ItemStack input, boolean simulate) {
        ItemStack remainder = input;
        for (int slot = 0; slot < handler.getSlots() && !remainder.isEmpty(); slot++) {
            remainder = handler.insertItem(slot, remainder, simulate);
        }
        return remainder;
    }
}
