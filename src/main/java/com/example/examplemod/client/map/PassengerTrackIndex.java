package com.example.examplemod.client.map;

import com.example.examplemod.passenger.PassengerRailMap.Segment;
import java.util.*;
import java.util.function.Consumer;

/** Consecutive samples usually belong to the same section of track. Cull whole groups before projecting. */
final class PassengerTrackIndex {
    private record Bounds(int from,int to,double minX,double minZ,double maxX,double maxZ) {}
    private final List<Segment> segments;
    private final List<Bounds> groups=new ArrayList<>();

    private record Axis(boolean alongX,long slope,long intercept) {}
    private record Change(UUID line,int delta) {}
    private final Map<Segment,Double> offsets=new HashMap<>();
    private double widest;

    // Sweep each straight chord separately. Stops on a shared edge may split it at different points.
    private List<Segment> lanes(List<Segment> input) {
        var axes=new LinkedHashMap<Axis,TreeMap<Double,List<Change>>>();
        var colors=new HashMap<UUID,Integer>();
        for (var s:input) {
            double dx=s.toX()-s.x(), dz=s.toZ()-s.z();
            if (dx==0 && dz==0) continue;
            boolean alongX=Math.abs(dx)>=Math.abs(dz);
            double a=alongX?s.x():s.z(), b=alongX?s.toX():s.toZ();
            long slope=Math.round((alongX?dz/dx:dx/dz)*1e9);
            long intercept=Math.round(((alongX?s.z():s.x())-a*slope/1e9)*1e5);
            var events=axes.computeIfAbsent(new Axis(alongX,slope,intercept),k->new TreeMap<>());
            events.computeIfAbsent(Math.min(a,b),k->new ArrayList<>()).add(new Change(s.line(),1));
            events.computeIfAbsent(Math.max(a,b),k->new ArrayList<>()).add(new Change(s.line(),-1));
            colors.put(s.line(),s.color());
        }
        var result=new ArrayList<Segment>();
        axes.forEach((axis,events)->{
            var active=new TreeMap<UUID,Integer>();
            double previous=events.firstKey();
            for (var event:events.entrySet()) {
                double end=event.getKey();
                double fromOther=axis.intercept/1e5+previous*axis.slope/1e9;
                double toOther=axis.intercept/1e5+end*axis.slope/1e9;
                int lane=0;
                var painted=new HashSet<Integer>();
                for (UUID line:active.keySet()) {
                    int color=colors.get(line);
                    // Existing saves can assign the very same dye to adjoining services.
                    // Give subsequent stripes a contrasting shade on this interval.
                    while (!painted.add(color)) color=(color+0x79859b)&0xffffff;
                    var part=axis.alongX ? new Segment(line,color,previous,fromOther,end,toOther)
                            : new Segment(line,color,fromOther,previous,toOther,end);
                    double shift=3*(lane++-(active.size()-1)*.5);
                    if (shift!=0) offsets.put(part,shift);
                    widest=Math.max(widest,Math.abs(shift));
                    result.add(part);
                }
                for (var change:event.getValue())
                    if (active.merge(change.line,change.delta,Integer::sum)==0) active.remove(change.line);
                previous=end;
            }
        });
        return result;
    }

    double offset(Segment s) { return offsets.getOrDefault(s,0d); }
    int margin() { return (int)Math.ceil(widest)+4; }

    PassengerTrackIndex(List<Segment> input) {
        this.segments=lanes(input);
        for(int from=0;from<segments.size();from+=32) {
            int to=Math.min(segments.size(),from+32);
            double minX=Double.POSITIVE_INFINITY,minZ=minX,maxX=Double.NEGATIVE_INFINITY,maxZ=maxX;
            for(int i=from;i<to;i++) {
                var s=segments.get(i);
                minX=Math.min(minX,Math.min(s.x(),s.toX())); maxX=Math.max(maxX,Math.max(s.x(),s.toX()));
                minZ=Math.min(minZ,Math.min(s.z(),s.toZ())); maxZ=Math.max(maxZ,Math.max(s.z(),s.toZ()));
            }
            groups.add(new Bounds(from,to,minX,minZ,maxX,maxZ));
        }
    }
    void visit(double left,double top,double right,double bottom,Consumer<Segment> accept) {
        for(var group:groups) {
            if(group.maxX<left || group.minX>right || group.maxZ<top || group.minZ>bottom)continue;
            for(int i=group.from;i<group.to;i++) {
                var s=segments.get(i);
                if(Math.max(s.x(),s.toX())>=left && Math.min(s.x(),s.toX())<=right
                        && Math.max(s.z(),s.toZ())>=top && Math.min(s.z(),s.toZ())<=bottom) accept.accept(s);
            }
        }
    }
    /** At coincident tracks a second click cycles the lines whose strokes are within one pixel of the nearest. */
    UUID pick(double x,double z,double unitsPerPixel,UUID previous) {
        double radius=4*unitsPerPixel;
        var distances=new HashMap<UUID,Double>();
        double reach=margin()*unitsPerPixel;
        visit(x-reach,z-reach,x+reach,z+reach,s->{
            double dx=s.toX()-s.x(),dz=s.toZ()-s.z(),length=dx*dx+dz*dz;
            double t=length==0?0:Math.clamp(((x-s.x())*dx+(z-s.z())*dz)/length,0,1);
            double distance=Math.hypot(x-s.x()-t*dx,z-s.z()-t*dz);
            if(distance>radius && length>0) {
                double shift=offset(s)*unitsPerPixel/Math.sqrt(length);
                double px=x+dz*shift, pz=z-dx*shift;
                distance=Math.hypot(px-s.x()-t*dx,pz-s.z()-t*dz);
            }
            if(distance<=radius) distances.merge(s.line(),distance,Math::min);
        });
        if(distances.isEmpty())return null;
        var ordered=new ArrayList<>(distances.keySet());
        ordered.sort(Comparator.<UUID>comparingDouble(distances::get).thenComparing(Comparator.naturalOrder()));
        double cutoff=distances.get(ordered.getFirst())+unitsPerPixel;
        ordered.removeIf(line->distances.get(line)>cutoff);
        int index=previous==null?-1:ordered.indexOf(previous);
        return ordered.get((index+1)%ordered.size());
    }
}
