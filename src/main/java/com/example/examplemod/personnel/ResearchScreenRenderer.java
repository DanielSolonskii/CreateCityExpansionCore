package com.example.examplemod.personnel;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid=Personnel.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class ResearchScreenRenderer implements BlockEntityRenderer<ResearchComputer> {
    private static final ResourceLocation MONITOR=ResourceLocation.fromNamespaceAndPath(Personnel.ID,"textures/gui/research_monitor.png");
    private static final ResourceLocation PHOSPHOR=ResourceLocation.fromNamespaceAndPath(Personnel.ID,"textures/gui/research_phosphor.png");
    // Flush only the monitor's content before compositing its glass over text and items.
    private static final MultiBufferSource.BufferSource CONTENT=MultiBufferSource.immediate(new com.mojang.blaze3d.vertex.ByteBufferBuilder(16384));
    private final Font font;
    ResearchScreenRenderer(Font font){this.font=font;}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e){
        e.registerBlockEntityRenderer(StaffBench.COMPUTER_TYPE.get(),c->new ResearchScreenRenderer(c.getFont()));
    }
    @Override public void render(ResearchComputer pc,float partial,PoseStack p,MultiBufferSource b,int light,int overlay){
        var view=pc.screen;
        if(view.isEmpty() || pc.getBlockState().getValue(StaffComputerBlock.ACTIVITY) == StaffComputerBlock.Activity.IDLE
                || !StaffComputerBlock.screenOn(pc.getBlockState()) || !pc.getBlockState().getValue(StaffComputerBlock.OCCUPIED))return;
        p.pushPose();
        p.rotateAround(Axis.YP.rotationDegrees(180-pc.getBlockState().getValue(StaffWorkBlocks.FACING).toYRot()),.5f,.5f,.5f);
        p.translate(13.05/16,14./16,5.09/16);
        p.mulPose(Axis.YP.rotationDegrees(180));p.scale(10.1f/1664,-7.8f/1280,.001f);
        b=CONTENT;
        screenLayer(p,b,MONITOR,0,-1);
        CONTENT.endBatch();
        p.translate(0,0,1);
        centered(p,b,view.getString("title"),52,6,82);
        if(view.getBoolean("structures"))arrows(p,b,6);
        boolean locked=view.contains("requiredCityLevel");
        boolean materials=view.contains("item");
        if(materials){
            var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse(view.getString("item"))).getDefaultInstance();
            centered(p,b,(view.contains("label")?net.minecraft.network.chat.Component.translatable(view.getString("label")):item.getHoverName()).getString(),52,21,98);
            p.pushPose();p.translate(28,43,.2);p.scale(17,-17,2);
            Minecraft.getInstance().getItemRenderer().renderStatic(item,ItemDisplayContext.GUI,LightTexture.FULL_BRIGHT,overlay,p,b,pc.getLevel(),0);
            p.popPose();
            centered(p,b,view.getString("count"),62,33,58);
            centered(p,b,view.getString("index"),62,47,45);arrows(p,b,42);
        }else{
            centered(p,b,"Тир "+view.getString("tier"),52,21,76);
            if(view.getBoolean("tiers"))arrows(p,b,21);
            String status=view.getString("status")+" "+view.getInt("percent")+"%";
            if(view.contains("remainingTime")){
                centered(p,b,status,52,31,100);
                centered(p,b,"Осталось "+view.getString("remainingTime"),52,41,100);
                centered(p,b,"Запас "+view.getString("supplyTime"),52,51,100);
            }else{
                centered(p,b,view.getString("desc"),52,34,100);
                centered(p,b,locked?"Нужен уровень города "+view.getInt("requiredCityLevel"):status,52,48,100);
            }
        }
        centered(p,b,materials?"Назад":"Состав",26,66,47);
        if(locked)centered(p,b,"🔒",78,66,47);
        else centered(p,b,view.getString("action"),78,66,47);
        double phase=((pc.getLevel().getGameTime()+pc.getBlockPos().asLong()%56)%56+partial)*Math.PI/28;
        int alpha=(int)(222+18*Math.sin(phase)+12*Math.sin(phase*3));
        CONTENT.endBatch();
        var glass=b.getBuffer(RenderType.text(PHOSPHOR));
        var matrix=p.last().pose();
        int tint=(alpha<<24)|0xffffff;
        for(int corner=0;corner<4;corner++){
            int u=corner>=2?1:0, v=corner==1 || corner==2?1:0;
            glass.addVertex(matrix,u*104,v*80,3).setColor(tint).setUv(u,v).setLight(LightTexture.FULL_BRIGHT);
        }
        CONTENT.endBatch();
        p.popPose();
    }
    private void arrows(PoseStack p,MultiBufferSource b,int y){centered(p,b,"‹",6,y,10);centered(p,b,"›",98,y,10);}
    private void centered(PoseStack p,MultiBufferSource b,String text,int x,int y,int width){
        if(text.isEmpty())return;
        float scale=Math.min(1,width/(float)Math.max(1,font.width(text)));
        p.pushPose();p.translate(x,y,0);p.scale(scale,scale,1);
        font.drawInBatch(text,-font.width(text)/2f,0,0xffb0f7b4,false,p.last().pose(),b,Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);p.popPose();
    }
    private static void screenLayer(PoseStack pose,MultiBufferSource buffers,ResourceLocation texture,float depth,int color){
        var vertices=buffers.getBuffer(RenderType.entityTranslucentEmissive(texture));
        var matrix=pose.last();
        for(int corner=0;corner<4;corner++){
            int u=corner>=2?1:0;
            int v=corner==1 || corner==2?1:0;
            vertices.addVertex(matrix,u*104,v*80,depth).setColor(color).setUv(u,v)
                    .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT).setNormal(matrix,0,0,1);
        }
    }
}
