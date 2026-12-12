package com.example.examplemod.quarry;

import com.example.examplemod.client.render.MovingModels;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.content.contraptions.gantry.GantryCarriageBlock;
import net.minecraft.core.Direction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.model.data.ModelData;

@EventBusSubscriber(modid=Quarry.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class QuarryRenderer implements BlockEntityRenderer<QuarryMachine>{
    private static final ModelResourceLocation WHEELS=ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("create","block/gantry_carriage/wheels"));

    private enum Part {
        LEFT,RIGHT,PAUSE,RESUME;
        final ModelResourceLocation model=ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(Quarry.ID,
            "block/quarry/"+name().toLowerCase(java.util.Locale.ROOT)));
    }
    @SubscribeEvent public static void models(ModelEvent.RegisterAdditional e){for(var part:Part.values())e.register(part.model);e.register(WHEELS);}
    @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers e){
        MovingModels.register(Quarry.MACHINE.get(),QuarryRenderer::button,
                Part.LEFT.model,Part.RIGHT.model,Part.PAUSE.model,Part.RESUME.model);
        e.registerBlockEntityRenderer(Quarry.MACHINE.get(),ctx->new QuarryRenderer());
    }

    private static boolean button(QuarryMachine be,int index,float partial,PoseStack pose){
        if(index>=2 && (index==3)!=be.paused())return false;
        pose.rotateAround(Axis.YP.rotationDegrees(180-be.getBlockState().getValue(QuarryController.FACING).toYRot()),.5f,.5f,.5f);
        pose.translate(0,0,depth(be,index,partial));
        return true;
    }

    private static double depth(QuarryMachine be,int index,float partial){
        return 1.48/16*(index<2?be.arrowDepth(index==0?-1:1,partial):be.pauseDepth(partial));
    }

    private final java.util.Map<String,BlockState> samples=new java.util.HashMap<>();

    public AABB getRenderBoundingBox(QuarryMachine be){return new AABB(be.getBlockPos()).inflate(15);}
    public void render(QuarryMachine be,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-be.getBlockState().getValue(QuarryController.FACING).toYRot()),.5f,.5f,.5f);
        if(!MovingModels.enabled(be)){
            draw(Part.LEFT,0,0,depth(be,0,partial),pose,buffers,be.getBlockState(),light,overlay);
            draw(Part.RIGHT,0,0,depth(be,1,partial),pose,buffers,be.getBlockState(),light,overlay);
            draw(be.paused()?Part.RESUME:Part.PAUSE,0,0,depth(be,2,partial),pose,buffers,be.getBlockState(),light,overlay);
        }
        var selected=samples.computeIfAbsent(be.sampleId(),id->BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState());
        pose.pushPose();
        pose.translate(.25,.545,-.107);
        pose.scale(.265f,.265f,.052f);
        pose.translate(-.5,-.5,-.5);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(selected,pose,buffers,light,overlay);pose.popPose();
        if(be.telemetry().assembled()){
            var layout=QuarryPlan.current();
            double time=be.animation(partial);
            QuarryLights.draw(be,layout,time,pose,buffers);
            for(var entry:be.bridge.pieces.entrySet()){
                var pos=entry.getKey();
                var block=be.bridge.localState(entry.getValue());
                boolean onHead=pos.getY()<=layout.bridge.getY();
                double travel=QuarryMachine.bridgeZ(time);
                double x=pos.getX()+(onHead?QuarryMachine.cutterX(time)-4:0);
                pose.pushPose();
                pose.translate(x,pos.getY(),pos.getZ()+travel);
                if(block.is(Quarry.CUTTER.get()))pose.rotateAround(Axis.YP.rotationDegrees((float)(time*12%360)),.5f,.5f,.5f);
                if(block.getBlock() instanceof GantryCarriageBlock)
                    drawCarriage(block,0,0,onHead?-QuarryMachine.cutterX(time):travel,pose,buffers,light,overlay);
                else drawBlock(block,0,0,pose,buffers,light,overlay);
                pose.popPose();
            }
            var facing=be.getBlockState().getValue(QuarryController.FACING);
            var bottom=layout.plan.worldPosition(layout.lift,be.getBlockPos(),facing);
            var output=com.example.examplemod.multiblock.MineBlueprints.rotation(facing).rotate(layout.liftOutput);
            var load=BuiltInRegistries.ITEM.get(ResourceLocation.parse(be.loadId())).getDefaultInstance();
            com.example.examplemod.belt.ShelfClient.quarryRun(bottom,layout.liftLength,output,time/32,load);

        }
        pose.popPose();
    }
    private static void drawCarriage(BlockState state,double x,double y,double travel,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        drawBlock(state,x,y,pose,buffers,light,overlay);
        pose.pushPose();
        pose.translate(x+.5,y+.5,.5);
        if(state.getValue(GantryCarriageBlock.FACING)==Direction.DOWN)pose.mulPose(Axis.XP.rotationDegrees(180));
        if(!state.getValue(GantryCarriageBlock.AXIS_ALONG_FIRST_COORDINATE))pose.mulPose(Axis.YP.rotationDegrees(90));
        // The gear axle in Create's model sits nine pixels below the block centre.
        pose.translate(0,-9/16d,0);
        pose.mulPose(Axis.XP.rotationDegrees((float)(travel*180)));
        pose.translate(-.5,1/16d,-.5);
        var mc=Minecraft.getInstance();
        var layer=RenderType.solid();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer,false)),
                state,mc.getModelManager().getModel(WHEELS),1,1,1,light,overlay,ModelData.EMPTY,layer);
        pose.popPose();
    }
    private static void drawBlock(BlockState state,double x,double y,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        pose.pushPose();
        pose.translate(x,y,0);
        // Create normally draws the gantry shaft through its kinetic block entity renderer.
        var renderer=Minecraft.getInstance().getBlockRenderer();
        var layer=RenderType.solid();
        renderer.getModelRenderer().renderModel(pose.last(),buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer,false)),
                state,renderer.getBlockModel(state),1,1,1,light,overlay,ModelData.EMPTY,layer);
        pose.popPose();
    }
    private static void draw(Part part,double x,double y,double z,PoseStack pose,MultiBufferSource buffers,BlockState state,int light,int overlay){
        pose.pushPose();pose.translate(x,y,z);
        var mc=Minecraft.getInstance();var layer=RenderType.solid();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer,false)),
            state,mc.getModelManager().getModel(part.model),1,1,1,light,overlay,ModelData.EMPTY,layer);
        pose.popPose();
    }
}
