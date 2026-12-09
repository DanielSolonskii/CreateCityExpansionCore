package com.example.examplemod.client.screen;

import com.example.examplemod.projectboard.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class BoardRenderer implements BlockEntityRenderer<BoardEntity> {
    private final Font font;
    BoardRenderer(BlockEntityRendererProvider.Context context){font=context.getFont();}
    @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers event){
        event.registerBlockEntityRenderer(ProjectBoards.ENTITY.get(),BoardRenderer::new);
    }
    @SubscribeEvent public static void menus(RegisterMenuScreensEvent event){
        event.register(ProjectBoards.MENU.get(),BoardScreen::new);
    }
    @Override public void render(BoardEntity board,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var title=board.displayTitle();
        var facing=board.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        pose.pushPose();
        pose.translate(.5,14.68/16,.5);
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        pose.translate(0,0,(8-5.73)/16);
        float scale=Math.min(.010f,.79f/Math.max(1,font.width(title)));
        pose.scale(scale,-scale,scale);
        font.drawInBatch(title,-font.width(title)/2f,-font.lineHeight/2f,0xfff2dfaf,false,pose.last().pose(),buffers,Font.DisplayMode.NORMAL,0,light);
        pose.popPose();
    }
}
