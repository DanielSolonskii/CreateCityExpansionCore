package com.example.examplemod.agro;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.example.examplemod.client.render.MovingModels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.extensions.common.*;
import net.neoforged.neoforge.client.model.data.ModelData;

@EventBusSubscriber(modid=Agro.ID,value=Dist.CLIENT)
public final class AgroClient implements BlockEntityRenderer<Irrigator> {
    private static final ModelResourceLocation ROTOR=ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(Agro.ID,"block/sprinkler_rotor"));
    @SubscribeEvent public static void models(ModelEvent.RegisterAdditional event) { event.register(ROTOR); }
    @SubscribeEvent public static void renderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Agro.DRAWING.get(),ctx->new ChalkRenderer());
        event.registerBlockEntityRenderer(Agro.LAB.get(),ctx->new LabRenderer());
        MovingModels.register(Agro.WATERER.get(),AgroClient::transform,ROTOR);
        event.registerBlockEntityRenderer(Agro.WATERER.get(),ctx->new AgroClient());
    }
    @SubscribeEvent public static void fluid(RegisterClientExtensionsEvent event) {
        event.registerFluidType(new IClientFluidTypeExtensions() {
            public ResourceLocation getStillTexture() { return ResourceLocation.withDefaultNamespace("block/water_still"); }
            public ResourceLocation getFlowingTexture() { return ResourceLocation.withDefaultNamespace("block/water_flow"); }
            public int getTintColor() { return 0xffa8cb46; }
        },Agro.TYPE.get());
    }
    private static float angle(long tick,float partial) { return ((tick%120)+partial)*3; }
    private static boolean transform(Irrigator be,int index,float partial,PoseStack pose){
        var state=be.getBlockState();
        var face=state.getValue(Sprinkler.FACE);
        if (face.getAxis().isHorizontal()) {
            pose.rotateAround(Axis.YP.rotationDegrees(180-face.toYRot()),.5f,.5f,.5f);
            pose.rotateAround(Axis.XP.rotationDegrees(-90),.5f,.5f,.5f);
        } else if (face==Direction.DOWN) pose.rotateAround(Axis.XP.rotationDegrees(180),.5f,.5f,.5f);
        if (state.getValue(Sprinkler.MODE)>0) pose.rotateAround(Axis.YP.rotationDegrees(angle(be.getLevel().getGameTime(),partial)),.5f,.5f,.5f);
        return true;
    }
    public void render(Irrigator be,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var mc=Minecraft.getInstance();
        var state=be.getBlockState();
        var face=state.getValue(Sprinkler.FACE);
        if(!MovingModels.enabled(be)){
            pose.pushPose();
            transform(be,0,partial,pose);
            var layer=RenderType.solid();
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer,false)),
                    state,mc.getModelManager().getModel(ROTOR),1,1,1,light,overlay,ModelData.EMPTY,layer);
            pose.popPose();
        }
        int mode=state.getValue(Sprinkler.MODE);
        if (mode!=0) {
            var camera=mc.gameRenderer.getMainCamera().getPosition().subtract(Vec3.atLowerCornerOf(be.getBlockPos()));
            if (camera.lengthSqr()<24*24)
                spray(be,face,mode,be.getLevel().getGameTime()%120+partial,camera,pose,buffers,overlay);
        }
    }

    @Override public AABB getRenderBoundingBox(Irrigator be) {
        return new AABB(be.getBlockPos()).inflate(2);
    }

    private static final RenderType STREAM=RenderType.entityTranslucent(
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));

    // Reconstruct each drop from the rotor angle at departure. The first segment
    // shares the rotor clock; drops already in flight do not rotate with the head.
    private static Vec3 path(Direction face,Vec3 hub,double phase,double age) {
        double a=phase+Math.toRadians(3)*age;
        double x=Math.cos(a), z=Math.sin(a);
        boolean wall=face.getAxis().isHorizontal();
        var radial=wall ? new Vec3(-face.getStepZ()*x,z,face.getStepX()*x)
                : new Vec3(x,0,z*face.getStepY());
        double distance=7.95/16+age*(wall?.083:.158);
        double lift=face==Direction.DOWN?-.035:wall?.046:.095;
        return hub.add(radial.scale(distance)).add(face.getStepX()*.16*age,
                age*(lift-.022*age),face.getStepZ()*.16*age);
    }

    private static void spray(Irrigator be,Direction face,int mode,float time,Vec3 camera,
                              PoseStack pose,MultiBufferSource buffers,int overlay) {
        var hub=new Vec3(.5,.5,.5).add(Vec3.atLowerCornerOf(face.getNormal()).scale(4.64/16));
        var out=buffers.getBuffer(STREAM);
        int tint=mode==1?0x42bcff:0x9bed46;
        int glint=mode==1?0xc4f3ff:0xe5ff97;
        var pos=new BlockPos.MutableBlockPos();
        for (int i=0;i<4;i++) {
            double phase=Math.toRadians(i*90-time*3);
            double shift=(time+i*.3)%1.2;
            Vec3 start=path(face,hub,phase,0);
            for (int n=0;n<10;n++) {
                double age=n<4?n*.5:2+shift+(n-4)*1.2;
                if (age>=8.4) break;
                double duration=n<4?.5:Math.min(8.4-age,.54-.032*age);
                if(n>=4) start=path(face,hub,phase,age);
                Vec3 end=path(face,hub,phase,age+duration);
                pos.setWithOffset(be.getBlockPos(),(int)Math.floor(end.x),(int)Math.floor(end.y),(int)Math.floor(end.z));
                if (!pos.equals(be.getBlockPos()) && be.getLevel().getBlockState(pos).isSolidRender(be.getLevel(),pos)) break;
                var across=end.subtract(start).cross(camera.subtract(start)).normalize().scale(.014-age*.00065);
                int alpha=(int)(225*Math.min(1,(8.4-age)/3));
                int c=alpha<<24|tint, shine=alpha<<24|glint;
                vertex(out,pose.last(),start.subtract(across),c,overlay);
                vertex(out,pose.last(),start.add(across),shine,overlay);
                vertex(out,pose.last(),end.add(across),shine,overlay);
                vertex(out,pose.last(),end.subtract(across),c,overlay);
                start=end;
            }
        }
    }

    private static void vertex(VertexConsumer out,PoseStack.Pose pose,Vec3 v,int color,int overlay) {
        out.addVertex(pose.pose(),(float)v.x,(float)v.y,(float)v.z).setColor(color).setUv(.5f,.5f)
                .setOverlay(overlay).setLight(LightTexture.FULL_BRIGHT).setNormal(pose,0,1,0);
    }
    @SubscribeEvent public static void preview(RenderLevelStageEvent e) {
        if (e.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var mc=Minecraft.getInstance();
        if (mc.player==null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK) return;
        var held=mc.player.getMainHandItem();
        var p=hit.getBlockPos();
        Direction face=hit.getDirection();
        if (held.is(Agro.SPRINKLER.get().asItem())) {
            if (!mc.level.getBlockState(p).canBeReplaced()) p=p.relative(hit.getDirection());
        } else if (!mc.level.getBlockState(p).is(Agro.SPRINKLER.get()) ||
                !held.is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,ResourceLocation.parse("c:tools/wrench")))) return;
        else face=mc.level.getBlockState(p).getValue(Sprinkler.FACE);
        p=Sprinkler.center(p,face);
        var cam=e.getCamera().getPosition();
        var buffer=mc.renderBuffers().bufferSource();
        LevelRenderer.renderLineBox(e.getPoseStack(),buffer.getBuffer(RenderType.lines()),
                new AABB(p.below()).inflate(4,0,4).expandTowards(0,-4,0).move(-cam.x,-cam.y,-cam.z),.52f,1,.38f,.85f);
        buffer.endBatch(RenderType.lines());
    }
}