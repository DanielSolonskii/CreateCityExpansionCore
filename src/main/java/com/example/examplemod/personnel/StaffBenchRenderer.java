package com.example.examplemod.personnel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.model.data.ModelData;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class StaffBenchRenderer implements BlockEntityRenderer<StaffBench> {
    private static ModelResourceLocation part(String name) {
        return ModelResourceLocation.standalone(Personnel.id("block/staff_bench/"+name));
    }
    private static final ModelResourceLocation DRIVING=part("driving"), DRIVEN=part("driven"), NEEDLE=part("needle");
    @SubscribeEvent public static void models(ModelEvent.RegisterAdditional event) {
        event.register(DRIVING); event.register(DRIVEN); event.register(NEEDLE);
    }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(StaffBench.TYPE.get(),context -> new StaffBenchRenderer());
    }
    @Override public void render(StaffBench bench,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if (bench.getLevel()==null) return;
        float time=(bench.getLevel().getGameTime()%3600)+partial;
        drawParts(bench.getBlockState(),time,pose,buffers,light,overlay);
    }

    static void drawParts(BlockState state,float time,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        pose.pushPose();
        var facing=state.getValue(HorizontalDirectionalBlock.FACING);
        pose.rotateAround(Axis.YP.rotationDegrees(180-facing.toYRot()),.5f,.5f,.5f);
        // Ten teeth drive nine. Both shafts return to their starting phase after 3600 ticks.
        rotate(DRIVING,5.1f,8.4f,time*.9f,state,pose,buffers,light,overlay);
        rotate(DRIVEN,11.8f,7.6f,-time,state,pose,buffers,light,overlay);
        rotate(NEEDLE,2.9f,12.8f,28+(float)Math.sin(time*Math.PI/50)*13,state,pose,buffers,light,overlay);
        pose.popPose();
    }

    private static void rotate(ModelResourceLocation part,float x,float y,float angle,BlockState state,
                               PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var mc=Minecraft.getInstance();
        pose.pushPose();
        pose.rotateAround(Axis.ZP.rotationDegrees(angle),x/16,y/16,0);
        // Only the gear models have tinted quads; the gauge keeps its original colours.
        final float metalShade=.72f;
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(RenderType.solid()),state,
                mc.getModelManager().getModel(part),metalShade,metalShade,metalShade,light,overlay,ModelData.EMPTY,RenderType.solid());
        pose.popPose();
    }
}
