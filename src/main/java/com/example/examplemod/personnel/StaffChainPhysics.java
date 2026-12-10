package com.example.examplemod.personnel;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;

/** Secondary motion lives on a viewing instance, never on the shared model asset. Units are Blockbench pixels. */
final class StaffChainPhysics {
    record Link(Vector3f tip,String driver,float stiffness,float gravity,float bend){}
    private static final class Particle {
        final Vector3f tip=new Vector3f(),velocity=new Vector3f(),previousTarget=new Vector3f();
        final Quaternionf rotation=new Quaternionf();
        long frame;
    }
    static Map<String,Link> read(StaffModel model,JsonObject json){
        Map<String,Link> links=new HashMap<>();
        for(var entry:StaffPack.array(json,"personnel_physics")){
            var chain=entry.getAsJsonObject();var ids=chain.getAsJsonArray("bones");
            for(int i=0;i<ids.size();i++){
                String id=ids.get(i).getAsString();var part=model.parts.get(id);
                if(part==null)continue;
                var next=i+1<ids.size()?model.parts.get(ids.get(i+1).getAsString()):null;
                var tip=new Vector3f();
                if(next!=null)tip.set(next.pivot()).sub(part.pivot());
                else if(i>0)tip.set(part.pivot()).sub(model.parts.get(ids.get(i-1).getAsString()).pivot());
                else {
                    // A single rigid optional part can also swing. Use its furthest geometry as the lever.
                    for(var child:part.children())for(var face:child.faces())for(var vertex:face.points())
                        if(vertex.distanceSquared(part.pivot())>tip.lengthSquared())tip.set(vertex).sub(part.pivot());
                }
                if(tip.lengthSquared()<.001f)continue;
                links.put(id,new Link(tip,i==0?StaffModel.string(chain,"driver",""):"",
                        StaffModel.number(chain,"stiffness",45),StaffModel.number(chain,"gravity",28),
                        (float)Math.toRadians(StaffModel.number(chain,"maxAngle",45))));
            }
        }
        return links;
    }
    private final Map<String,Particle> particles=new HashMap<>();
    private final Matrix4f inverseView=new Matrix4f();
    private StaffModel asset;
    private double previousTime;
    private float dt;
    private long frame;

    void begin(StaffModel model,Matrix4f camera,double time){
        double elapsed=time-previousTime;
        if(asset!=model || elapsed<0 || elapsed>.35)particles.clear();
        asset=model;previousTime=time;
        dt=(float)Math.clamp(elapsed,0,.35);
        inverseView.set(camera).invert();frame++;
    }
    void end(){particles.values().removeIf(p->p.frame!=frame);}

    void bend(String id,Link link,PoseStack stack,StaffScene scene){
        var basis=new Matrix4f(inverseView).mul(stack.last().pose());
        if(Math.abs(basis.determinant3x3())<1e-6f)return;
        var origin=basis.getTranslation(new Vector3f());
        var rest=basis.transformDirection(link.tip(),new Vector3f());
        float length=rest.length();
        if(!(length>.001f) || !Float.isFinite(length))return;
        var target=new Vector3f(rest);
        var driver=scene.motion.get(link.driver());
        if(driver!=null){
            var r=driver.rotation();float rad=(float)Math.PI/180;
            target.rotateZ(r.z*rad*.55f).rotateY(r.y*rad*.55f).rotateX(r.x*rad*.55f)
                    .fma(.55f,driver.position());
        }
        target.add(origin);
        Particle particle=particles.get(id);
        if(particle==null || particle.tip.distanceSquared(origin)>length*length*16+256){
            particle=new Particle();particles.put(id,particle);
            particle.tip.set(rest).add(origin);particle.previousTarget.set(target);
            particle.frame=frame;
            return;
        }
        particle.frame=frame;
        if(dt==0){
            stack.mulPose(particle.rotation);
            return;
        }
        float floor=.5f,gravity=link.gravity(),drag=5;
        var npc=scene.npc;
        if(npc!=null){
            float heading=(float)Math.toRadians(180-npc.getYRot());
            var probe=new Vector3f(particle.tip).rotateY(heading).mul(1/16f);
            double x=npc.getX()+probe.x,y=npc.getY()+probe.y,z=npc.getZ()+probe.z;
            var block=BlockPos.containing(x,y,z);
            if(npc.level().getFluidState(block).is(FluidTags.WATER)){gravity*=.12f;drag=10;}
            floor=Float.NEGATIVE_INFINITY;
            for(int down=0;down<=1;down++){
                var pos=block.below(down);var shape=npc.level().getBlockState(pos).getCollisionShape(npc.level(),pos);
                for(var box:shape.toAabbs()){
                    double surface=pos.getY()+box.maxY;
                    if(x>=pos.getX()+box.minX && x<=pos.getX()+box.maxX && z>=pos.getZ()+box.minZ && z<=pos.getZ()+box.maxZ
                            && surface<=y+.2)floor=Math.max(floor,(float)((surface-npc.getY())*16+.5));
                }
            }
        }
        int steps=Math.max(1,(int)Math.ceil(dt*120));float step=dt/steps;
        var force=new Vector3f();var old=new Vector3f();var direction=new Vector3f();
        var restAxis=new Vector3f(rest).div(length);var turn=new Quaternionf();
        for(int i=1;i<=steps;i++){
            old.set(particle.tip);
            force.set(particle.previousTarget).lerp(target,(float)i/steps).sub(old).mul(link.stiffness());
            force.y-=gravity;
            particle.velocity.fma(step,force).mul((float)Math.exp(-drag*step));
            particle.tip.fma(step,particle.velocity);
            particle.tip.y=Math.max(floor,particle.tip.y);
            direction.set(particle.tip).sub(origin);
            if(direction.lengthSquared()<1e-8f)direction.set(rest);
            direction.normalize();
            float angle=(float)Math.acos(Math.clamp(restAxis.dot(direction),-1f,1f));
            if(angle>link.bend()){
                turn.rotationTo(restAxis,direction);
                new Quaternionf().slerp(turn,link.bend()/angle).transform(restAxis,direction);
            }
            particle.tip.set(origin).fma(length,direction);
            if(step>0)particle.velocity.set(particle.tip).sub(old).div(step);
        }
        particle.previousTarget.set(target);
        basis.invert().transformDirection(direction).normalize();
        particle.rotation.rotationTo(new Vector3f(link.tip()).normalize(),direction);
        stack.mulPose(particle.rotation);
    }
}
