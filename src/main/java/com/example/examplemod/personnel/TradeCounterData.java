package com.example.examplemod.personnel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import java.util.UUID;

final class TradeCounterData extends BlockEntity {
    private UUID identity = UUID.randomUUID();
    private UUID merchant;
    private CompoundTag trade = new CompoundTag();
    private final Merchant.Offer[] offers = new Merchant.Offer[Merchant.SLOTS];

    TradeCounterData(BlockPos pos, BlockState state) {
        super(TradeCounter.TYPE.get(), pos, state);
    }

    UUID identity() { return identity; }
    UUID merchant() { return merchant; }
    boolean buying() { return trade.getBoolean("buying"); }

    Merchant.Offer offer(int slot) {
        return slot >= 0 && slot < offers.length ? offers[slot] : null;
    }

    void configure(UUID owner, CompoundTag settings) {
        merchant = owner;
        if (level != null) loadOffers(settings, level.registryAccess());
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("identity")) identity = tag.getUUID("identity");
        merchant = tag.hasUUID("merchant") ? tag.getUUID("merchant") : null;
        loadOffers(tag.getCompound("trade"), registries);
    }

    private void loadOffers(CompoundTag data, HolderLookup.Provider registries) {
        trade = data.copy();
        for (int slot = 0; slot < offers.length; slot++)
            offers[slot] = Merchant.Offer.load(trade.getCompound("slot" + slot), registries);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID("identity", identity);
        if (merchant != null) tag.putUUID("merchant", merchant);
        tag.put("trade", trade.copy());
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

