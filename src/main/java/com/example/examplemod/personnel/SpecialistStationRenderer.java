package com.example.examplemod.personnel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.model.data.ModelData;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class SpecialistStationRenderer implements BlockEntityRenderer<SpecialistStation> {
    private enum Part {
        BEAM, LEFT_PAN, RIGHT_PAN, SCALE_NEEDLE, PRESSURE_NEEDLE, EMBERS, LAMP, DIFFUSER;
        final ModelResourceLocation model=ModelResourceLocation.standalone(
                Personnel.id("block/specialist_motion/"+name().toLowerCase(java.util.Locale.ROOT)));
    }

    @SubscribeEvent public static void models(ModelEvent.RegisterAdditional event){
        for(var part:Part.values())event.register(part.model);
    }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event){
        event.registerBlockEntityRenderer(SpecialistStation.TYPE.get(),context->new SpecialistStationRenderer());
    }

    @Override public void render(SpecialistStation station,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var level=station.getLevel();
        if(level==null)return;
        var state=station.getBlockState();
        double phase=SpecialistStation.phase(level.getGameTime(),partial,station.getBlockPos(),128);
        drawParts(state,phase,pose,buffers,light,overlay);
    }

    static void drawParts(BlockState state,double phase,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        boolean working=state.getValue(SpecialistStation.WORKING);
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-state.getValue(StaffWorkBlocks.FACING).toYRot()),.5f,.5f,.5f);
        var frame=new Frame(state,pose,buffers,light,overlay);
        if(state.is(StaffWorkBlocks.DAIRY_BENCH.get())){
            double tilt=working ? 22*Math.sin(phase*Math.PI*6)*Math.pow(1-phase,3) : 0;
            frame.rotate(Part.BEAM,11.37f,12.03f,tilt);
            frame.pan(Part.LEFT_PAN,9.05,tilt);
            frame.pan(Part.RIGHT_PAN,13.49,tilt);
            frame.rotate(Part.SCALE_NEEDLE,10.94f,10.03f,2.4*tilt);
        }else if(state.is(StaffWorkBlocks.PRESERVING_KETTLE.get())){
            double pressure=Math.clamp(phase<.6875 ? phase/.6875 : (0.85-phase)/.1625,0,1);
            frame.rotate(Part.PRESSURE_NEEDLE,8.65f,11.97f,working ? 76*pressure : 0);
            double flicker=(Math.sin(phase*Math.PI*12)+Math.sin(phase*Math.PI*22))/2;
            frame.draw(Part.EMBERS,frame.glow((working?13:10)+(int)Math.round(2*flicker)),(float)(.92+.08*flicker));
        }else{
            float sweep=working ? (float)(32*(1-Math.cos(phase*2*Math.PI))) : 0;
            pose.rotateAround(Axis.YP.rotationDegrees(sweep),11.85f/16,0,9.15f/16);
            frame.draw(Part.LAMP,light);
            frame.draw(Part.DIFFUSER,working ? frame.glow(15) : light);
        }
        pose.popPose();
    }

    private record Frame(BlockState state,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        int glow(int block){return LightTexture.pack(Math.max(block,LightTexture.block(light)),LightTexture.sky(light));}
        void draw(Part part,int packedLight){
            draw(part,packedLight,1);
        }
        void draw(Part part,int packedLight,float brightness){
            var mc=Minecraft.getInstance();
            var layer=RenderType.solid();
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(layer),state,
                    mc.getModelManager().getModel(part.model),brightness,brightness,brightness,packedLight,overlay,ModelData.EMPTY,layer);
        }
        void rotate(Part part,float x,float y,double degrees){
            pose.pushPose();
            pose.rotateAround(Axis.ZP.rotationDegrees((float)degrees),x/16,y/16,0);
            draw(part,light);
            pose.popPose();
        }
        void pan(Part part,double anchor,double degrees){
            double arm=(anchor-11.37)/16;
            double tilt=Math.toRadians(degrees);
            pose.pushPose();
            pose.translate(arm*(Math.cos(tilt)-1),arm*Math.sin(tilt),0);
            draw(part,light);
            pose.popPose();
        }
    }
}
