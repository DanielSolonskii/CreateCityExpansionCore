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
    private static final EntityDataAccessor<Long> ARRIVAL_START = SynchedEntityData.defineId(StaffNpc.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> ARRIVAL_HEIGHT = SynchedEntityData.defineId(StaffNpc.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Long> CLICK_START = SynchedEntityData.defineId(StaffNpc.class, EntityDataSerializers.LONG);

    void beginArrival() {
        double limit = Math.min(32, level().getMaxBuildHeight() - getBoundingBox().maxY);
        if (limit <= 0) return;
        var rise = new net.minecraft.world.phys.Vec3(0, limit, 0);
        double height = Entity.collideBoundingBox(this, rise, getBoundingBox(), level(), java.util.List.of()).y;
        entityData.set(ARRIVAL_HEIGHT, (float) height);
        entityData.set(ARRIVAL_START, level().getGameTime());
    }

    float arrivalOffset(float partial) {
        float height = entityData.get(ARRIVAL_HEIGHT);
        if (height <= 0) return 0;
        float age = Math.max(0, level().getGameTime() - entityData.get(ARRIVAL_START) + partial);
        return Math.max(0, height - age * age / 18f);
    }

    float clickSeconds(float partial) {
        long start = entityData.get(CLICK_START);
        return start < 0 ? -1 : Math.max(0, level().getGameTime() - start + partial) / 20f;
    }

    public StaffNpc(EntityType<? extends StaffNpc> type, Level level) { super(type, level); setNoGravity(true); }
    @Override protected void defineSynchedData(SynchedEntityData.Builder b) { b.define(SETTINGS, new CompoundTag()); b.define(ARRIVAL_START, -1L); b.define(ARRIVAL_HEIGHT, 0f); b.define(CLICK_START, -1L); }
    CompoundTag settings() { return entityData.get(SETTINGS).copy(); }
    void configure(CompoundTag settings) {
        var before = entityData.get(SETTINGS).getCompound("style");
        var after = settings.getCompound("style");
        if (!before.getString("$clip").equals(after.getString("$clip")) ||
                !before.getString("$playback").equals(after.getString("$playback")) ||
                !entityData.get(SETTINGS).getString("model").equals(settings.getString("model"))) {
            entityData.set(CLICK_START, -1L);
        }
        entityData.set(SETTINGS, settings.copy());
    }
    @Override protected void addAdditionalSaveData(CompoundTag tag) { tag.put("Personnel", settings()); }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        var settings = tag.getCompound("Personnel").copy();
        if (settings.contains("model")) settings.putString("model", StaffCatalog.currentModel(settings.getString("model")));
        configure(settings);
    }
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
        var style = entityData.get(SETTINGS).getCompound("style");
        boolean onClick = style.getString("$playback").equals("click") && !style.getString("$clip").isEmpty();
        if (onClick && !level().isClientSide) entityData.set(CLICK_START, level().getGameTime());
        if (onClick && !player.getItemInHand(hand).is(Personnel.TERMINAL.get())
                && !player.getOffhandItem().is(Personnel.TERMINAL.get())) return InteractionResult.sidedSuccess(level().isClientSide);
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
