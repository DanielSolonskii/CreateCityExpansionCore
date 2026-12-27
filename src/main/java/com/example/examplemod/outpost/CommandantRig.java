package com.example.examplemod.outpost;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import static com.example.examplemod.outpost.CommandantMotion.*;

/** Solve joints every server tick, send interpolated poses over ordinary display packets. */
final class CommandantRig {
    private final OutpostModel model;
    private final ServerLevel level;
    private final CommandantStride stride = new CommandantStride();
    private double head, pitch, hem, hemSpeed, recoil, recoilSpeed, brace, guard;
    private boolean firing, stagger;
    private Vec3 last, muzzle, plate, core;

    CommandantRig(OutpostModel model,ServerLevel level) {
        this.model=model;
        this.level=level;
    }

    Vec3 muzzle() { return muzzle; }
    Vec3 shield() { return plate; }
    Vec3 reactor() { return core; }

    private static Vec3 local(Vec3 root,double yaw,double x,double y,double z) {
        return root.add(right(yaw).scale(x)).add(0,y,0).add(forward(yaw).scale(z));
    }
    private static Vec3 down(Vec3 origin,double yaw,double pitch,double length) {
        return local(origin,yaw,0,-length*Math.cos(pitch),-length*Math.sin(pitch));
    }

    private static void bone(OutpostModel.OutpostJoint joint,Vec3 start,Vec3 end,double yaw) {
        Vec3 delta=end.subtract(start);
        // Keep the front of the greave facing out even when the calf swings backwards.
        double along=forward(yaw).dot(delta);
        double lateral=right(yaw).dot(delta);
        double offset=Math.atan2(-lateral,along);
        if (offset>Math.PI/2) offset-=Math.PI;
        if (offset< -Math.PI/2) offset+=Math.PI;
        offset=Math.clamp(offset,-.49,.49);
        double angle=-Math.atan2(forward(yaw+offset).dot(delta),-delta.y);
        joint.place(start,yaw+offset,angle);
    }

    void animate(CommandantMotion state,double shieldAngle,boolean open,boolean charging,int age) {
        Vec3 root=state.feet;
        double yaw=state.yaw;
        double speed=last==null ? 0 : Math.min(.6,last.distanceTo(root));
        last=root;
        stride.tick(root,yaw,open,state.ramming);
        boolean fired=firing && !charging;
        boolean forced=age==0 || firing!=charging || stagger!=open;
        firing=charging;
        stagger=open;
        if (fired) {
            recoilSpeed=.55;
            level.sendParticles(ParticleTypes.FLAME,muzzle.x,muzzle.y,muzzle.z,30,.25,.25,.25,.12);
            level.sendParticles(ParticleTypes.LARGE_SMOKE,muzzle.x,muzzle.y,muzzle.z,8,.35,.3,.3,.04);
        }
        recoilSpeed=(recoilSpeed-.28*recoil)*.6;
        recoil+=recoilSpeed;
        hemSpeed=(hemSpeed+.15*(.12+speed*1.5+Math.sin(age*.12)*.045-hem))*.76;
        hem=Math.clamp(hem+hemSpeed,.03,1.05);
        brace+=((charging ? 1 : 0)-brace)*.26;
        guard+=((state.winding ? -.6 : state.ramming ? 1 : 0)-guard)*.33;
        Vec3 gaze=state.aim.subtract(root.add(0,7,0));
        head+=.33*(Math.clamp(wrap(bearing(gaze)-yaw),-.88,.88)-head);
        pitch+=.21*((open ? .63 : Math.clamp(Math.atan2(-gaze.y,gaze.horizontalDistance()),-.32,.45))-pitch);
        boolean contact=false;
        for (int i=0;i<2;i++) if (stride.landed(i) && age>0) {
            Vec3 foot=stride.leg(i).ankle().add(0,-.38,0);
            contact=true;
            level.sendParticles(ParticleTypes.POOF,foot.x,foot.y,foot.z,state.ramming?8:3,.45,.06,.36,.025);
            level.playSound(null,foot.x,foot.y,foot.z,SoundEvents.IRON_GOLEM_STEP,SoundSource.HOSTILE,
                    state.ramming?1.7f:.95f,.6f);
        }
        if (!forced && !contact && age%3!=0) return;
        double step=forward(yaw).dot(stride.leg(1).ankle().subtract(stride.leg(0).ankle()));
        double lift=stride.lift();
        Vec3 body=root.add(0,lift+Math.sin(age*.102)*.045,0);
        double chest=yaw+Math.clamp(step*.08,-.13,.13)*(1-brace);
        double lean=state.ramming ? .09 : open ? .075 : -.035*recoil;
        model.body.place(body,chest,lean);
        model.upperGuard.place(body.add(0,open?.65:0,0),chest,lean);
        model.lowerGuard.place(body.add(0,open?-.65:0,0),chest,lean);
        core=local(body,chest,0,4.35-1.6*Math.sin(lean),1.6+4.35*Math.sin(lean));
        model.helm.place(local(body,chest,0,6.12,6.12*Math.sin(lean)),yaw+head,pitch);
        model.cloak.place(local(body,chest,0,5.9,-1.05+5.9*Math.sin(lean)),chest,hem);

        for (int i=0;i<2;i++) {
            var leg=stride.leg(i);
            bone(model.thigh[i],leg.hip(),leg.knee(),yaw);
            bone(model.shin[i],leg.knee(),leg.ankle(),yaw);
            model.boot[i].place(leg.ankle(),leg.footYaw(),leg.footPitch());

            int side=2*i-1;
            double swing=side*Math.clamp(step*.29,-.5,.5)*(1-brace);
            double shoulderAngle=i==0 ? -.22-.59*guard+.45*shieldAngle : .27-.65*brace+.71*recoil;
            double elbowAngle=i==0 ? -1.32-.28*guard : -.95-.46*brace+.28*recoil;
            if (open) { shoulderAngle+=.3; elbowAngle+=.57; }
            shoulderAngle+=swing;
            elbowAngle+=swing*.52;
            double armYaw=chest-(i==0 ? -.095 : .14);
            Vec3 shoulder=local(body,chest,2.19*side,5.55,5.55*Math.sin(lean));
            Vec3 elbow=down(shoulder,armYaw,shoulderAngle,1.56);
            Vec3 fist=down(elbow,armYaw,elbowAngle,1.45);
            model.upperArm[i].place(shoulder,armYaw,shoulderAngle);
            model.gauntlet[i].place(elbow,armYaw,elbowAngle);
            if (i==0) {
                plate=local(fist,chest,.37-.78*shieldAngle,.25,.62+.6*shieldAngle);
                model.shield.place(plate,chest+shieldAngle,-.12*guard+.08*swing);
            } else {
                Vec3 toMark=state.aim.subtract(fist);
                double azimuth=chest+brace*Math.clamp(wrap(bearing(toMark)-chest),-.83,.83);
                double aim=Math.clamp(Math.atan2(-toMark.y,toMark.horizontalDistance()),-.44,.75);
                double tilt=(1-brace)*(.54+elbowAngle*.18+swing*.3)+brace*aim-.72*recoil+(open?.35:0);
                model.cannon.place(fist,azimuth,tilt);
                muzzle=local(fist,azimuth,0,-Math.sin(tilt)*2.55,Math.cos(tilt)*2.55);
            }
        }
        if (age>0 && charging && age%3==0)
            level.sendParticles(ParticleTypes.FLAME,muzzle.x,muzzle.y,muzzle.z,4,.075,.075,.075,.015);
    }
}
