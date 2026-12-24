package com.example.examplemod.cargo.center;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;


/** The economy save owns the contents. This disposable entity only presents the order. */
@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class AirdropCrate extends Entity {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","airdrop_crate");
    public static EntityType<AirdropCrate> type;
    private static final EntityDataAccessor<Boolean> FLYING =
            SynchedEntityData.defineId(AirdropCrate.class,EntityDataSerializers.BOOLEAN);

    @SubscribeEvent public static void register(RegisterEvent event) {
        event.register(Registries.ENTITY_TYPE,ID,() -> type = EntityType.Builder
                .<AirdropCrate>of(AirdropCrate::new,MobCategory.MISC).sized(1,1)
                .clientTrackingRange(10).updateInterval(1).noSave().noSummon().fireImmune().build(ID.toString()));
    }

    private double tx, ty, tz;
    private int steps;

    AirdropCrate(EntityType<? extends AirdropCrate> type, Level level) {
        super(type,level);
        noPhysics = true;
        setInvulnerable(true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(FLYING,true); }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override public boolean isPickable() { return !flying(); }
    public boolean flying() { return entityData.get(FLYING); }
    void land() { entityData.set(FLYING,false); }

    // The one-block hitbox normally disappears before the 80-block drop begins.
    @Override public boolean shouldRenderAtSqrDistance(double distance) {
        return (flying() && distance < 160.0*160.0) || super.shouldRenderAtSqrDistance(distance);
    }

    @Override public AABB getBoundingBoxForCulling() {
        return flying() ? getBoundingBox().inflate(1.6,0,1.6).expandTowards(0,3.5,0) : getBoundingBox();
    }

    @Override public void lerpTo(double x,double y,double z,float yaw,float pitch,int duration) {
        tx=x; ty=y; tz=z; steps=2;
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (steps > 0) {
                setPos(getX()+(tx-getX())/steps,getY()+(ty-getY())/steps,getZ()+(tz-getZ())/steps);
                steps--;
            }
        } else MasterAirdrop.update(this);
    }

    @Override public InteractionResult interact(Player player,InteractionHand hand) {
        if (flying()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer buyer && hand == InteractionHand.MAIN_HAND)
            MasterAirdrop.collect(buyer,this);
        return InteractionResult.sidedSuccess(level().isClientSide);
    }
}
