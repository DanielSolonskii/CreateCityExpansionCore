package com.example.examplemod.outpost;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.projectile.Projectile;

/** Native interaction hitbox, only present during an exposed phase. Never stored in chunk NBT. */
final class OutpostTarget extends Interaction {
    private final OutpostBattle battle;

    OutpostTarget(OutpostBattle battle) {
        super(EntityType.INTERACTION, battle.world);
        this.battle = battle;
        CompoundTag tag = new CompoundTag();
        tag.putFloat("width",2.8f);
        tag.putFloat("height",2.8f);
        tag.putBoolean("response",true);
        readAdditionalSaveData(tag);
        refreshDimensions();
        addTag("ccec_outpost_part");
    }
    @Override public boolean canBeHitByProjectile() { return true; }
    @Override public boolean isAttackable() { return true; }
    @Override public boolean shouldBeSaved() { return false; }
    @Override public boolean skipAttackInteraction(Entity entity) { return false; }
    @Override public boolean hurt(DamageSource source, float amount) {
        if (isRemoved() || !(source.getEntity() instanceof ServerPlayer player)) return false;
        Entity direct = source.getDirectEntity();
        if (direct != player && !(direct instanceof Projectile)) return false;
        return battle.hit(player,amount);
    }
}
