package com.example.examplemod.livestock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid=Fishery.ID,value=Dist.CLIENT)
public final class FishRenderer implements BlockEntityRenderer<FishFarm> {
    private final ModelPart cow,sheep,fleece,pig;
    private final ModelPart chicken;
    private final ModelPart[] models;
    private final RenderType[] skins;
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(Fishery.TYPE.get(),FishRenderer::new);
    }
    FishRenderer(BlockEntityRendererProvider.Context c) {
        cow=c.bakeLayer(ModelLayers.COW);
        sheep=c.bakeLayer(ModelLayers.SHEEP);
        fleece=c.bakeLayer(ModelLayers.SHEEP_FUR);
        pig=c.bakeLayer(ModelLayers.PIG);
        chicken=c.bakeLayer(ModelLayers.CHICKEN);
        models=new ModelPart[]{c.bakeLayer(ModelLayers.COD),c.bakeLayer(ModelLayers.SALMON),
                c.bakeLayer(ModelLayers.TROPICAL_FISH_SMALL),c.bakeLayer(ModelLayers.PUFFERFISH_MEDIUM)};
        skins=java.util.stream.Stream.of("cod","salmon","tropical_a","pufferfish")
                .map(s->RenderType.entityCutoutNoCull(ResourceLocation.withDefaultNamespace("textures/entity/fish/"+s+".png")))
                .toArray(RenderType[]::new);
    }
    private void drawIntake(FishFarm farm,PoseStack pose,MultiBufferSource buffers){
        var client=net.minecraft.client.Minecraft.getInstance();
        var player=client.player;
        if(player==null || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(farm.getBlockPos()))>144)return;
        var held=player.getMainHandItem();
        boolean aiming=client.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit && hit.getBlockPos().equals(farm.getBlockPos());
        if(!aiming && !held.is(net.minecraft.world.item.Items.LEAD) &&
                !(farm.birds?held.is(net.minecraft.world.item.Items.WHEAT_SEEDS):
                held.is(net.minecraft.world.item.Items.WHEAT) || held.is(net.minecraft.world.item.Items.CARROT)))return;
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-farm.face().toYRot()),.5f,.5f,.5f);
        var lines=buffers.getBuffer(RenderType.lines());
        for(int x=-FishFarm.HALF_WIDTH;x<=FishFarm.HALF_WIDTH;x++){
            for(int z=-FishFarm.DEPTH;z<0;z++){
                var foot=farm.world(new BlockPos(x,0,z));
                int y=1;
                while(y>-2 && farm.getLevel().getBlockState(foot.above(y-1)).getCollisionShape(farm.getLevel(),foot.above(y-1)).isEmpty())y--;
                LevelRenderer.renderLineBox(pose,lines,x+.03,y+.035,z+.03,x+.97,y+.07,z+.97,.4f,1f,.56f,.82f);
            }
        }
        pose.popPose();
    }
    private static RenderType hide(String path){
        return RenderType.entityCutoutNoCull(ResourceLocation.withDefaultNamespace("textures/entity/"+path+".png"));
    }
    private void renderHerd(FishFarm farm,PoseStack pose,MultiBufferSource buffers,int overlay,double time){
        var kind=farm.fish();
        var body=switch(kind){case COW->cow;case SHEEP->sheep;default->pig;};
        var skin=hide(switch(kind){case COW->"cow/cow";case SHEEP->"sheep/sheep";default->"pig/pig";});
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-farm.face().toYRot()),.5f,.5f,.5f);
        for(int i=0;i<farm.stock.size();i++){
            boolean stall=i>=6;
            double phase=time*.4+i*2.7;
            double x=stall?-8.1-(i-6)*3:-9.5-(i%3)*3.4+.55*Math.sin(phase);
            double z=stall?10.65:2.35+(i/3)*2.25+.32*Math.cos(phase);
            int light=LevelRenderer.getLightColor(farm.getLevel(),farm.world(BlockPos.containing(x,1,z)));
            pose.pushPose();
            pose.translate(x,0,z);
            pose.mulPose(Axis.YP.rotationDegrees(stall?0:(float)(i*127+Math.sin(phase)*25)));
            pose.scale(1,-1,1);
            pose.translate(0,-1.5,0);
            var head=body.getChild("head");
            head.xRot=stall?.12f:(float)Math.max(0,Math.sin(phase*2))*.93f;
            head.yRot=(float)Math.sin(phase*3)*.25f;
            body.render(pose,buffers.getBuffer(skin),light,overlay);
            if(kind==FishFarm.Fish.SHEEP){
                fleece.getChild("head").copyFrom(head);
                fleece.render(pose,buffers.getBuffer(hide("sheep/sheep_fur")),light,overlay,farm.wool.getTextureDiffuseColor()|0xff000000);
            }
            pose.popPose();
        }
        pose.popPose();
    }
    public AABB getRenderBoundingBox(FishFarm farm){return new AABB(farm.getBlockPos()).inflate(27);}
    public void render(FishFarm farm,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if(farm.awaitingPair() && farm.telemetry().assembled())drawIntake(farm,pose,buffers);
        var fish=farm.fish();
        if(fish==null || !farm.telemetry().assembled())return;
        var level=farm.getLevel();
        double t=(level.getGameTime()%24000+partial)*Math.PI/120;
        if(farm.barn){
            renderHerd(farm,pose,buffers,overlay,t);
            return;
        }
        if(farm.birds){
            PoultryScene.draw(farm,chicken,partial,pose,buffers,overlay);
            return;
        }
        int index=fish.ordinal();
        var buffer=buffers.getBuffer(skins[index]);
        var cells=FishPlan.current().surface;
        pose.pushPose();
        pose.rotateAround(Axis.YP.rotationDegrees(180-farm.face().toYRot()),.5f,.5f,.5f);
        for(int i=0;i<=farm.stock.size();i++) {
            boolean hatch=i==0;
            BlockPos p=hatch?FishPlan.LIVE:cells.get((i*43+cells.size()/4)%cells.size());
            double phase=t+i*2.4;
            double radius=hatch?.08:.36;
            pose.pushPose();
            pose.translate(p.getX()+.5+radius*Math.cos(phase),p.getY()+.63+.09*Math.sin(2*phase),p.getZ()+.5+radius*Math.sin(phase));
            pose.mulPose(Axis.YP.rotation((float)(Math.PI-phase+.12*Math.sin(phase*9))));
            float size=hatch?.53f:.84f;
            pose.scale(size,-size,size);
            pose.translate(0,-1.32,0);
            models[index].render(pose,buffer,light,overlay,fish==FishFarm.Fish.TROPICAL?0xffff9d38:0xffffffff);
            pose.popPose();
        }
        pose.popPose();
    }
}
