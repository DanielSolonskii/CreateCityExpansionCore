package com.example.examplemod.belt;

import com.example.examplemod.CreateCityExpansionCore;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.content.kinetics.belt.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

@EventBusSubscriber(modid=CreateCityExpansionCore.MODID,value=Dist.CLIENT)
public final class ShelfClient {
    private static final Set<BeltBlockEntity> visible=Collections.newSetFromMap(new WeakHashMap<>());
    private record QuarryRun(Direction outlet,double travel,ItemStack sample){}
    private static final Map<BlockPos,QuarryRun> quarryRuns=new HashMap<>();
    public static void quarryRun(BlockPos bottom,int length,Direction outlet,double travel,ItemStack sample){
        var run=new QuarryRun(outlet,travel,sample);
        for(int i=0;i<length;i++)quarryRuns.put(bottom.above(i),run);
    }

    private static final RenderType STEEL = RenderType.entitySolid(ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID, "textures/block/shelf_belt_plate.png"));
    private static final ModelPart TRAY = makePlate(0, 12, 1, 6);
    private static final ModelPart LIP = makePlate(10, 12, 2, 1);
    private static final ModelPart FOLDED = makePlate(17, 12, 1, 3);

    private static ModelPart makePlate(int textureY,int width,int height,int depth){
        return layer(textureY,width,height,depth).bakeRoot();
    }

    static LayerDefinition layer(int textureY, int width, int height, int depth) {
        var mesh = new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("plate", CubeListBuilder.create().texOffs(0, textureY)
                .addBox(-width / 2f, -height / 2f, -depth / 2f, width, height, depth), PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 32);
    }

    private static net.minecraft.client.multiplayer.ClientLevel clockLevel;
    private static long lastFrame;
    private static double displayTick;

    // World time packets can move the client's tick counter backwards. Keep the
    // presentation timeline monotonic and gently follow the server's clock rate.
    static double displayFraction(Minecraft mc,float partial){
        var level=mc.level;
        long now=System.nanoTime();
        long tick=level.getGameTime();
        double target=tick+partial-1;
        if(level!=clockLevel || now-lastFrame>2_000_000_000L){
            clockLevel=level;
            displayTick=target;
        }else if(!mc.isPaused() && !level.tickRateManager().isFrozen()){
            double elapsed=Math.min((now-lastFrame)*1e-9,.10)*level.tickRateManager().tickrate();
            double error=target-(displayTick+elapsed);
            displayTick+=elapsed*(1+Math.clamp(error*.5,-.35,.35));
        }
        lastFrame=now;
        return displayTick-tick;
    }

    public static void track(BeltBlockEntity belt){visible.add(belt);}
    private static ShelfBatch batch;
    private static final PoseStack local=new PoseStack();

    @SubscribeEvent public static void prepare(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event){
        var mc=Minecraft.getInstance();
        var manager=mc.level==null || visible.isEmpty()?null:
                dev.engine_room.flywheel.api.visualization.VisualizationManager.get(mc.level);
        if(batch!=null && batch.manager!=manager){
            if(batch.level()==mc.level && batch.manager==dev.engine_room.flywheel.api.visualization.VisualizationManager.get(mc.level))batch.manager.effects().queueRemove(batch);
            batch=null;
        }
        if(manager==null)return;
        if(batch==null){
            batch=new ShelfBatch(mc.level,manager);
            manager.effects().queueAdd(batch);
        }
        batch.reset();
        float partial=mc.getTimer().getGameTimeDeltaPartialTick(false);
        var camera=mc.gameRenderer.getMainCamera().getPosition();
        collect(mc,camera,local,null,partial,null);
        quarryRuns.clear();
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)return;
        var mc=Minecraft.getInstance();var camera=event.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();var pose=event.getPoseStack();
        if(batch!=null && batch.level()==mc.level && batch.ready){
            for(var load:batch.loads){
                pose.pushPose();
                pose.translate(load.pos.getX()+.5-camera.x,load.pos.getY()+.5-camera.y,load.pos.getZ()+.5-camera.z);
                pose.mulPose(load.matrix);
                load.draw.accept(pose,buffers);
                pose.popPose();
            }
            if(!batch.loads.isEmpty())buffers.endBatch();
            return;
        }
        var partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        collect(mc,camera,pose,buffers,partial,event);
        quarryRuns.clear();
        if(!visible.isEmpty())buffers.endBatch();
    }

    private static void collect(Minecraft mc,Vec3 camera,PoseStack pose,MultiBufferSource buffers,float partial,RenderLevelStageEvent event){
        double fraction=displayFraction(mc,partial);
        for(var it=visible.iterator();it.hasNext();){
            var belt=it.next();var shelf=((ShelfCarrier)belt).ccec$shelf();
            if(shelf==null || belt.isRemoved() || belt.getLevel()!=mc.level){it.remove();continue;}
            var pos=belt.getBlockPos();var origin=Vec3.atCenterOf(pos);
            if(camera.distanceToSqr(origin)>80*80 || event!=null && !event.getFrustum().isVisible(new AABB(pos).inflate(1)))continue;
            var state=belt.getBlockState();var slope=state.getValue(BeltBlock.SLOPE);
            var facing=state.getValue(BeltBlock.HORIZONTAL_FACING);
            int light=LevelRenderer.getLightColor(mc.level,pos);
            pose.pushPose();
            if(buffers==null)batch.pos=pos;
            else pose.translate(origin.x-camera.x,origin.y-camera.y,origin.z-camera.z);
            if(slope==BeltSlope.VERTICAL){
                var run=belt.getSpeed()==0 && shelf.cargo.isEmpty()?quarryRuns.get(pos):null;
                var face=run!=null?run.outlet().getOpposite():shelf.intake==null?facing:shelf.intake;
                pose.mulPose(Axis.YP.rotationDegrees(-face.toYRot()));
                drawVertical(belt,shelf,face,fraction,run,pose,buffers,light);
            }else{
                pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
                if(slope==BeltSlope.SIDEWAYS)pose.mulPose(Axis.ZP.rotationDegrees(90));
                if(slope==BeltSlope.UPWARD || slope==BeltSlope.DOWNWARD)pose.mulPose(Axis.XP.rotationDegrees(slope==BeltSlope.UPWARD?-45:45));
                double t=((belt.getLevel().getGameTime()+partial)*belt.getDirectionAwareBeltMovementSpeed())%1;
                pose.translate(0,.37,t-Math.floor(t)-.5);plate(FOLDED,pose,buffers,light,1,.03f*16,.16f*16/3);
            }
            pose.popPose();
        }
    }
    // Create 6.0.10 belt/end: side wall is 5/16 from center, shoulder reaches 7/16,
    // and the cap reaches 8.05/16. Coordinates below are relative to the shaft center.
    private static final double HINGE = .32;
    private static final double RETURN_HINGE = .41; // clearance for the folded lip
    private static final double SHOULDER = .44;
    private static final double CORNER = .095;
    private static final double CROWN = SHOULDER + CORNER;
    private static final double ARC = Math.PI * CORNER / 2;
    private static final double FRONT = HINGE - CORNER;
    private static final double BACK = RETURN_HINGE - CORNER;
    private static final double RISE = .5 + SHOULDER;

    private static double ease(double t){
        t=Math.clamp(t,0,1);
        return t*t*(3-2*t);
    }

    private static void drawTray(PoseStack pose, MultiBufferSource buffers, int light,
                                 double y,double z,double tilt){
        pose.pushPose();
        pose.translate(0,y,z);
        pose.mulPose(Axis.XP.rotationDegrees((float)tilt));
        pose.translate(0,0,.18);
        plate(TRAY,pose,buffers,light,.76f*16/12,.045f*16,.36f*16/6);
        pose.translate(0,.04,.16);
        plate(LIP,pose,buffers,light,.76f*16/12,.09f*16/2,.04f*16);
        pose.popPose();
    }

    private record Tray(double y,double z,double tilt){
        void draw(PoseStack pose,MultiBufferSource buffers,int light){
            drawTray(pose,buffers,light,y,z,tilt);
        }

        void carry(BeltBlockEntity belt,ItemStack payload,Direction face,PoseStack pose,
                   MultiBufferSource buffers,int light){
            pose.pushPose();
            pose.translate(0,y,z);
            pose.mulPose(Axis.XP.rotationDegrees((float)tilt));
            drawLoad(belt,payload,face,pose,buffers,light,0,.0225,.20,0);
            pose.popPose();
        }
    }

    private static void drawVertical(BeltBlockEntity belt,ShelfSegment shelf,Direction face,double fraction,QuarryRun run,
                                     PoseStack pose,MultiBufferSource buffers,int light){
        double travel=run==null?shelf.travel(belt,fraction):run.travel();
        double phase=travel-Math.floor(travel);
        boolean top=ShelfSegment.isEnd(belt,true);
        boolean bottom=ShelfSegment.isEnd(belt,false);
        int count=top?2:1;
        double cargo=run==null?shelf.cargoPitch(travel,count):travel-Math.floor(travel/count)*count;
        var payload=run==null?shelf.cargo:run.sample();
        boolean occupied=!payload.isEmpty();
        Discharge guide=top && (run!=null || shelf.intake!=null)?new Discharge(face,run!=null?run.outlet():shelf.output(belt)):null;
        if(guide!=null)guide.draw(pose,buffers,light);

        // A segment ownership packet can precede the interpolated crossing by one frame,
        // or arrive a tick later. Continue drawing on the neighboring carrier across that seam.
        if(occupied && !shelf.isWaiting() && (cargo<0 || cargo>=count)){
            int step=cargo<0?-1:1;
            var neighbor=belt.getLevel().getBlockEntity(belt.getBlockPos().above(step));
            if(neighbor instanceof BeltBlockEntity other && ShelfSegment.vertical(other)!=null){
                double local=cargo<0?cargo+(ShelfSegment.isEnd(other,true)?2:1):cargo-count;
                pose.pushPose();
                pose.translate(0,step,0);
                Tray tray=ShelfSegment.isEnd(other,true)?upper(local):ShelfSegment.isEnd(other,false)?
                        lower(2+local):new Tray(local-.5,HINGE,0);
                tray.carry(belt,payload,face,pose,buffers,light);
                pose.popPose();
                occupied=false;
            }
        }
        if(occupied && guide!=null && cargo>=2){
            guide.carry(belt,payload,face,pose,buffers,light,2);
            occupied=false;
        }

        // Render the carrier and its contents from the very same sampled hinge.
        int slot=occupied?(int)Math.clamp(Math.floor(cargo),0,count-1):-1;
        int trays=top || bottom?3:2;
        for(int i=0;i<trays;i++){
            boolean loaded=i==(bottom && slot>=0?slot+2:slot);
            double pitch=phase+i;
            if(loaded && run==null && shelf.isWaiting())pitch=(bottom?2:0)+Math.clamp(cargo,0,count);
            Tray tray=top?upper(pitch):bottom?lower(pitch):
                    i==0?new Tray(pitch-.5,HINGE,0):new Tray(1.5-pitch,-RETURN_HINGE,-90);
            tray.draw(pose,buffers,light);
            if(loaded){
                if(top && guide!=null && (pitch>=RELEASE || cargo>=2))
                    guide.carry(belt,payload,face,pose,buffers,light,cargo>=2?2:pitch);
                else tray.carry(belt,payload,face,pose,buffers,light);
            }
        }
    }

    private static Tray lower(double pitch){
        double length=2*(RISE+ARC)+FRONT+BACK;
        double d=pitch+(length-3)*ease(pitch/3);
        double y,z,tilt;
        if(d<RISE){
            y=.5-d;z=-RETURN_HINGE;tilt=-90;
        }else if(d<RISE+ARC){
            double angle=(d-RISE)/CORNER;
            y=-SHOULDER-CORNER*Math.sin(angle);z=-BACK-CORNER*Math.cos(angle);
            tilt=-90-Math.toDegrees(angle);
        }else if(d<RISE+ARC+FRONT+BACK){
            double u=(d-RISE-ARC)/(FRONT+BACK);
            y=-CROWN;z=-BACK+u*(FRONT+BACK);tilt=-180-90*ease(u);
        }else if(d<length-RISE){
            double angle=(d-(length-RISE-ARC))/CORNER;
            y=-SHOULDER-CORNER*Math.cos(angle);z=FRONT+CORNER*Math.sin(angle);
            tilt=-270-Math.toDegrees(angle);
        }else{
            y=.5-(length-d);z=HINGE;tilt=0;
        }
        return new Tray(y,z,tilt);
    }

    private static Tray upper(double pitch){
        double topStart=RISE+ARC;
        double topEnd=topStart+FRONT+BACK;
        double length=topEnd+ARC+RISE;
        double distance=pitch+(length-3)*ease(pitch/3);
        double y,z,tilt;
        if(distance<RISE){
            y=distance-.5;z=HINGE;tilt=0;
        }else if(distance<topStart){
            double angle=(distance-RISE)/CORNER;
            y=SHOULDER+CORNER*Math.sin(angle);
            z=FRONT+CORNER*Math.cos(angle);
            tilt=0;
        }else if(distance<topEnd){
            y=CROWN;z=FRONT-(distance-topStart);
            // The hinged tray stays level until the item is resting on the discharge tongue.
            tilt=-90*ease((distance-distanceAt(RELEASE))/(topEnd-distanceAt(RELEASE)));
        }else if(distance<topEnd+ARC){
            double angle=(distance-topEnd)/CORNER;
            y=SHOULDER+CORNER*Math.cos(angle);
            z=-BACK-CORNER*Math.sin(angle);
            tilt=-90;
        }else{
            y=SHOULDER-(distance-topEnd-ARC);z=-RETURN_HINGE;tilt=-90;
        }
        return new Tray(y,z,tilt);
    }

    private static final double RELEASE=1.36;

    private static double distanceAt(double pitch){
        double length=2*(RISE+ARC)+FRONT+BACK;
        return pitch+(length-3)*ease(pitch/3);
    }

    private static final class Discharge {
        // The tongue fills the gap from the flat crown to the receiving conveyor.
        final double start=upper(RELEASE).z+.20, x,z, flatEnd;
        Discharge(Direction face,Direction outlet){
            x=(face.getStepZ()*outlet.getStepX()-face.getStepX()*outlet.getStepZ())*ShelfSegment.LANDING_DISTANCE;
            z=(face.getStepX()*outlet.getStepX()+face.getStepZ()*outlet.getStepZ())*ShelfSegment.LANDING_DISTANCE;
            flatEnd=Math.abs(x)>.5?.54:.49;
        }
        double height(double u){
            double slope=Math.clamp((u-flatEnd)/(.88-flatEnd),0,1);
            return CROWN+.014-(CROWN+.014-.3375)*slope;
        }
        void draw(PoseStack pose,MultiBufferSource buffers,int light){
            span(pose,buffers,light,0,flatEnd);
            span(pose,buffers,light,flatEnd,.88);
        }
        void span(PoseStack pose,MultiBufferSource buffers,int light,double a,double b){
            double dx=x*(b-a),dz=(z-start)*(b-a),dy=height(b)-height(a);
            double horizontal=Math.hypot(dx,dz);
            pose.pushPose();
            pose.translate(x*(a+b)/2,(height(a)+height(b))/2-.013,start+(z-start)*(a+b)/2);
            pose.mulPose(Axis.YP.rotation((float)Math.atan2(dx,dz)));
            pose.mulPose(Axis.XP.rotation((float)-Math.atan2(dy,horizontal)));
            plate(TRAY,pose,buffers,light,.41f*16/12,.026f*16,(float)Math.hypot(horizontal,dy)*16/6);
            pose.popPose();
        }
        void carry(BeltBlockEntity belt,ItemStack payload,Direction face,PoseStack pose,
                   MultiBufferSource buffers,int light,double pitch){
            double u=ease((pitch-RELEASE)/(2-RELEASE));
            drawLoad(belt,payload,face,pose,buffers,light,x*u,height(u)+.0085*(1-u),start+(z-start)*u,u);
        }
    }

    private static final Map<BakedModel,Double> flatFeet=new WeakHashMap<>();
    private static final Map<BakedModel,Double> uprightFeet=new WeakHashMap<>();

    private static double supportOffset(BakedModel model,boolean flat){
        var cache=flat?flatFeet:uprightFeet;
        return cache.computeIfAbsent(model,key->{
            var transform=new PoseStack();
            if(flat)transform.mulPose(Axis.XP.rotationDegrees(90));
            var geometry=key.applyTransform(ItemDisplayContext.FIXED,transform,false);
            transform.translate(-.5,-.5,-.5);
            var matrix=transform.last().pose();
            var random=RandomSource.create(42);
            double min=Double.POSITIVE_INFINITY;
            // Include unculled faces as well as all six culled face lists.
            for(int i=-1;i<Direction.values().length;i++){
                random.setSeed(42);
                var side=i<0?null:Direction.values()[i];
                for(var quad:geometry.getQuads(null,side,random)){
                    int[] data=quad.getVertices();
                    for(int v=0;v<data.length;v+=data.length/4){
                        float x=Float.intBitsToFloat(data[v]), y=Float.intBitsToFloat(data[v+1]);
                        float z=Float.intBitsToFloat(data[v+2]);
                        min=Math.min(min,matrix.m01()*x+matrix.m11()*y+matrix.m21()*z+matrix.m31());
                    }
                }
            }
            return Double.isFinite(min)?-min:flat?.015:.5;
        });
    }

    private static void drawLoad(BeltBlockEntity belt,ItemStack payload,Direction face,PoseStack pose,
                                 MultiBufferSource buffers,int light,double x,double floor,double z,double blend){
        if(payload.isEmpty())return;
        if(buffers==null){
            batch.loads.add(new ShelfBatch.Load(batch.pos,new org.joml.Matrix4f(pose.last().pose()),
                    (p,b)->drawLoad(belt,payload,face,p,b,light,x,floor,z,blend)));
            return;
        }
        var mc=Minecraft.getInstance();
        var model=mc.getItemRenderer().getModel(payload,belt.getLevel(),null,0);
        boolean upright=BeltHelper.isItemUpright(payload);
        boolean flat=!model.isGui3d() && !upright;
        boolean parcel=com.simibubi.create.content.logistics.box.PackageItem.isPackage(payload);
        pose.pushPose();
        float size=(float)(.48+((parcel?1.5:.5)-.48)*blend);
        double feet=size*supportOffset(model,flat);
        // Match Create's native item transform at the final handoff.
        double nativeOffset=flat?.00625:upright?.19375:parcel?.35:.10;
        double landing=ease((blend-.88)/.12);
        pose.translate(x,floor+feet+(nativeOffset-feet)*landing,z);
        float heading=face.toYRot()+180;
        if(upright){
            var view=Vec3.atCenterOf(belt.getBlockPos()).subtract(mc.gameRenderer.getMainCamera().getPosition());
            heading+=(float)Math.toDegrees(Math.atan2(view.x,view.z))+180;
        }
        pose.mulPose(Axis.YP.rotationDegrees(net.minecraft.util.Mth.wrapDegrees(heading)*(float)blend));
        if(flat)pose.mulPose(Axis.XP.rotationDegrees(90));
        pose.scale(size,size,size);
        mc.getItemRenderer().renderStatic(payload,ItemDisplayContext.FIXED,light,OverlayTexture.NO_OVERLAY,pose,buffers,belt.getLevel(),0);
        pose.popPose();
    }

    private static void plate(ModelPart part, PoseStack pose, MultiBufferSource buffers, int light,
                              float sx, float sy, float sz) {
        pose.pushPose();
        pose.scale(sx, sy, sz);
        if(buffers==null)batch.add(part==TRAY?0:part==LIP?1:2,pose.last().pose(),light);
        else part.render(pose, buffers.getBuffer(STEEL), light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
}
