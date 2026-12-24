package com.example.examplemod.client.logistics;

import com.example.examplemod.cargo.center.AirdropCrate;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class AirdropRenderer extends EntityRenderer<AirdropCrate> {
    private final BlockRenderDispatcher blocks;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(AirdropCrate.type,AirdropRenderer::new);
    }

    private AirdropRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
        shadowRadius = .55f;
    }

    @Override public ResourceLocation getTextureLocation(AirdropCrate crate) { return TextureAtlas.LOCATION_BLOCKS; }

    @Override public void render(AirdropCrate crate,float yaw,float partial,PoseStack pose,MultiBufferSource out,int light) {
        pose.pushPose();
        if (crate.flying()) pose.mulPose(Axis.ZP.rotationDegrees(3*(float)Math.sin((crate.tickCount+partial)*.12)));
        box(pose,out,light,Blocks.BARREL,-.5f,0,-.5f,1,1,1);
        for (float offset : new float[]{-.36f,.28f}) {
            box(pose,out,light,Blocks.DEEPSLATE_TILES,offset,0,-.51f,.08f,1.01f,1.02f);
            box(pose,out,light,Blocks.DEEPSLATE_TILES,-.51f,0,offset,1.02f,1.012f,.08f);
        }
        box(pose,out,light,Blocks.GOLD_BLOCK,-.1f,.45f,-.53f,.2f,.2f,.06f);
        if (crate.flying()) {
            for (int i=0;i<4;i++) {
                pose.pushPose();
                pose.mulPose(Axis.YP.rotationDegrees(45+90*i));
                pose.translate(.54,.96,0);
                pose.mulPose(Axis.ZP.rotationDegrees(-24));
                box(pose,out,light,Blocks.BROWN_WOOL,0,0,0,.035f,2.4f,.035f);
                pose.popPose();
            }
            // Stepped fabric dome with a scalloped rim.
            for (int x=-3;x<=3;x++) for (int z=-3;z<=3;z++) {
                int r=x*x+z*z;
                if (r>12) continue;
                float height=(float)Math.sqrt(13-r)*.32f;
                box(pose,out,light,(Math.abs(x)%2==0 ? Blocks.RED_WOOL : Blocks.WHITE_WOOL),
                        x*.5f-.25f,2.95f+height-.34f,z*.5f-.25f,.5f,.39f,.5f);
            }
        }
        pose.popPose();
        super.render(crate,yaw,partial,pose,out,light);
    }

    private void box(PoseStack pose,MultiBufferSource out,int light,Block block,
                     float x,float y,float z,float width,float height,float depth) {
        pose.pushPose();
        pose.translate(x,y,z);
        pose.scale(width,height,depth);
        blocks.renderSingleBlock(block.defaultBlockState(),pose,out,light,OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
}
