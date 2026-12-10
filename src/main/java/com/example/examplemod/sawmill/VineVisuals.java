package com.example.examplemod.sawmill;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import com.example.examplemod.client.render.MovingModels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid=Sawmill.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class VineVisuals implements BlockEntityRenderer<VineNode> {
    private static final ModelResourceLocation FERN = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Sawmill.ID, "block/biotech/fern"));
    // Petiole anchors follow the bends of the three baked stem sections, in model pixels.
    private record Frond(float x, float y, float z, float heading) {}
    private static final Frond[][] FRONDS = {
            {new Frond(7.25f, 3.1f, 7.7f, 45), new Frond(8.6583f, 8, 7.7f, 225), new Frond(8.6583f, 12.5f, 7.7f, 135)},
            {new Frond(8.6583f, 3.7f, 7.7f, 315), new Frond(8.6583f, 9.1f, 9.1083f, 135), new Frond(8.6583f, 12.8f, 9.1083f, 225)},
            {new Frond(7.25f, 5.5f, 9.1083f, 225), new Frond(7.25f, 8, 8.7769f, 45), new Frond(7.25f, 12.5f, 7.7f, 315)}
    };

    @SubscribeEvent public static void models(ModelEvent.RegisterAdditional event) {
        event.register(FERN);
    }

    private static void renderFronds(VineNode node, double time, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var state = node.getBlockState();
        var client = Minecraft.getInstance();
        var model = client.getModelManager().getModel(FERN);
        var renderer = client.getBlockRenderer().getModelRenderer();
        var vertices = buffers.getBuffer(RenderType.cutout());
        for(int i=0;i<3;i++){
            pose.pushPose();
            transform(node,i,time,pose);
            renderer.renderModel(pose.last(), vertices, state, model, 1, 1, 1, light, overlay, ModelData.EMPTY, RenderType.cutout());
            pose.popPose();
        }
    }
    private static void transform(VineNode node,int index,double time,PoseStack pose){
        var state=node.getBlockState();
        var pos=node.getBlockPos();
        double phase = time * (Math.PI / 70) + pos.getX() * .61 + pos.getZ() * .39 + pos.getY() * .47;
        var frond=FRONDS[state.getValue(BiotechBlock.GROWTH)][index];
        double wave = phase + frond.y() * .37;
        pose.translate(frond.x() / 16, frond.y() / 16, frond.z() / 16);
        pose.mulPose(Axis.YP.rotationDegrees(frond.heading()));
        pose.mulPose(Axis.ZP.rotationDegrees((float)(4.4 * Math.sin(wave) + 1.2 * Math.sin(2 * wave))));
        pose.mulPose(Axis.XP.rotationDegrees((float)(2.7 * Math.cos(wave))));
    }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e){
        MovingModels.register(Sawmill.NODE.get(),(node,index,partial,pose)->{
            transform(node,index,Math.floorMod(node.getLevel().getGameTime(),140)+partial,pose);
            return true;
        },FERN,FERN,FERN);
        e.registerBlockEntityRenderer(Sawmill.NODE.get(),ctx->new VineVisuals());
        e.registerBlockEntityRenderer(Sawmill.MACHINE.get(), ctx -> new MillConsoleRenderer());
    }
    public AABB getRenderBoundingBox(VineNode node){return new AABB(node.getBlockPos()).inflate(2);}
    public void render(VineNode node,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var level=node.getLevel();
        if(level==null)return;
        if(!MovingModels.enabled(node))renderFronds(node, Math.floorMod(level.getGameTime(), 140) + partial, pose, buffers, light, overlay);
        for(var link:node.visible){
            int start=LevelRenderer.getLightColor(level,node.getBlockPos().relative(VineLink.side(link.socket())));
            int end=LevelRenderer.getLightColor(level,node.getBlockPos().offset(link.offset()).relative(link.face()));
            int outside=LightTexture.pack(Math.max(LightTexture.block(start),LightTexture.block(end)),
                    Math.max(LightTexture.sky(start),LightTexture.sky(end)));
            draw(link,pose,buffers,outside,false);
        }
    }
    static void draw(VineLink link,PoseStack pose,MultiBufferSource buffers,int light,boolean ghost){
        var layer=ghost?RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS):RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS);
        var vertices=buffers.getBuffer(layer);
        var port=VineLink.port(link.socket());
        var n=VineLink.normal(VineLink.side(link.socket()));
        var metal=sprite(Blocks.CUT_COPPER);
        int alpha=ghost?145:255;
        // Octagonal brass flange, dark gasket and flared ceramic lip.
        tube(pose,vertices,metal,port,port.add(n.scale(.026)),.081,0xf8ca89,alpha,light);
        tube(pose,vertices,metal,port.add(n.scale(.026)),port.add(n.scale(.064)),.058,0x444c44,alpha,light);
        tube(pose,vertices,metal,port.add(n.scale(.064)),port.add(n.scale(.101)),.068,0xe7b372,alpha,light);
        tube(pose,vertices,metal,port.add(n.scale(.101)),port.add(n.scale(.104)),.044,0x394536,alpha,light);
        var tex = texture(link);
        var quad=buffers.getBuffer(ghost?RenderType.entityTranslucent(tex):RenderType.entityCutoutNoCull(tex));
        var start=link.start().add(VineLink.normal(link.face()).scale((link.socket()%4)*.0015));
        var half=link.across().scale(.5);
        var end=start.add(link.direction().scale(.5*link.steps()));
        var normal=link.across().cross(link.direction()).normalize();
        vertex(pose,quad,start.subtract(half),0,0,normal,0xffffff,alpha,light);
        vertex(pose,quad,start.add(half),1,0,normal,0xffffff,alpha,light);
        vertex(pose,quad,end.add(half),1,1,normal,0xffffff,alpha,light);
        vertex(pose,quad,end.subtract(half),0,1,normal,0xffffff,alpha,light);
    }
    private static ResourceLocation texture(VineLink link) {
        String suffix = link.pattern()==0 ? "" : "_"+link.pattern();
        return ResourceLocation.fromNamespaceAndPath(Sawmill.ID,"textures/block/biotech/vine_"+link.steps()+suffix+".png");
    }
    private static TextureAtlasSprite sprite(Block b){return Minecraft.getInstance().getBlockRenderer().getBlockModel(b.defaultBlockState()).getParticleIcon();}
    private static void tube(PoseStack pose,VertexConsumer out,TextureAtlasSprite tex,Vec3 a,Vec3 b,double radius,int rgb,int alpha,int light){
        var axis=b.subtract(a).normalize();
        var x=axis.cross(Math.abs(axis.y)<.85?new Vec3(0,1,0):new Vec3(1,0,0)).normalize().scale(radius);
        var y=axis.cross(x);
        for(int i=0;i<8;i++){
            double a0=i*Math.PI/4, a1=(i+1)*Math.PI/4;
            var first=x.scale(Math.cos(a0)).add(y.scale(Math.sin(a0)));
            var next=x.scale(Math.cos(a1)).add(y.scale(Math.sin(a1)));
            var capNormal=axis;
            vertex(pose,out,b,.5f*(tex.getU0()+tex.getU1()),tex.getV0(),capNormal,rgb,alpha,light);
            vertex(pose,out,b.add(first),tex.getU0(),tex.getV1(),capNormal,rgb,alpha,light);
            vertex(pose,out,b.add(next),tex.getU1(),tex.getV1(),capNormal,rgb,alpha,light);
            vertex(pose,out,b,tex.getU1(),tex.getV0(),capNormal,rgb,alpha,light);
            var normal=first.add(next).normalize();
            vertex(pose,out,a.add(first),tex.getU0(),tex.getV0(),normal,rgb,alpha,light);
            vertex(pose,out,a.add(next),tex.getU1(),tex.getV0(),normal,rgb,alpha,light);
            vertex(pose,out,b.add(next),tex.getU1(),tex.getV1(),normal,rgb,alpha,light);
            vertex(pose,out,b.add(first),tex.getU0(),tex.getV1(),normal,rgb,alpha,light);
        }
    }
    private static void vertex(PoseStack pose,VertexConsumer out,Vec3 p,float u,float v,Vec3 n,int rgb,int alpha,int light){
        out.addVertex(pose.last(),(float)p.x,(float)p.y,(float)p.z).setColor(rgb>>16&255,rgb>>8&255,rgb&255,alpha).setUv(u,v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose.last(),(float)n.x,(float)n.y,(float)n.z);
    }
    @EventBusSubscriber(modid=Sawmill.ID,value=Dist.CLIENT)
    public static final class Preview {
        @SubscribeEvent public static void render(RenderLevelStageEvent event){
            if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)return;
            var mc=Minecraft.getInstance();var p=mc.player;var level=mc.level;
            if(p==null||level==null||p.isShiftKeyDown()||mc.hitResult==null)return;
            var tool=p.getMainHandItem().is(Sawmill.TOOL.get())?p.getMainHandItem():p.getOffhandItem();
            if(!tool.is(Sawmill.TOOL.get()))return;
            var selected=Grafter.selected(tool,level,p.getUUID());
            if(selected==null || !level.hasChunkAt(selected.pos())||!(level.getBlockEntity(selected.pos()) instanceof VineNode node))return;
            var hit = mc.hitResult instanceof BlockHitResult block && block.getType()==HitResult.Type.BLOCK ? block : null;
            if(hit!=null && hit.getBlockPos().equals(selected.pos()))return;
            var link=hit==null || selected.pos().distSqr(hit.getBlockPos())>9 ? VineLink.airborne(level,selected.pos(),selected.socket(),p.getEyePosition(),p.getLookAngle(),Grafter.steps(tool))
                    : VineLink.propose(level,selected.pos(),selected.socket(),hit,Grafter.steps(tool),node.visible);
            var pose=event.getPoseStack();pose.pushPose();
            var origin=Vec3.atLowerCornerOf(selected.pos()).subtract(event.getCamera().getPosition());pose.translate(origin.x,origin.y,origin.z);
            var buffers=mc.renderBuffers().bufferSource();
            if(link!=null && node.visible.stream().noneMatch(v->v.socket()==link.socket())){
                var preview = link.withPattern(selected.pattern());
                draw(preview,pose,buffers,LightTexture.FULL_BRIGHT,true);
                buffers.endBatch(RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS));
                buffers.endBatch(RenderType.entityTranslucent(texture(preview)));
            }else{
                LevelRenderer.renderLineBox(pose,buffers.getBuffer(RenderType.lines()),new AABB(hit==null ? BlockPos.ZERO : hit.getBlockPos().subtract(selected.pos())).inflate(.005),1,.2f,.15f,1);
                buffers.endBatch(RenderType.lines());
            }
            pose.popPose();
        }
    }
}
