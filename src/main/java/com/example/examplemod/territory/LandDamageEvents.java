package com.example.examplemod.territory;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.MinecartItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public final class LandDamageEvents {
    private LandDamageEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void detonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        LandGuard.filterExplosion(level, event.getAffectedBlocks());
        // Leave combat with players and monsters to the server's own rules.
        event.getAffectedEntities().removeIf(entity -> !(entity instanceof Player || entity instanceof Enemy)
                && LandGuard.protectedAt(level, position(entity)));
    }

    @SubscribeEvent
    public static void destroy(LivingDestroyBlockEvent event) {
        if (LandGuard.protectedAt(event.getEntity().level(), event.getPos())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void trample(BlockEvent.FarmlandTrampleEvent event) {
        if (event.getLevel() instanceof ServerLevel level && LandGuard.protectedAt(level, event.getPos())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void place(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getEntity() instanceof ServerPlayer) return;
        if (LandGuard.protectedAt(level, event.getPos())
                || event instanceof BlockEvent.EntityMultiPlaceEvent multi && multi.getReplacedBlockSnapshots()
                        .stream().anyMatch(snapshot -> LandGuard.protectedAt(level, snapshot.getPos()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void mobGriefing(EntityMobGriefingEvent event) {
        var entity = event.getEntity();
        // Snow trails are checked per destination, after vanilla's mobGriefing check.
        if (!event.canGrief() || !(entity instanceof Enemy)
                || !(entity.level() instanceof ServerLevel level)) return;
        var pos = entity.blockPosition();
        // Endermen pick up blocks without a destroy event. A 5x5 area meets at most four plots.
        if (entity instanceof EnderMan
                ? LandGuard.protectedAt(level, pos.offset(-2, 0, -2)) || LandGuard.protectedAt(level, pos.offset(2, 0, -2))
                    || LandGuard.protectedAt(level, pos.offset(-2, 0, 2)) || LandGuard.protectedAt(level, pos.offset(2, 0, 2))
                : LandGuard.protectedAt(level, pos)) {
            event.setCanGrief(false);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void ignitionAndCarts(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var item = event.getItemStack().getItem();
        boolean adjacent = item instanceof FlintAndSteelItem || item instanceof FireChargeItem
                || item instanceof HangingEntityItem || item instanceof ArmorStandItem;
        if (!adjacent && !(item instanceof MinecartItem)) return;
        var pos = event.getPos();
        if (!LandGuard.canEdit(player.serverLevel(), player, pos)
                || adjacent && !LandGuard.canEdit(player.serverLevel(), player, pos.relative(event.getHitVec().getDirection()))) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    private static BlockPos position(Entity entity) {
        return entity instanceof BlockAttachedEntity attached ? attached.getPos() : entity.blockPosition();
    }

    private static boolean protectedDecoration(Entity entity, Entity actor) {
        if (!(entity instanceof BlockAttachedEntity || entity instanceof ArmorStand)
                || !(entity.level() instanceof ServerLevel level)) return false;
        return actor instanceof ServerPlayer player ? !LandGuard.canEdit(level, player, position(entity))
                : LandGuard.protectedAt(level, position(entity));
    }

    @SubscribeEvent
    public static void damage(EntityInvulnerabilityCheckEvent event) {
        var source = event.getSource();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        var victim = event.getEntity();
        if (protectedDecoration(victim, source.getDirectEntity())) {
            event.setInvulnerable(true);
        } else if ((victim instanceof Animal || victim instanceof AbstractVillager)
                && victim.level() instanceof ServerLevel level
                && (source.getEntity() instanceof ServerPlayer player
                    ? !LandGuard.canEdit(level, player, victim.blockPosition())
                    : source.getDirectEntity() instanceof Projectile && LandGuard.protectedAt(level, victim.blockPosition()))) {
            event.setInvulnerable(true);
        }
    }

    @SubscribeEvent
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        if (protectedDecoration(event.getTarget(), event.getEntity())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void interactAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (protectedDecoration(event.getTarget(), event.getEntity())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }
}
