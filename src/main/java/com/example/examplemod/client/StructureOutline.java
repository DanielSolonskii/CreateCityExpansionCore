package com.example.examplemod.client;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.machine.MachineDisplaySource;
import com.example.examplemod.multiblock.StructureInspection;
import com.example.examplemod.quarry.QuarryController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.List;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, value = Dist.CLIENT)
public final class StructureOutline {
    private static final int DURATION = 160;
    private static StructureOutline active;
    private final ClientLevel level;
    private final BlockPos origin;
    private final long expires;
    private List<BlockPos> errors;

    private StructureOutline(ClientLevel level, BlockPos origin, List<BlockPos> errors) {
        this.level = level;
        this.origin = origin;
        this.errors = errors;
        expires = level.getGameTime() + DURATION;
    }

    @SubscribeEvent
    public static void clicked(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ClientLevel level) || event.getHand() != InteractionHand.MAIN_HAND
                || event.getEntity() != Minecraft.getInstance().player) return;
        var pos = event.getPos();
        var state = level.getBlockState(pos);
        if (state.getBlock() instanceof QuarryController && state.getValue(QuarryController.WING))
            pos = QuarryController.other(state, pos);
        if (!level.hasChunkAt(pos)) return;
        if (!level.getBlockState(pos).is(CreateCityExpansionCore.MINE_CONTROLLER.get())
                && (!(level.getBlockEntity(pos) instanceof MachineDisplaySource source)
                    || source.displayRole() != MachineDisplaySource.Role.CONTROLLER)) return;
        var errors = StructureInspection.inspect(level, pos);
        active = errors.isEmpty() ? null : new StructureOutline(level, pos.immutable(), errors);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (active == null) return;
        var world = Minecraft.getInstance().level;
        if (active.level != world || !world.hasChunkAt(active.origin) || world.getGameTime() >= active.expires) {
            active = null;
        } else if ((active.expires - world.getGameTime()) % 10 == 0) {
            active.errors = StructureInspection.inspect(world, active.origin);
            if (active.errors.isEmpty()) active = null;
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (active == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS
                || active.level != Minecraft.getInstance().level) return;
        var camera = event.getCamera().getPosition();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var layer = DrillPlacementOutline.outlineLayer();
        var lines = buffers.getBuffer(layer);
        float alpha = Math.min(.9f, (active.expires - active.level.getGameTime()) / 15f);
        for (var pos : active.errors) {
            if (!active.level.hasChunkAt(pos)) continue;
            var bounds = new AABB(pos).deflate(.035);
            if (!event.getFrustum().isVisible(bounds)) continue;
            boolean missing = active.level.isEmptyBlock(pos);
            LevelRenderer.renderLineBox(event.getPoseStack(), lines, bounds.move(-camera.x, -camera.y, -camera.z),
                    1f, missing ? .76f : .1f, .08f, alpha);
        }
        // The vanilla NO_DEPTH_TEST shard can inherit the active terrain depth state.
        com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
        try {
            buffers.endBatch(layer);
        } finally {
            com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
        }
    }
}
