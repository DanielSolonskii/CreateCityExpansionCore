package com.example.examplemod.sawmill;

import com.example.examplemod.agro.Agro;
import com.example.examplemod.multiblock.MineMultiblock;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

/** Client-only crop displays. All positions are relative to the north-facing console. */
final class GreenhouseRenderer {
    private static final RenderType LIQUID = RenderType.entityTranslucent(
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));
    private final WeakHashMap<MillMachine,Long> leaves = new WeakHashMap<>();

    void draw(MillMachine mill, double time, PoseStack pose, MultiBufferSource buffers) {
        var world = mill.getLevel();
        var origin = mill.getBlockPos();
        var facing = mill.getBlockState().getValue(MillController.FACING);
        var mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.getMainCamera().getPosition();
        if (!mill.telemetry().assembled() || camera.distanceToSqr(origin.getCenter()) > 40*40) return;
        var center = MineMultiblock.getWorldPosition(origin,facing,0,0,6);
        if (!world.getBlockState(center.above(6)).is(Blocks.SEA_LANTERN)) return;
        long tick = world.getGameTime();
        if ("RUNNING".equals(mill.telemetry().state()) && Math.floorMod(tick+origin.asLong(),67)==0
                && leaves.getOrDefault(mill,-1L)!=tick && !mc.isPaused()) {
            leaves.put(mill,tick);
            double angle = tick*.43;
            world.addParticle(ParticleTypes.CHERRY_LEAVES,center.getX()+.5+1.6*Math.cos(angle),
                    center.getY()+2.95,center.getZ()+.5+1.6*Math.sin(angle),0,0,0);
        }
        for (int index=0; index<2; index++) {
            var bed = mill.bed(index);
            if (!bed.assembled() || bed.product()==null || "RESELECT".equals(bed.state()) || "NO_CROPS".equals(bed.state())) continue;
            int side = index==0 ? -1 : 1;
            var nozzle = MineMultiblock.getWorldPosition(origin,facing,side*7,0,3);
            if (!world.getBlockState(nozzle).is(Agro.SPRINKLER.get())) continue;
            boolean working = "RUNNING".equals(bed.state());
            String id = bed.product().getPath();
            boolean sea = id.contains("coral") || id.equals("kelp") || id.equals("sea_pickle") || id.equals("seagrass");
            var item = BuiltInRegistries.ITEM.get(bed.product());
            int light = LevelRenderer.getLightColor(world,nozzle.above());
            pose.pushPose();
            pose.translate(.5,0,.5);
            if (side<0) pose.translate(-15,0,0);
            // Keep the bed within its two soil rows. Vary their height to break up the rows.
            for (int n=0;n<6;n++) {
                pose.pushPose();
                pose.translate(6.88+.62*(n%3),.015,1+n/3);
                double phase = n*2.39 + (working ? time*.052 : 0);
                pose.mulPose(Axis.ZP.rotationDegrees((float)(2*Math.sin(phase))));
                float size = (float)(.77+.09*Math.sin(phase*.13+n));
                pose.scale(size,size,size);
                plant(mc,item,pose,buffers,light);
                pose.popPose();
            }
            var out = buffers.getBuffer(LIQUID);
            if (sea) {
                box(out,pose,6.51,.01,.51,8.49,.53,2.49,0x542492e8);
            }
            if (working && camera.distanceToSqr(nozzle.getCenter())<24*24) {
                int color = mill.fertilized(index) ? 0xb5abec52 : 0xb54ccfff;
                for (int u=7;u<=8;u++) {
                    for (int k=0;k<16;k++) {
                        double t=(time*.043+k/16.0+u*.17)%1;
                        double y=.79+.84*t-1.54*t*t;
                        double x=u+.16*Math.sin(t*5+u)*t;
                        double z=2.50-1.53*t;
                        box(out,pose,x-.021,y,z-.025,x+.021,y+.044,z+.025,color);
                    }
                }
                if (side<0) pose.translate(15,0,0);
                if (side<0) pose.scale(-1,1,1);
                box(out,pose,5.51,3.39,3.89,8.49,3.61,4.11,color);
                box(out,pose,8.89,2,3.89,9.11,3,4.11,color);
                for (int k=0;k<3;k++) {
                    double x=8.31-k-(time*.034)%1;
                    box(out,pose,x,3.38,3.88,x+.16,3.62,4.12,0x99ecffff);
                }
            }
            pose.popPose();
        }
    }

    private static void plant(Minecraft mc, Item item, PoseStack pose, MultiBufferSource buffers, int light) {
        var block = Block.byItem(item);
        if (block==Blocks.AIR || block==Blocks.VINE || block==Blocks.COCOA) {
            pose.translate(0,.52,0);
            mc.getItemRenderer().renderStatic(new ItemStack(item),ItemDisplayContext.FIXED,light,
                    OverlayTexture.NO_OVERLAY,pose,buffers,mc.level,0);
            return;
        }
        pose.translate(-.5,0,-.5);
        var state=block.defaultBlockState();
        mc.getBlockRenderer().renderSingleBlock(state,pose,buffers,light,OverlayTexture.NO_OVERLAY);
        if (block instanceof DoublePlantBlock) {
            pose.translate(0,1,0);
            mc.getBlockRenderer().renderSingleBlock(state.setValue(DoublePlantBlock.HALF,DoubleBlockHalf.UPPER),
                    pose,buffers,light,OverlayTexture.NO_OVERLAY);
        }
    }

    private static void box(VertexConsumer out,PoseStack pose,double x,double y,double z,double X,double Y,double Z,int color) {
        for(int face : FACES) {
            for(int shift=0;shift<16;shift+=4) {
                int i=face>>shift;
                out.addVertex(pose.last().pose(),(float)((i&1)==0?x:X),(float)((i&2)==0?y:Y),(float)((i&4)==0?z:Z))
                        .setColor(color).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(LightTexture.FULL_BRIGHT).setNormal(pose.last(),0,1,0);
            }
        }
    }
    private static final int[] FACES={0x0132,0x4675,0x0264,0x1573,0x0451,0x2376};
}
