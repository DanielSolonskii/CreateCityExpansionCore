package com.example.examplemod.sawmill;

import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.*;


record VineLink(int socket, BlockPos offset, Direction face, Vec3 contact, String block, int steps, Vec3 direction, int pattern) {
    static final int PATTERNS = 4;
    VineLink withPattern(int variant) {
        return new VineLink(socket,offset,face,contact,block,steps,direction,Math.floorMod(variant,PATTERNS));
    }
    private static final double LIFT=.035;
    static Vec3 normal(Direction face){return Vec3.atLowerCornerOf(face.getNormal());}
    static Direction side(int socket){return Direction.from3DDataValue(socket/4);}
    static Vec3 port(int index){
        Direction face=side(index);
        double u=(index%2==0?.25:.75)-.5, v=(index%4<2?.25:.75)-.5;
        var center=new Vec3(.5,.5,.5).add(normal(face).scale(.5));
        return center.add(switch(face.getAxis()){case X->new Vec3(0,v,u);case Y->new Vec3(u,0,v);case Z->new Vec3(u,v,0);});
    }
    static AABB fitting(int index){
        var center=port(index);
        var normal=normal(side(index));
        var outer=center.add(normal.scale(.11));
        var a=new AABB(center,outer);
        return a.inflate(normal.x==0?.081:.001,normal.y==0?.081:.001,normal.z==0?.081:.001);
    }
    static int nearest(Direction source,BlockPos delta,Direction target){
        Vec3 center=Vec3.atCenterOf(delta).add(normal(target).scale(.5));
        int first=source.get3DDataValue()*4, best=first;
        for(int i=first+1;i<first+4;i++)if(port(i).distanceToSqr(center)<port(best).distanceToSqr(center))best=i;
        return best;
    }
    static boolean surface(Level level,BlockPos pos,Direction face,Vec3 contact){
        var shape=level.getBlockState(pos).getCollisionShape(level,pos);
        Vec3 n=normal(face);
        var inside=contact.subtract(n.scale(.002));var outside=contact.add(n.scale(.002));
        return shape.toAabbs().stream().anyMatch(b->b.inflate(.0001).contains(inside)) &&
                shape.toAabbs().stream().noneMatch(b->b.deflate(.0001).contains(outside));
    }
    static VineLink propose(Level level,BlockPos source,Direction side,BlockHitResult hit){
        return propose(level,source,nearest(side,hit.getBlockPos().subtract(source),hit.getDirection()),hit,2,java.util.List.of());
    }

    static VineLink propose(Level level, BlockPos source, int preferred, BlockHitResult hit, int steps, java.util.Collection<VineLink> links) {
        int first = preferred / 4 * 4;
        var point = hit.getLocation().subtract(Vec3.atLowerCornerOf(source));
        var sockets = java.util.stream.IntStream.range(first,first+4).boxed()
                .sorted(java.util.Comparator.comparingDouble(i -> i==preferred ? -1 : port(i).distanceToSqr(point))).toList();
        for (int socket : sockets) {
            if (links.stream().anyMatch(v -> v.socket()==socket)) continue;
            var link = fromSocket(level,source,socket,hit,steps);
            if (link!=null) return link;
        }
        return null;
    }

    private static VineLink fromSocket(Level level, BlockPos source, int socket, BlockHitResult hit, int steps) {
        var target = hit.getBlockPos();
        var delta = target.subtract(source);
        var face = hit.getDirection();
        if (source.equals(target) || !level.hasChunkAt(target)) return null;
        var contact = hit.getLocation().subtract(Vec3.atLowerCornerOf(target));
        if (!surface(level,target,face,contact)) return null;
        Direction side = side(socket);
        var origin = port(socket).add(normal(side).scale(LIFT));
        var aim = Vec3.atLowerCornerOf(delta).add(contact).subtract(origin);
        // The ribbon and the clicked surface share a plane, including slabs and ceilings.
        double height = aim.dot(normal(face));
        if (height > .005 || height < -.12) return null;
        var tangent = aim.subtract(normal(face).scale(height)).normalize();
        if (tangent.lengthSqr() < .9) return null;
        var link = new VineLink(socket,delta,face,contact,
                BuiltInRegistries.BLOCK.getKey(level.getBlockState(target).getBlock()).toString(),steps,tangent,0);
        var end = origin.add(tangent.scale(steps * .5));
        var targetBox = new AABB(delta).inflate(.01 + Math.abs(height));
        if (!targetBox.contains(end) && targetBox.clip(origin,end).isEmpty()) return null;
        return link.clear(level,source) ? link : null;
    }

