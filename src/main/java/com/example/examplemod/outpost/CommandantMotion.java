package com.example.examplemod.outpost;

import net.minecraft.world.phys.Vec3;

/** Footprint in the fort's walkable court. Body yaw follows the Minecraft convention. */
final class CommandantMotion {
    private final Vec3 center;
    private Vec3 velocity = Vec3.ZERO, start, end;
    private int flank = -1;
    private double turn;
    Vec3 feet, aim;
    double yaw;
    boolean winding, ramming;

    CommandantMotion(Vec3 center) {
        this.center=center.add(0,1,0);
        feet=this.center.add(0,0,-6);
        aim=this.center.add(0,1.5,9);
    }

    static Vec3 forward(double a) { return new Vec3(-Math.sin(a),0,Math.cos(a)); }
    static Vec3 right(double a) { return new Vec3(Math.cos(a),0,Math.sin(a)); }
    static double bearing(Vec3 v) { return Math.atan2(-v.x,v.z); }
    static double wrap(double angle) { return Math.atan2(Math.sin(angle),Math.cos(angle)); }
    Vec3 chargeEnd() { return end; }

    private Vec3 bound(Vec3 point) {
        // Leave room for both boots, the four reflector pedestals, parapets and gate.
        double z=Math.clamp(point.z-center.z,-10,9.5);
        double width=6.05+Math.clamp(-z-3,0,4);
        return center.add(Math.clamp(point.x-center.x,-width,width),0,z);
    }

    private void walk(Vec3 goal,double speed) {
        Vec3 delta=bound(goal).subtract(feet);
        var desired=delta.normalize().scale(Math.min(speed,delta.length()*.22));
        velocity=velocity.lerp(desired,.32);
        feet=bound(feet.add(velocity));
    }

    void advance(Vec3 focus,int stage,int shot,boolean rush,int timer,Vec3 locked) {
        if (stage==1 && shot==0 && start!=null) {
            flank=-flank;
            start=null;
        }
        aim=timer>60 && locked!=null ? locked : focus;
        Vec3 target=new Vec3(aim.x,center.y,aim.z);
        winding=rush && stage>=50 && stage<=60;
        ramming=rush && stage>60 && stage<=90;
        if (winding && stage==50) {
            start=feet;
            Vec3 v=target.subtract(feet);
            end=bound(feet.add((v.length()<.05 ? forward(yaw) : v.normalize()).scale(14)));
            velocity=Vec3.ZERO;
        }
        if (ramming) {
            double u=(stage-60)/30.0;
            feet=start.lerp(end,u-Math.sin(u*2*Math.PI)*.17/(2*Math.PI));
        } else if (!winding && timer<=0 && (!rush || stage<50)) {
            // Advance from the rear and change the leading flank each time the armour closes.
            walk(center.add(flank*5.7,0,stage<24 ? -7.8 : -5.6),.165);
        } else if (timer>0 && timer<55) {
            // Pursue a distant target, circle at medium range and back out of melee before firing.
            Vec3 radial=feet.subtract(target);
            if (radial.length()<.3) radial=forward(yaw).reverse();
            double a=bearing(radial)+(shot==1 ? -flank : flank)*.66;
            walk(target.add(forward(a).scale(9.4)),.19);
        } else velocity=Vec3.ZERO;

        Vec3 delta=(winding || ramming ? end : target).subtract(feet);
        if (delta.horizontalDistanceSqr()>.04) {
            double error=wrap(bearing(delta)-yaw);
            turn=Math.clamp(.56*turn+.18*error,-.122,.122);
            yaw+=turn;
        }
    }

    void stop() {
        winding=ramming=false;
        velocity=Vec3.ZERO;
        turn=0;
    }
}
