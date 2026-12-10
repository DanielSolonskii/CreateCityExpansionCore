package com.example.examplemod.sawmill;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.example.examplemod.client.render.MovingModels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector3f;

@EventBusSubscriber(modid=Sawmill.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class SawRenderer implements BlockEntityRenderer<SawRotor> {
    private static final ModelResourceLocation DISK=ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(Sawmill.ID,"block/circular_saw/disk"));
    private static final ModelResourceLocation CARRIAGE=ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(Sawmill.ID,"block/circular_saw/carriage"));
    @SubscribeEvent public static void models(ModelEvent.RegisterAdditional event){event.register(DISK);event.register(CARRIAGE);}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event){MovingModels.register(Sawmill.ROTOR.get(),SawRenderer::transform,CARRIAGE,DISK);event.registerBlockEntityRenderer(Sawmill.ROTOR.get(),ctx->new SawRenderer());}
    @SubscribeEvent public static void colors(RegisterColorHandlersEvent.Block event){
        event.register((s,l,p,i)->s.getValue(CircularSaw.PAINT).getTextureDiffuseColor(),Sawmill.SAW.get());
    }
    @Override public AABB getRenderBoundingBox(SawRotor rotor){return new AABB(rotor.getBlockPos()).inflate(4);}
    @Override public void render(SawRotor rotor,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        if(MovingModels.enabled(rotor))return;
        for(int i=0;i<2;i++){
            pose.pushPose();
            if(transform(rotor,i,partial,pose))draw(i==0?CARRIAGE:DISK,rotor.getBlockState(),pose,buffers,light,overlay);
            pose.popPose();
        }
    }
    private static boolean transform(SawRotor rotor,int index,float partial,PoseStack pose){
        var s=rotor.getBlockState();
        if(!s.hasProperty(CircularSaw.MOVING) || !s.getValue(CircularSaw.MOVING))return false;
        var x=CircularSaw.across(s).step();
        var y=CircularSaw.rise(s).step();
        var z=x.cross(y,new Vector3f());
        double feed = rotor.feed(partial);
        if (index==0) {
            if(s.getValue(CircularSaw.MOUNT)!=CircularSaw.Mount.FLAT)return false;
            pose.rotateAround(Axis.YP.rotationDegrees(180 - s.getValue(CircularSaw.FACING).toYRot()), .5f,.5f,.5f);
            pose.translate(0,0,-feed);
            return true;
        }
        pose.translate(.5,.5,.5);
        pose.mulPose(new Matrix4f().set(x.x,x.y,x.z,0,y.x,y.y,y.z,0,z.x,z.y,z.z,0,0,0,0,1));
        pose.translate(0,1.125 + feed,.0625);
        pose.mulPose(Axis.ZP.rotationDegrees((float)(rotor.angle(partial)%360)));
        pose.scale(3,3,3);
        pose.translate(-.5,-.5,-.5);
        return true;
    }

    private static void draw(ModelResourceLocation model, net.minecraft.world.level.block.state.BlockState s,
                             PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var client=Minecraft.getInstance();
        var layer=RenderType.solid();
        client.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer,false)),
                s,client.getModelManager().getModel(model),1,1,1,light,overlay,ModelData.EMPTY,layer);
    }
}
