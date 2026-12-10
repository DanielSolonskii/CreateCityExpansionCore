package com.example.examplemod.personnel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import java.util.WeakHashMap;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class StaffRenderer extends EntityRenderer<StaffNpc> {
    private final WeakHashMap<StaffNpc,Gaze> gazes=new WeakHashMap<>();
    private static final class Gaze { float time,yaw,pitch; final StaffChainPhysics physics=new StaffChainPhysics(); }
    StaffRenderer(EntityRendererProvider.Context context) { super(context); }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) { e.registerEntityRenderer(Personnel.NPC.get(),StaffRenderer::new); }
    @Override public net.minecraft.world.phys.Vec3 getRenderOffset(StaffNpc npc, float partial) {
        return new net.minecraft.world.phys.Vec3(0, npc.arrivalOffset(partial), 0);
    }
    @Override public boolean shouldRender(StaffNpc npc, net.minecraft.client.renderer.culling.Frustum frustum, double x, double y, double z) {
        if (super.shouldRender(npc, frustum, x, y, z)) return true;
        float offset = npc.arrivalOffset(0);
        return offset > 0 && npc.shouldRender(x, y, z) && frustum.isVisible(npc.getBoundingBox().expandTowards(0, offset, 0));
    }
    @Override public ResourceLocation getTextureLocation(StaffNpc e) { return Personnel.id("textures/item/blueprint_terminal.png"); }
    @Override public void render(StaffNpc npc,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light) {
        var settings=npc.settings();
        float targetYaw=0,targetPitch=0;
        var player=settings.getBoolean("tracking")?npc.level().getNearestPlayer(npc,16):null;
        if (player!=null) {
            double dx=player.getX()-npc.getX(), dz=player.getZ()-npc.getZ();
            float delta=Mth.wrapDegrees((float)Math.toDegrees(Math.atan2(-dx,dz))-npc.getYRot());
            if (Math.abs(delta)<=90) {
                targetYaw=-Mth.clamp(delta,-70,70);
                targetPitch=Mth.clamp((float)Math.toDegrees(Math.atan2(player.getEyeY()-npc.getY()-1.65,Math.hypot(dx,dz))),-40,40);
            }
        }
        Gaze gaze=gazes.computeIfAbsent(npc,k->new Gaze());
        float time=npc.tickCount+partial,step=Math.min(20,Math.max(0,time-gaze.time))*6; gaze.time=time;
        gaze.yaw=Mth.approach(gaze.yaw,targetYaw,step); gaze.pitch=Mth.approach(gaze.pitch,targetPitch,step);
        stack.pushPose(); stack.mulPose(Axis.YP.rotationDegrees(180-npc.getYRot()));
        var model=PersonnelClient.model(settings.getString("profession"),settings.getString("model"));
        float seconds=(npc.level().getGameTime()-settings.getLong("motionStart")+partial)/20f;
        var scene=new StaffScene(model,settings.getCompound("style"),seconds,npc.clickSeconds(partial));
        if(scene.hasPhysics()){
            scene.physics=gaze.physics;scene.npc=npc;
            scene.clock=(npc.level().getGameTime()-settings.getLong("motionStart")+(double)partial)/20;
        }
        scene.offsets=settings.getCompound("offsets");
        model.draw(stack,buffers,light,settings.getCompound("pose"),gaze.yaw,gaze.pitch,scene);
        stack.popPose();
        if (npc.hasCustomName()) super.render(npc,yaw,partial,stack,buffers,light);
    }
}
