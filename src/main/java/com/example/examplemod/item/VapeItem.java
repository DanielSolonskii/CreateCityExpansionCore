package com.example.examplemod.item;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class VapeItem extends Item {
    private static final int LETHAL_PUFFS = 150;
    private static final String PUFFS = CreateCityExpansionCore.MODID + ":vape_puffs";
    private static final ResourceKey<DamageType> RADIATION = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "radiation"));

    public VapeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.DRINK;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return 20;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
        if (level instanceof ServerLevel server && user instanceof Player player) {
            Vec3 look = player.getLookAngle();
            Vec3 mouth = player.getEyePosition().add(0, -0.12, 0);
            for (int i = 0; i < 5; i++) {
                Vec3 center = mouth.add(look.scale(0.4 + i * 0.18));
                double spread = 0.035 + i * 0.03;
                server.sendParticles(ParticleTypes.CLOUD, center.x, center.y, center.z,
                        3, spread, spread, spread, 0.015);
            }
            server.playSound(null, player.blockPosition(), SoundEvents.FIRE_EXTINGUISH,
                    SoundSource.PLAYERS, 0.15F, 1.6F);
            player.getCooldowns().addCooldown(this, 40);
            recordPuff(player);
        }
        return stack;
    }

    private static void recordPuff(Player player) {
        CompoundTag data = player.getPersistentData();
        CompoundTag saved = data.getCompound(Player.PERSISTED_NBT_TAG);
        int puffs = saved.getInt(PUFFS) + 1;
        if (puffs >= LETHAL_PUFFS) {
            saved.remove(PUFFS);
            player.hurt(player.damageSources().source(RADIATION), Float.MAX_VALUE);
        } else {
            saved.putInt(PUFFS, puffs);
            data.put(Player.PERSISTED_NBT_TAG, saved);
        }
    }
}
