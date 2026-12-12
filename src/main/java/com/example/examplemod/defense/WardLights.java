package com.example.examplemod.defense;

import com.example.examplemod.machine.MachineTelemetry;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class WardLights implements BlockEntityRenderer<DefenseMachine> {
    private static final RenderType LIGHT=RenderType.entityTranslucent(
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event){
        event.registerBlockEntityRenderer(DefenseBattery.MACHINE.get(),context->new WardLights());
    }

    public static int color(MachineTelemetry data){
        return switch(data.state()){
            case "ward_active" -> data.production().stored()<=60 ? 0xffffb841 : 0xff49ffad;
            case "ward_paused" -> 0xffffce66;
            case "ward_empty" -> 0xffff5845;
            default -> 0xffaab6bd;
        };
    }

    @Override public AABB getRenderBoundingBox(DefenseMachine machine){
        return new AABB(machine.getBlockPos()).inflate(23);
    }

    @Override public void render(DefenseMachine machine,float partial,PoseStack pose,
                                 MultiBufferSource buffers,int light,int overlay){
        var level=machine.getLevel();
        var data=machine.telemetry();
        if(level==null || !data.assembled())return;
        var face=machine.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
        double time=level.getGameTime()+partial;
        boolean active="ward_active".equals(data.state());
        double pulse=active?.5+.5*Math.sin(time*(data.production().stored()<=60?.21:.082)):.28;
        int rgb=color(data)&0xffffff;
        var out=buffers.getBuffer(LIGHT);
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-face.toYRot()),.5f,.5f,.5f);
        for(int side=-1;side<=1;side+=2){
            lamp(machine,pose,out,side*4,3,-1,rgb,pulse);
        }
        if(data.tier()==4){
            lamp(machine,pose,out,5,11,14,rgb,pulse);
            if(lamp(machine,pose,out,5,14,16,rgb,pulse) && active){
                // A short expanding ring of light above the glass marks an active ward.
                double phase=(time%80)/80;
                pose.translate(5.5,15.58+phase*1.35,16.5);
                float r=(float)(.45+phase*1.8);
                int tint=rgb|((int)(165*Math.sin(phase*Math.PI))<<24);
                for(int n=0;n<32;n++){
                    pose.mulPose(Axis.YP.rotationDegrees(11.25f));
                    quad(pose,out,-.082f*r,-.035f,.082f*r,.035f,r,tint);
                }
            }
        }
        pose.popPose();
    }

    private static boolean lamp(DefenseMachine machine,PoseStack pose,VertexConsumer out,
                                int x,int y,int z,int rgb,double pulse){
        var face=machine.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
        BlockPos pos=machine.getBlockPos().relative(face.getClockWise(),x).relative(face.getOpposite(),z).above(y);
        if(!machine.getLevel().getBlockState(pos).is(Blocks.SEA_LANTERN))return false;
        pose.pushPose();
        pose.translate(x+.5,y+.5,z+.5);
        for(int n=0;n<4;n++){
            pose.mulPose(Axis.YP.rotationDegrees(90));
            quad(pose,out,-.43f,-.43f,.43f,.43f,.502f,rgb|((int)(128+100*pulse)<<24));
            quad(pose,out,-.32f,-.065f,.32f,.065f,.504f,0xafffffff);
        }
        pose.popPose();
        return true;
    }

    private static void quad(PoseStack pose,VertexConsumer out,float left,float bottom,float right,float top,float z,int color){
        for(int i=0;i<4;i++){
            out.addVertex(pose.last().pose(),i==0||i==3?left:right,i<2?bottom:top,z)
                    .setColor(color).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT).setNormal(pose.last(),0,0,1);
        }
    }
}
