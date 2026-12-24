package com.example.examplemod.city;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** Server memory for one objective. Neither raw sightings nor player identities are persisted. */
final class WarRecon {
    private static final long SAMPLE=500;
    private static final long LIFE=WarIntel.LIFE*1000L;
    private final Map<UUID,Picture> sides=new HashMap<>();
    private final Map<BlockPos,UUID> walls=new LinkedHashMap<>();
    private long next;
    private record Spot(int sector,long time){}
    private record Track(Vec3 feet,long time){}
    private static final class Picture {
        final Map<UUID,Track> tracks=new HashMap<>();
        Spot group,gun,wall;
        int band,heading=-1;
    }
    void clear(){sides.clear();walls.clear();next=0;}
    void built(BlockPos pos,UUID side){
        if(walls.size()>=256)walls.remove(walls.keySet().iterator().next());
        walls.put(pos.immutable(),side);
    }
    // Nine sectors within the objective. Outside, report only a whole adjacent cell.
    static int sector(CityPlot point,BlockPos pos){
        var at=CityPlot.at(point.dimension(),pos);
        if(!at.equals(point)){
            int dx=at.plotX()-point.plotX(),dz=at.plotZ()-point.plotZ();
            return Math.abs(dx)<=1 && Math.abs(dz)<=1?13+dx+dz*3:-1;
        }
        int col=(pos.getX()-point.minX())*3/CityPlot.PLOT_SIZE;
        int row=(pos.getZ()-point.minZ())*3/CityPlot.PLOT_SIZE;
        return col+row*3;
    }
    static int direction(Vec3 before,Vec3 after){
        double dx=after.x-before.x,dz=after.z-before.z;
        if(dx*dx+dz*dz<.64 || dx*dx+dz*dz>144)return -1;
        return Math.floorMod((int)Math.round(Math.atan2(dx,-dz)*4/Math.PI),8);
    }
    static boolean visible(Vec3 from,Vec3 look,Vec3 to,boolean glass,boolean sneaking,boolean invisible){
        if(invisible || sneaking && !glass)return false;
        Vec3 delta=to.subtract(from);
        int range=glass?(from.y-to.y>=8?128:96):14;
        return delta.lengthSqr()<=range*range && look.dot(delta.normalize())>=(glass?.9986:.5);
    }
    private static boolean loaded(ServerPlayer eye,Vec3 to){
        var a=eye.blockPosition();var b=BlockPos.containing(to);
        return eye.serverLevel().hasChunksAt(new BlockPos(Math.min(a.getX(),b.getX()),Math.min(a.getY(),b.getY()),Math.min(a.getZ(),b.getZ())),
                new BlockPos(Math.max(a.getX(),b.getX()),Math.max(a.getY(),b.getY()),Math.max(a.getZ(),b.getZ())));
    }
    private static boolean clearRay(ServerPlayer eye,Vec3 to){
        var level=eye.serverLevel();
        var from=eye.getEyePosition();
        if(!loaded(eye,to))return false;
        return level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,eye))
                .getType()==HitResult.Type.MISS;
    }
    static boolean gun(String path) {
        return switch(path){
            case "cannon_mount","fixed_cannon_mount","cannon_carriage","pitch_contraption",
                    "pitch_oriented_contraption","cannon_contraption" -> true;
            default -> false;
        };
    }
    private void survey(Picture p,UUID side,ServerPlayer eye,CityPlot point,long now) {
        var world=eye.serverLevel();
        Vec3 start=eye.getEyePosition(),look=eye.getLookAngle();
        // Clip only within already loaded chunks. A scope cannot load terrain for the observer.
        int max=128;
        while(max>0 && !loaded(eye,start.add(look.scale(max))))max-=8;
        if(max==0)return;
        var end=start.add(look.scale(max));
        var hit=world.clip(new ClipContext(start,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,eye));
        if(hit.getType()==HitResult.Type.BLOCK) {
            end=hit.getLocation();
            var pos=hit.getBlockPos();
            int s=sector(point,pos);
            if(s>=0 && visible(start,look,end,true,false,false)){
                var state=world.getBlockState(pos);
                var id=BuiltInRegistries.BLOCK.getKey(state.getBlock());
                if(id.getNamespace().equals("createbigcannons") && gun(id.getPath()))p.gun=new Spot(s,now);
                if(state.is(BlockTags.WALLS) && walls.containsKey(pos) && !side.equals(walls.get(pos)))
                    p.wall=new Spot(s,now);
            }
        }
        for(var e:world.getEntities(eye,new AABB(start,end).inflate(1),e->!e.isInvisible())){
            var id=BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
            if(!id.getNamespace().equals("createbigcannons") || !gun(id.getPath()))continue;
            var touch=e.getBoundingBox().clip(start,end);
            if(touch.isEmpty() || !visible(start,look,touch.get(),true,false,false))continue;
            int s=sector(point,BlockPos.containing(touch.get()));
            if(s>=0){p.gun=new Spot(s,now);break;}
        }
    }
    boolean due(long now){
        if(now<next && next-now<=SAMPLE)return false;
        next=now+SAMPLE;
        return true;
    }
    void observe(UUID side,CityPlot point,List<ServerPlayer> scouts,List<ServerPlayer> enemies,long now){
        if(scouts.isEmpty())return;
        var p=sides.computeIfAbsent(side,id->new Picture());
        var seen=new LinkedHashMap<UUID,Vec3>();
        for(var eye:scouts){
            boolean glass=eye.isScoping() && eye.getTicksUsingItem()>=20;
            if(glass)survey(p,side,eye,point,now);
            for(var foe:enemies) {
                if(seen.containsKey(foe.getUUID()) || foe.serverLevel()!=eye.serverLevel())continue;
                Vec3 to=foe.getEyePosition();
                if(visible(eye.getEyePosition(),eye.getLookAngle(),to,glass,foe.isShiftKeyDown(),foe.isInvisible())
                        && clearRay(eye,to))seen.put(foe.getUUID(),foe.position());
            }
        }
        sample(side,point,seen,now);
    }
    /** Union all friendly lines of sight before estimating numbers. Never extrapolate through cover. */
    void sample(UUID side,CityPlot point,Map<UUID,Vec3> seen,long now){
        var p=sides.computeIfAbsent(side,id->new Picture());
        p.tracks.entrySet().removeIf(e->now-e.getValue().time()>1500 || !seen.containsKey(e.getKey()));
        var sectors=new int[18];
        var directions=new int[18][8];
        int count=0;
        for(var item:seen.entrySet()){
            int s=sector(point,BlockPos.containing(item.getValue()));
            if(s<0)continue;
            ++count;sectors[s]++;
            var old=p.tracks.get(item.getKey());
            int d=old==null?-1:direction(old.feet(),item.getValue());
            if(d>=0)directions[s][d]++;
            p.tracks.put(item.getKey(),new Track(item.getValue(),now));
        }
        if(count==0)return;
        int best=0;
        for(int i=1;i<sectors.length;i++)if(sectors[i]>sectors[best])best=i;
        p.heading=-1;
        for(int i=0;i<8;i++)if(directions[best][i]*2>sectors[best])p.heading=i;
        p.group=new Spot(best,now);
        p.band=count==1?1:count<=3?2:3;
    }
    private static int age(Spot s,long now){
        return s==null || s.time()>now || now-s.time()>=LIFE?WarIntel.LIFE:(int)((now-s.time())/1000);
    }
    WarIntel report(UUID side,long now) {
        var p=sides.get(side);
        if(p==null)return WarIntel.NONE;
        int age=age(p.group,now),gun=age(p.gun,now),wall=age(p.wall,now);
        if(Math.min(age,Math.min(wall,gun))>=WarIntel.LIFE)return WarIntel.NONE;
        boolean active=age<WarIntel.LIFE;
        return new WarIntel(active?p.band:0,active?p.group.sector():-1,active?p.heading:-1,age,
                gun<WarIntel.LIFE?p.gun.sector():-1,gun,wall<WarIntel.LIFE?p.wall.sector():-1,wall);
    }
}
