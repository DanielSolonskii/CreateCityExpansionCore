package com.example.examplemod.livestock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;

/** Local animation only. Hens and feed never become entities in the world. */
final class PoultryScene {
    private static final RenderType HEN = RenderType.entityCutoutNoCull(
            ResourceLocation.withDefaultNamespace("textures/entity/chicken.png"));
    private static final ItemStack GRAIN = new ItemStack(Items.WHEAT_SEEDS);
    private static final ItemStack EGG = new ItemStack(Items.EGG);

    static void draw(FishFarm farm, ModelPart chicken, float partial, PoseStack pose,
                     MultiBufferSource buffers, int overlay) {
        var world=farm.getLevel();
        var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        boolean close=camera.distanceToSqr(farm.getBlockPos().getCenter())<28*28;
        boolean running="RUNNING".equals(farm.telemetry().state());
        double tick=world.getGameTime()+(double)partial;
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-farm.face().toYRot()),.5f,.5f,.5f);
        var skin=buffers.getBuffer(HEN);
        for(int i=0;i<farm.stock.size();i++){
            int side=i%2==0?1:-1;
            boolean nest=i>=4;
            double phase=tick*Math.PI/160+i*2.1;
            double walk=Math.sin(phase);
            double x=.5+side*(nest?5:2.18+.53*walk);
            double z=nest?4.5+(i/2-2)*3:3.55+i*1.67+.78*Math.cos(phase);
            int light=LevelRenderer.getLightColor(world,farm.world(BlockPos.containing(x,nest?2:0,z)));
            pose.pushPose();
            pose.translate(x,nest?2:0,z);
            pose.mulPose(Axis.YP.rotationDegrees(nest?90*side:(float)(side*(Math.toDegrees(phase)-90))));
            float stride=nest?0:(float)Math.sin(tick*.37+i)*.44f;
            float peck=(float)Math.pow(Math.max(0,Math.sin(phase*3)),4);
            chicken.getChild("right_leg").xRot=stride;
            chicken.getChild("left_leg").xRot=-stride;
            for(String part:HEAD){
                var head=chicken.getChild(part);
                head.xRot=.94f*peck;
                head.yRot=.32f*(float)Math.sin(phase*2);
            }
            float flap=(float)Math.pow(Math.max(0,Math.cos(phase*1.4)),22);
            chicken.getChild("right_wing").zRot=flap*(float)(.65+.5*Math.sin(tick*.85));
            chicken.getChild("left_wing").zRot=-chicken.getChild("right_wing").zRot;
            pose.translate(0,.06*Math.abs(stride),0);
            pose.scale(.94f,nest?-.78f:-.94f,.94f);
            pose.translate(0,-1.5,0);
            chicken.render(pose,skin,light,overlay);
            pose.popPose();
        }
        if(close){
            int light=LevelRenderer.getLightColor(world,farm.world(new BlockPos(0,1,6)));
            if(farm.feedCount()>0 || running){
                for(int n=0;n<16;n++){
                    double progress=(n+(running?tick/15:0))%16/16;
                    item(GRAIN,.5+.18*Math.sin(n*37),1.045,10-progress*7.9,.45f,true,pose,buffers,light,overlay);
                }
            }
            if(running) {
                for(int n=0;n<4;n++){
                    double t=(tick/12+n*.25)%1;
                    item(GRAIN,.5+.14*Math.sin(n*5),1.38-.34*t*t,9.96-.61*t,.32f,false,pose,buffers,light,overlay);
                }
            }
            for(int i=4;i<farm.stock.size();i++){
                int side=i%2==0?1:-1;
                item(EGG,.5+side*4.72,2.115,4.24+(i/2-2)*3,.38f,false,pose,buffers,light,overlay);
            }
        }
        pose.popPose();
    }

    private static final String[] HEAD={"head","beak","red_thing"};

    private static void item(ItemStack stack,double x,double y,double z,float scale,boolean flat,
                             PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        pose.pushPose();
        pose.translate(x,y,z);
        pose.mulPose(flat?Axis.XP.rotationDegrees(90):Axis.YP.rotationDegrees(x<.5f?125:55));
        pose.scale(scale,scale,scale);
        Minecraft.getInstance().getItemRenderer().renderStatic(stack,ItemDisplayContext.FIXED,
                light,overlay,pose,buffers,Minecraft.getInstance().level,0);
        pose.popPose();
    }
}
