package com.example.examplemod.territory;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public final class LandEnvironmentEvents {
    private static final String ORIGIN = "ccec:land_origin";
    private static final String DIMENSION = "ccec:land_dimension";

    private LandEnvironmentEvents() {}

    @SubscribeEvent
    public static void checkPistonHead(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var face = event.getFaceOffsetPos();
        if (!LandGuard.sameDomain(level, event.getPos(), face)) {
            event.setCanceled(true);
            return;
        }
        // An early sticky retraction can call finalTick on a moving block without using the resolver.
        if (!event.getPistonMoveType().isExtend && event.getState().is(Blocks.STICKY_PISTON)) {
            var pull = face.relative(event.getDirection());
            if (!LandGuard.sameDomain(level, event.getPos(), pull)
                    && (!level.hasChunkAt(pull) || level.getBlockState(pull).is(Blocks.MOVING_PISTON))) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void checkFluidPlacement(BlockEvent.FluidPlaceBlockEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (event.getNewState().is(BlockTags.FIRE) && LandGuard.protectedAt(level, event.getPos())
                || !LandGuard.canTransfer(level, event.getLiquidPos(), event.getPos())) {
            // EventHooks.fireFluidPlaceBlockEvent returns getNewState() even when cancelled.
            event.setNewState(event.getOriginalState());
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void rememberLandOrigin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity entity = event.getEntity();
        if (!(entity instanceof FallingBlockEntity || entity instanceof MinecartHopper || entity instanceof SnowGolem)) return;
        // Vanilla's falling-block start position isn't saved. Preserve the origin across
        // chunk unloads and portals, without looking up any chunks during entity loading.
        var data = entity.getPersistentData();
        if (data.contains(ORIGIN, Tag.TAG_LONG)) return;
        data.putLong(ORIGIN, entity.blockPosition().asLong());
        data.putString(DIMENSION, level.dimension().location().toString());
    }

    public static boolean canAffectLand(Entity entity, BlockPos target) {
        var level = entity.level();
        var data = entity.getPersistentData();
        if (!data.contains(ORIGIN, Tag.TAG_LONG)
                || !level.dimension().location().toString().equals(data.getString(DIMENSION))) {
            return !LandGuard.protectedAt(level, target);
        }
        return LandGuard.canTransfer(level, BlockPos.of(data.getLong(ORIGIN)), target);
    }
}
