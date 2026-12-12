package com.example.examplemod.agro;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.resources.ResourceLocation;

final class ChalkRenderer implements BlockEntityRenderer<ChalkDrawing> {
    private static final RenderType CHALK=RenderType.entityCutoutNoCull(
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));

    public void render(ChalkDrawing board,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var face=board.getBlockState().getValue(Chalkboard.FACING);
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-face.toYRot()),.5f,.5f,.5f);
        pose.translate(15.25/16,15.25/16,13.97/16);
        float unit=14.5f/16/ChalkDrawing.SIDE;
        pose.scale(-unit,-unit,unit);
        var buffer=buffers.getBuffer(CHALK);
        for (int y=0;y<ChalkDrawing.SIDE;y++) {
            for (int x=0;x<ChalkDrawing.SIDE;) {
                byte ink=board.at(x,y);
                int end=x+1;
                while (end<ChalkDrawing.SIDE && board.at(end,y)==ink) end++;
                if (ink!=0) {
                    int color=ChalkDrawing.color(ink);
                    pixel(buffer,pose.last(),x,y,color,light,overlay);
                    pixel(buffer,pose.last(),x,y+1,color,light,overlay);
                    pixel(buffer,pose.last(),end,y+1,color,light,overlay);
                    pixel(buffer,pose.last(),end,y,color,light,overlay);
                }
                x=end;
            }
        }
        pose.popPose();
    }

    private static void pixel(VertexConsumer out,PoseStack.Pose pose,int x,int y,int color,int light,int overlay) {
        out.addVertex(pose.pose(),x,y,0).setColor(color).setUv(.5f,.5f).setOverlay(overlay)
                .setLight(light).setNormal(pose,0,0,-1);
    }
}
