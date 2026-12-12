package com.example.examplemod.quarry;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;

/** Common clock with the carriage. No world edits, item entities or particle packets. */
final class QuarryLights {
    private static final RenderType LENS=RenderType.entityTranslucent(
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));
    private static final RenderType CRACKS=RenderType.entityTranslucent(
            ResourceLocation.withDefaultNamespace("textures/block/destroy_stage_6.png"));
    private static final BlockPos BEACON=new BlockPos(-4,2,10);

    static void draw(QuarryMachine machine,QuarryPlan plan,double time,PoseStack pose,MultiBufferSource buffers){
        var level=machine.getLevel();
        var facing=machine.getBlockState().getValue(QuarryController.FACING);
        String mode=machine.telemetry().state();
        boolean running="RUNNING".equals(mode);
        var beacon=plan.plan.worldPosition(BEACON,machine.getBlockPos(),facing);
        if(level.getBlockState(beacon).is(Blocks.SEA_LANTERN)){
            int tint=switch(mode){
                case "RUNNING" -> 0x0049f7a2;
                case "PAUSED","OUTPUT_BLOCKED" -> 0x00ffae25;
                default -> 0x00ff4535;
            };
            pose.pushPose();
            pose.translate(-3.5,2.5,10.5);
            var vertices=buffers.getBuffer(LENS);
            for(int i=0;i<4;i++){
                pose.mulPose(Axis.YP.rotationDegrees(90));
                int alpha=running?(int)(163+62*Math.sin(time*.12)):196;
                square(pose,vertices,.435f,.503f,tint|(alpha<<24));
            }
            pose.popPose();
        }
        if(!running || machine.bridge.pieces.isEmpty())return;
        double x=plan.bridge.getX()+.5+QuarryMachine.cutterX(time);
        double z=plan.bridge.getZ()+.5+QuarryMachine.bridgeZ(time);
        double y=plan.bridge.getY()-6;
        var floor=plan.plan.worldPosition(BlockPos.containing(x,y-1,z),machine.getBlockPos(),facing);
        if(!level.getBlockState(floor).isFaceSturdy(level,floor,net.minecraft.core.Direction.UP))return;
        if(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(floor.getCenter())>28*28)return;
        pose.pushPose();
        pose.translate(x,y+.008,z);
        pose.pushPose();
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        square(pose,buffers.getBuffer(CRACKS),.66f,0,0xbaffffff);
        pose.popPose();

        var rock=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(machine.loadId())).defaultBlockState();
        int light=LevelRenderer.getLightColor(level,floor.above());
        for(int i=0;i<10;i++){
            double cycle=time/13+i*.618;
            double age=cycle-Math.floor(cycle);
            double angle=i*2.4+Math.floor(cycle)*1.71;
            double distance=.33+.52*age;
            float size=(float)((.064+.019*(i%3))*(1-age*age));
            pose.pushPose();
            pose.translate(Math.cos(angle)*distance,1.8*age*(1-age)+.04,Math.sin(angle)*distance);
            pose.mulPose(Axis.XP.rotationDegrees((float)(age*360)));
            pose.mulPose(Axis.YP.rotationDegrees(i*47));
            pose.scale(size,size*.68f,size);
            pose.translate(-.5,-.5,-.5);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(rock,pose,buffers,light,OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void square(PoseStack pose,VertexConsumer out,float radius,float depth,int tint){
        for(int i=0;i<4;i++){
            int u=i==0 || i==3?0:1, v=i<2?0:1;
            out.addVertex(pose.last().pose(),(2*u-1)*radius,(2*v-1)*radius,depth)
                    .setColor(tint).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT).setNormal(pose.last(),0,0,1);
        }
    }
}
