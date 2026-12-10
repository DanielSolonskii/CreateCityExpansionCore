package com.example.examplemod.agro;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

final class LabRenderer implements BlockEntityRenderer<Lab> {
    @Override public AABB getRenderBoundingBox(Lab lab) { return new AABB(lab.getBlockPos()).inflate(7); }

    @Override public void render(Lab lab,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var meter=lab.telemetry();
        var level=lab.getLevel();
        var facing=lab.getBlockState().getValue(Agro.Controller.FACING);
        boolean running=meter.state().equals("RUNNING");
        float time=(level.getGameTime()%1200)+partial;
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-facing.toYRot()),.5f,.5f,.5f);
        pose.pushPose();
        pose.scale(1/16f,1/16f,1/16f);
        pose.rotateAround(Axis.XP.rotationDegrees(45),8,11.53f,7.95f);
        pose.translate(6.195,12.01,6.79);
        float angle=running? (float)(55-110*meter.production().progress()+1.3*Math.sin(time*.35)) : 55;
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotationDegrees(angle));
        box(pose,buffers,light,overlay,Blocks.BLACK_CONCRETE,0,1.07,0,.14,2.22,.08);
        pose.popPose();
        box(pose,buffers,LightTexture.FULL_BRIGHT,overlay,running?Blocks.LIME_CONCRETE:
                meter.assembled()?Blocks.ORANGE_CONCRETE:Blocks.RED_CONCRETE,0,.01,0,.39,.39,.15);
        pose.popPose();
        if (running && lab.modernEffects()) {
            pose.translate(-.5,1.82,4.5);
            box(pose,buffers,light,overlay,Blocks.LIME_TERRACOTTA,0,0,0,.73,.06,.73);
            pose.mulPose(Axis.YP.rotationDegrees(time*9));
            for (int i=0;i<3;i++) {
                pose.mulPose(Axis.YP.rotationDegrees(120));
                box(pose,buffers,light,overlay,Blocks.LIME_CONCRETE,.245,.034,0,.057,.01,.13);
            }
        }
        pose.popPose();
    }
    private static void box(PoseStack pose,MultiBufferSource buffers,int light,int overlay,Block block,
                            double x,double y,double z,double w,double h,double depth) {
        pose.pushPose();
        pose.translate(x-w/2,y-h/2,z-depth/2);
        pose.scale((float)w,(float)h,(float)depth);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(block.defaultBlockState(),pose,buffers,light,overlay);
        pose.popPose();
    }
}