    static VineLink airborne(Level level, BlockPos source, int socket, Vec3 eye, Vec3 look, int steps) {
        var start = Vec3.atLowerCornerOf(source).add(port(socket));
        var facing = normal(side(socket));
        var rayPoint = eye.add(look.scale(Math.max(0,start.subtract(eye).dot(look))));
        var aim = rayPoint.subtract(start);
        aim = aim.subtract(facing.scale(Math.min(0,aim.dot(facing))));
        var dir = aim.lengthSqr() < .012 ? facing : aim.normalize();
        if (Math.abs(dir.y) > .97) dir = new Vec3(0,Math.signum(dir.y),0);
        var link = new VineLink(socket,BlockPos.ZERO,side(socket),Vec3.ZERO,"",steps,dir,0);
        return link.clear(level,source) ? link : null;
    }

    boolean airborne() { return block.isEmpty(); }
    Vec3 start() { return port(socket).add(normal(side(socket)).scale(LIFT)); }
    Vec3 across() {
        var axis = direction.cross(normal(face));
        if (axis.lengthSqr() < .001)
            axis = direction.cross(Math.abs(direction.y) < .9 ? new Vec3(0,1,0) : new Vec3(0,0,1));
        return axis.normalize();
    }
    private boolean clear(Level level, BlockPos source) {
        var origin = Vec3.atLowerCornerOf(source).add(start());
        var travel = direction.scale(.5 * steps);
        for (double lateral : new double[]{-.48,0,.48}) {
            // Stems emerge from a single nozzle and fan out across the strip.
            var tip = origin.add(travel).add(across().scale(lateral));
            if (level.clip(new ClipContext(origin,tip,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,
                    net.minecraft.world.phys.shapes.CollisionContext.empty())).getType()!=HitResult.Type.MISS) return false;
        }
        return true;
    }
    CompoundTag save(){
        var t=new CompoundTag();t.putInt("Pattern",pattern);t.putInt("Socket",socket);t.putLong("Delta",offset.asLong());t.putByte("Face",(byte)face.get3DDataValue());
        t.putDouble("X",contact.x);t.putDouble("Y",contact.y);t.putDouble("Z",contact.z);t.putString("Block",block);t.putInt("Steps",steps);t.putDouble("DX",direction.x);t.putDouble("DY",direction.y);t.putDouble("DZ",direction.z);return t;
    }
    static VineLink read(CompoundTag t){
        int socket = Math.clamp(t.getInt("Socket"),0,23);
        var offset = BlockPos.of(t.getLong("Delta"));
        var face = Direction.from3DDataValue(t.getByte("Face"));
        var contact = new Vec3(t.getDouble("X"),t.getDouble("Y"),t.getDouble("Z"));
        var oldSpan = Vec3.atLowerCornerOf(offset).add(contact).subtract(port(socket));
        boolean modern = t.contains("Steps");
        int steps = Math.clamp(modern ? t.getInt("Steps") : (int)Math.round(oldSpan.length()*2),1,3);
        var dir = modern ? new Vec3(t.getDouble("DX"),t.getDouble("DY"),t.getDouble("DZ")) : oldSpan;
        return new VineLink(socket,offset,face,contact,t.getString("Block"),steps,
                dir.lengthSqr() > .0001 ? dir.normalize() : normal(side(socket)), Math.floorMod(t.getInt("Pattern"),PATTERNS));
    }
}
