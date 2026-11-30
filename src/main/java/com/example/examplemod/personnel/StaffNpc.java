package com.example.examplemod.personnel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerPlayer;

public final class StaffNpc extends Entity {
    static final EntityDataAccessor<CompoundTag> SETTINGS = SynchedEntityData.defineId(StaffNpc.class, EntityDataSerializers.COMPOUND_TAG);
    public StaffNpc(EntityType<? extends StaffNpc> type, Level level) { super(type, level); setNoGravity(true); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder b) { b.define(SETTINGS, new CompoundTag()); }
    CompoundTag settings() { return entityData.get(SETTINGS).copy(); }
    void configure(CompoundTag settings) { entityData.set(SETTINGS, settings.copy()); }
    @Override protected void addAdditionalSaveData(CompoundTag tag) { tag.put("Personnel", settings()); }
    @Override protected void readAdditionalSaveData(CompoundTag tag) { configure(tag.getCompound("Personnel")); }
    @Override public void onRemovedFromLevel(){
        super.onRemovedFromLevel();
        if(level() instanceof net.minecraft.server.level.ServerLevel level && getRemovalReason()!=null && getRemovalReason().shouldDestroy()){
            if (Merchant.isMerchant(this)) {
                Merchant.release(level, this);
                return;
            }
            StaffComputers.get(level).release(level, getUUID());
            var data=settings();
            if(data.hasUUID("city"))CityStaff.get(level).release(data.getUUID("city"),data.getString("profession"),getUUID());
        }
    }
    @Override public boolean isPickable() { return true; }
    @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) { return false; }
    @Override public InteractionResult interact(Player player, InteractionHand hand) {
        if (!player.getItemInHand(hand).is(Personnel.TERMINAL.get())) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp){
            boolean merchant = Merchant.isMerchant(this);
            if (merchant && !sp.hasPermissions(2)) {
                Merchant.notify(sp, "Торговца может настраивать только оператор");
                return InteractionResult.FAIL;
            }
            if(!merchant && !CityStaff.mayEdit(sp.serverLevel(),sp,this)){
                sp.displayClientMessage(net.minecraft.network.chat.Component.literal("Можно настраивать только NPC своего города"),true);
                return InteractionResult.FAIL;
            }
            StaffNetwork.open(sp,getId(),hand);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }
}
