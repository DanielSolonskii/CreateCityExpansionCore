package com.example.examplemod.mine;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;

/** Shared item budget, with space for partial stacks and unstackable products. */
public class GatewayInventory extends ItemStackHandler {
    public static final int CAPACITY = 640;
    private static final int BASE = CAPACITY / 64;
    private final Runnable changed;
    private int used;
    private int visible = BASE;

    public GatewayInventory(Runnable changed) {
        super(CAPACITY);
        this.changed = changed;
    }

    public int count() { return used; }

    // Keep automation scans short. Always expose a spare slot for a new item type.
    @Override public int getSlots() { return visible; }

    @Override protected int getStackLimit(int slot, ItemStack stack) {
        return Math.min(super.getStackLimit(slot, stack), CAPACITY - used + stacks.get(slot).getCount());
    }

    @Override public void setStackInSlot(int slot, ItemStack stack) {
        if (!stack.isEmpty() && stack.getCount() > getStackLimit(slot,stack))
            throw new IllegalArgumentException("Gateway capacity exceeded");
        super.setStackInSlot(slot,stack);
    }

    @Override protected void onContentsChanged(int slot) {
        recount(Math.max(visible,slot+1));
        changed.run();
    }

    private void recount(int end) {
        used=0;
        int last=-1;
        for(int i=0;i<end;i++){
            var stack=stacks.get(i);
            if(stack.isEmpty())continue;
            used+=stack.getCount();
            last=i;
        }
        visible=Math.clamp(last+(used<CAPACITY?2:1),BASE,CAPACITY);
    }

    @Override public void deserializeNBT(HolderLookup.Provider provider, CompoundTag tag) {
        // Old input inventories stored Size=9. Preserve slot numbers, discard the obsolete size.
        var data=tag.copy();
        data.putInt("Size",CAPACITY);
        super.deserializeNBT(provider,data);
        recount(CAPACITY);
    }
}
