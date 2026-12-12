package com.example.examplemod.personnel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class CabinetPlateRenderer implements BlockEntityRenderer<CabinetPlate> {
    private final Font font;
    private CabinetPlateRenderer(Font font) { this.font=font; }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(StaffBench.PLATE_TYPE.get(),context -> new CabinetPlateRenderer(context.getFont()));
    }
    private static ModelResourceLocation part(String name) {
        return ModelResourceLocation.standalone(Personnel.id("block/sample_cabinet/"+name));
    }
    private static final ModelResourceLocation LEFT=part("door_left"), RIGHT=part("door_right");
    private static final ModelResourceLocation INSTRUMENTS=part("instruments");
    private static final ModelResourceLocation ENGINEER=part("engineer"), BOTANIST=part("botanist"), CUSTOM=part("custom");
    @SubscribeEvent public static void models(ModelEvent.RegisterAdditional event) {
        for (var model:java.util.List.of(LEFT,RIGHT,ENGINEER,BOTANIST,CUSTOM,INSTRUMENTS)) event.register(model);
    }
    @Override public net.minecraft.world.phys.AABB getRenderBoundingBox(CabinetPlate plate) {
        return new net.minecraft.world.phys.AABB(plate.getBlockPos()).expandTowards(0,1,0).inflate(.52,0,.52);
    }
    @Override public void render(CabinetPlate plate,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var state=plate.getBlockState();
        float remaining=1-plate.doors.getOpenness(partial);
        float angle=94*(1-remaining*remaining*remaining);
        int enamel=Minecraft.getInstance().getBlockColors().getColor(state,plate.getLevel(),plate.getBlockPos(),0);
        float facing=180-state.getValue(SampleCabinet.FACING).toYRot();
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(facing),.5f,.5f,.5f);
        if (plate.showsInstruments()) draw(INSTRUMENTS,state,0xffffff,pose,buffers,light,overlay);
        else drawSamples(plate,pose,buffers,light,overlay);
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(angle),1/16f,0,.55f/16);
        drawDoor(LEFT,plate,enamel,facing+angle,pose,buffers,light,overlay);
        pose.popPose();
        pose.rotateAround(Axis.YP.rotationDegrees(-angle),15/16f,0,.55f/16);
        drawDoor(RIGHT,plate,enamel,facing-angle,pose,buffers,light,overlay);
        var plaque=switch(state.getValue(SampleCabinet.ASSIGNMENT)){
            case ENGINEER -> ENGINEER;
            case BOTANIST -> BOTANIST;
            case CUSTOM -> CUSTOM;
            case FREE -> null;
        };
        if(plaque!=null) draw(plaque,state,0xffffff,pose,buffers,light,overlay);
        if(plaque==CUSTOM && !plate.label().isEmpty()){
            String name=plate.label();
            int width=font.width(name);
            float scale=Math.min(.067f/font.lineHeight,.29f/Math.max(1,width));
            pose.translate(11.71/16,6.875/16,.30/16);
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(scale,-scale,scale);
            font.drawInBatch(name,-width*.5f,-font.lineHeight*.5f,0xff302b25,false,pose.last().pose(),buffers,Font.DisplayMode.NORMAL,0,light);
        }
        pose.popPose();
    }
    private static void drawSamples(CabinetPlate cabinet,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var renderer=Minecraft.getInstance().getItemRenderer();
        for (int slot=0;slot<CabinetPlate.DISPLAY_SLOTS;slot++) {
            var stack=cabinet.displayItem(slot);
            if (stack.isEmpty()) continue;
            pose.pushPose();
            // In the north-facing model, +X is the viewer's left.
            float x=slot%2==0?11.5f:4.5f;
            float shelf=slot<2?21.85f:13.9f;
            float size=5.1f;
            pose.translate(x/16,(shelf+size/2)/16,5.1/16);
            var model=renderer.getModel(stack,cabinet.getLevel(),null,slot);
            if(!model.isGui3d() && !model.isCustomRenderer())pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(size/16,size/16,size/16);
            renderer.renderStatic(stack,net.minecraft.world.item.ItemDisplayContext.NONE,light,overlay,pose,buffers,cabinet.getLevel(),slot);
            pose.popPose();
        }
    }

    private static void drawDoor(ModelResourceLocation id,CabinetPlate cabinet,int enamel,float yaw,PoseStack pose,
                                 MultiBufferSource buffers,int light,int overlay) {
        var mc=Minecraft.getInstance();
        var state=cabinet.getBlockState();
        var model=mc.getModelManager().getModel(id);
        var layer=RenderType.cutout();
        var level=cabinet.getLevel();
        if(level==null) {
            // Match renderSingleBlock when displaying the cabinet outside a level.
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer,false)),
                    state,model,((enamel>>16)&255)/255f,((enamel>>8)&255)/255f,(enamel&255)/255f,light,overlay,ModelData.EMPTY,layer);
            return;
        }
        var consumer=buffers.getBuffer(layer);
        int upperLight=LevelRenderer.getLightColor(level,cabinet.getBlockPos().above());
        float radians=yaw*Mth.DEG_TO_RAD, sin=Mth.sin(radians), cos=Mth.cos(radians);
        // Moving doors have no culled faces. Apply the level's directional shading after rotation,
        // just as the chunk renderer does for the stationary enamel panels.
        for(var quad:model.getQuads(state,null,RandomSource.create(42),ModelData.EMPTY,layer)) {
            var normal=quad.getDirection();
            int x=normal.getStepX(), z=normal.getStepZ();
            float shade=level.getShade(cos*x+sin*z,normal.getStepY(),cos*z-sin*x,quad.isShade());
            int tint=quad.isTinted()?enamel:0xffffff;
            var vertices=quad.getVertices();
            int stride=vertices.length/4;
            float centerY=(Float.intBitsToFloat(vertices[1])+Float.intBitsToFloat(vertices[stride*2+1]))*.5f;
            consumer.putBulkData(pose.last(),quad,shade*((tint>>16)&255)/255f,shade*((tint>>8)&255)/255f,
                    shade*(tint&255)/255f,1,centerY>=1?upperLight:light,overlay);
        }
    }

    private static void draw(ModelResourceLocation id,BlockState state,int tint,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var mc=Minecraft.getInstance();
        var layer=RenderType.cutout();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(layer),state,
                mc.getModelManager().getModel(id),((tint>>16)&255)/255f,((tint>>8)&255)/255f,(tint&255)/255f,
                light,overlay,ModelData.EMPTY,layer);
    }
}