package com.example.examplemod.personnel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.model.data.ModelData;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class StaffGraftingRenderer implements BlockEntityRenderer<StaffGraftingTable> {
    private static ModelResourceLocation part(String name) {
        return ModelResourceLocation.standalone(Personnel.id("block/grafting_table/"+name));
    }
    private static final ModelResourceLocation SEEDLING=part("seedling"), SCION=part("scion"), DROP=part("drop");
    private record Crown(float x,float y,float z,ModelResourceLocation model) {}
    private static final Crown[] CROWNS={
            new Crown(2.77f,11.12f,3.18f,SEEDLING), new Crown(6.07f,11.52f,4.08f,SEEDLING),
            new Crown(3.37f,11.72f,6.68f,SEEDLING), new Crown(6.47f,12.12f,8.38f,SEEDLING),
            new Crown(12.33f,15.18f,12f,SCION)
    };

    @SubscribeEvent public static void models(ModelEvent.RegisterAdditional event) {
        event.register(SEEDLING); event.register(SCION); event.register(DROP);
    }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(StaffBench.GRAFTING_TYPE.get(),context -> new StaffGraftingRenderer());
    }
    @Override public void render(StaffGraftingTable table,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if (table.getLevel()!=null) drawPlants(table.getBlockState(),table.getBlockPos(),table.getLevel().getGameTime(),partial,pose,buffers,light,overlay);
    }

    static void drawPlants(BlockState state,BlockPos pos,long tick,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        long seed=Mth.getSeed(pos);
        double phase=(Math.floorMod(tick+seed,120)+partial)*Math.PI/60;
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-state.getValue(HorizontalDirectionalBlock.FACING).toYRot()),.5f,.5f,.5f);
        for (int i=0;i<CROWNS.length;i++) {
            var crown=CROWNS[i];
            pose.pushPose();
            pose.translate(crown.x/16,crown.y/16,crown.z/16);
            pose.mulPose(Axis.ZP.rotationDegrees((float)(5*Math.sin(phase+i*.89)+1.4*Math.sin(2*phase+i))));
            pose.mulPose(Axis.XP.rotationDegrees((float)(3*Math.cos(phase+1.4*i))));
            draw(crown.model,state,pose,buffers,light,overlay);
            pose.popPose();
        }
        // The drop lands on the soil rather than on the block's simplified collision shape.
        int interval=132+Math.floorMod(seed,56);
        long clock=tick+Math.floorMod(seed,interval);
        float age=Math.floorMod(clock,interval)+partial;
        if (age<12) {
            long cycle=Math.floorDiv(clock,interval);
            long sample=Mth.getSeed((int)cycle,pos.getY(),(int)(seed^(seed>>>32)));
            double x=1.8+Math.floorMod(sample,60)*.1, z=2+Math.floorMod(sample>>>16,73)*.1;
            float progress=age/12;
            pose.pushPose();
            pose.translate(x/16,(10.16+4.8*(1-progress*progress))/16,z/16);
            float scale=Math.min(1,Math.min(age+.2f,(12-age)*2));
            pose.scale(scale,scale,scale);
            draw(DROP,state,pose,buffers,light,overlay);
            pose.popPose();
        }
        pose.popPose();
    }
    private static void draw(ModelResourceLocation model,BlockState state,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var mc=Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(RenderType.solid()),state,
                mc.getModelManager().getModel(model),1,1,1,light,overlay,ModelData.EMPTY,RenderType.solid());
    }
}
