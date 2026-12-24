package com.example.examplemod.cargo.center;

import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.track.BezierConnection;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Headless calls to native Create movement; deliberately does not claim a NeoForge/mixin runtime launch. */
public final class RailJourneyCheck {
    private static int checks;
    private static void require(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private static TrackNode node(TrackGraph graph,double x){var n=new TrackNode(new TrackNodeLocation(x,0,0).in(Level.OVERWORLD),0,new Vec3(0,1,0));graph.addNode(n);return n;}
    private static TrackNode bend(TrackGraph graph,double x,double z){var n=new TrackNode(new TrackNodeLocation(x,0,z).in(Level.OVERWORLD),0,new Vec3(0,1,0));graph.addNode(n);return n;}
    private static TrackEdge edge(TrackGraph graph,TrackNode a,TrackNode b){var e=new TrackEdge(a,b,null,null);graph.putConnection(a,b,e);graph.putConnection(b,a,new TrackEdge(b,a,null,null));return e;}
    private static GlobalStation station(TrackNode a,TrackNode b,double at){var s=new GlobalStation();s.id=UUID.randomUUID();s.name="Station "+s.id;s.setLocation(Couple.create(a.getLocation(),b.getLocation()),at);return s;}
    public static void main(String[] args){
        if(net.neoforged.fml.loading.LoadingModList.get()==null)net.neoforged.fml.loading.LoadingModList.of(List.of(),List.of(),List.of(),List.of(),Map.of());
        net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();
        var graph=new TrackGraph();var a=node(graph,0);var b=node(graph,10);var c=node(graph,20);var d=node(graph,30);var e=node(graph,40);var f=node(graph,50);var ab=edge(graph,a,b);var bc=edge(graph,b,c);var cd=edge(graph,c,d);edge(graph,d,e);edge(graph,e,f);
        var front=new TravellingPoint(c,d,cd,5,false);var rear=new TravellingPoint(b,c,bc,5,false);var pose=RailRoutes.pose(List.of(front,rear));var left=station(b,a,5);var right=station(e,f,5);var payer=OwnerRef.player(UUID.randomUUID());var roadOwner=OwnerRef.player(UUID.randomUUID());
        var book=new RailTollBook(new CargoCommerceBook.Accounts(){public long balance(OwnerRef o){return 0;}public boolean debit(OwnerRef o,long n){return n==0;}public boolean canCredit(OwnerRef o,long n){return true;}public void credit(OwnerRef o,long n){}public long maximum(){return Long.MAX_VALUE;}public void dirty(){}});
        var slope=new TrackGraph();
        var sa=node(slope,0);var sb=node(slope,10);var sd=node(slope,30);
        var raised=new TrackNodeLocation(20,0,0).in(Level.OVERWORLD);
        raised.yOffsetPixels=3;
        var sc=new TrackNode(raised,0,new Vec3(0,1,0));slope.addNode(sc);
        var sab=edge(slope,sa,sb);edge(slope,sb,sc);edge(slope,sc,sd);
        var slopePose=RailRoutes.pose(List.of(new TravellingPoint(sa,sb,sab,5,false),new TravellingPoint(sa,sb,sab,3,false)));
        var destination=station(sc,sd,5);
        var uphill=RailRoutes.journeyGraph(slope,slopePose,destination,null,true,true,book,payer,"FASTEST",0,new int[]{10000}).orElseThrow();
        require(uphill.path().distance()>20 && uphill.path().distance()<20.01,"quote crosses the raised track node");
        require(RailRoutes.journeyGraph(slope,uphill.arrival(),station(sb,sa,5),null,true,true,book,payer,"FASTEST",0,new int[]{10000}).orElseThrow().path().backwards(),"reverse return crosses the same raised node");
        boolean changed=false;
        try{RailRoutes.nativeInstructions(new TrackGraph(),uphill.path(),destination);}
        catch(IllegalArgumentException expected){changed="fleet_route_changed".equals(expected.getMessage());}
        require(changed,"a missing track is reported as a route change");
        for(int pixels=0;pixels<=6;pixels++){
            var location=new TrackNodeLocation(316.5,-4,2711).in(Level.OVERWORLD);
            location.yOffsetPixels=pixels;
            var exact=new TrackNode(location,0,new Vec3(0,1,0));slope.addNode(exact);
            require(RailRoutes.Node.load(RailRoutes.Node.of(exact).save()).resolve(slope)==exact,"round trip at negative Y, offset "+pixels);
        }
        var curves=new TrackGraph();
        var start=node(curves,0);var previous=node(curves,10);var first=edge(curves,start,previous);
        var east=new Vec3(1,0,0);var up=new Vec3(0,1,0);
        for(int i=1;i<=24;i++){
            var next=bend(curves,8+i*12,(i%2)*5);
            var p=previous.getLocation().getLocation();var q=next.getLocation().getLocation();
            var curve=new BezierConnection(Couple.create(BlockPos.containing(p).west(),BlockPos.containing(q)),
                    Couple.create(p,q),Couple.create(east,east.scale(-1)),Couple.create(up,up),true,false,null);
            curves.putConnection(previous,next,new TrackEdge(previous,next,curve,null));
            curves.putConnection(next,previous,new TrackEdge(next,previous,curve.secondary(),null));
            previous=bend(curves,10+i*12,(i%2)*5);
            edge(curves,next,previous);
        }
        var end=node(curves,314);edge(curves,previous,end);
        var curvePose=RailRoutes.pose(List.of(new TravellingPoint(start,first.node2,first,6.5,false),new TravellingPoint(start,first.node2,first,4.5,false)));
        var run=RailRoutes.journeyGraph(curves,curvePose,station(previous,end,4.5),null,true,false,book,payer,"FASTEST",1,new int[]{10000}).orElseThrow();
        require(Math.abs(run.arrival().front().position-4.5)<1e-6,"native curve stepping ends exactly at the station");
        require(Math.abs(run.path().distance()-run.meter().distance())<.001,"curve correction retains full metered distance");
        // A descending quarter turn from the actual siding approach. Create calculates
        // slightly different lengths for the two directed edges on this curve.
        var line=new TrackGraph();
        var entry=new TrackNode(new TrackNodeLocation(-325.5,67,4390).in(Level.OVERWORLD),1,up);
        var exit=new TrackNode(new TrackNodeLocation(-318,66,4397.5).in(Level.OVERWORLD),2,up);
        var depot=new TrackNode(new TrackNodeLocation(-325.5,67,4374).in(Level.OVERWORLD),3,up);
        var dock=new TrackNode(new TrackNodeLocation(-302,66,4397.5).in(Level.OVERWORLD),4,up);
        for(var node:List.of(entry,exit,depot,dock))line.addNode(node);
        var turn=new BezierConnection(Couple.create(new BlockPos(-326,67,4389),new BlockPos(-318,66,4397)),
                Couple.create(entry.getLocation().getLocation(),exit.getLocation().getLocation()),
                Couple.create(new Vec3(0,0,1),east.scale(-1)),Couple.create(up,up),true,false,null);
        line.putConnection(entry,exit,new TrackEdge(entry,exit,turn,null));
        line.putConnection(exit,entry,new TrackEdge(exit,entry,turn.secondary(),null));
        var parked=edge(line,entry,depot);edge(line,exit,dock);
        var siding=station(entry,depot,12);
        var customs=station(exit,dock,7);
        var terminal=station(entry,depot,5);
        var trainPose=RailRoutes.pose(List.of(new TravellingPoint(entry,depot,parked,12,false),
                new TravellingPoint(entry,depot,parked,10,false)));
        int[] work={100000};
        for(var stop:List.of(customs,terminal,siding)){
            var leg=RailRoutes.journeyGraph(line,trainPose,stop,null,true,true,book,payer,"CHEAPEST",1,work).orElseThrow();
            var path=RailRoutes.Path.load(leg.path().save());
            var meter=RailRoutes.Path.load(leg.meter().save());
            require(path.backwards()==(stop==customs),"station approach selects the correct conductor");
            require(RailRoutes.validOnGraph(line,path),"navigation survives saved graph validation");
            require(RailRoutes.validOnGraph(line,meter),"fixed meter passes exact dispatch validation on curved track");
            require(!RailRoutes.validOnGraph(new TrackGraph(),meter),"missing track still blocks dispatch");
            RailRoutes.nativeInstructions(line,path,stop);
            var order=UUID.randomUUID();
            var plan=new CompoundTag();var phases=new CompoundTag();var phase=new CompoundTag();
            phase.put("Path",path.save());phase.put("MeterPath",meter.save());
            phases.put("APPROACH",phase);plan.put("Phases",phases);
            book.reserveTrip(order,payer,0,plan);
            book.anchorHead(order,"APPROACH",path);
            int index=0;
            for(var segment:path.segments()){
                var na=segment.a().resolve(line);var nb=segment.b().resolve(line);
                var direct=line.getConnectionsFrom(na).get(nb);
                var physical=path.backwards()?line.getConnectionsFrom(nb).get(na):direct;
                double from=path.backwards()?physical.getLength()*(1-segment.from()/direct.getLength()):segment.from();
                double to=path.backwards()?physical.getLength()*(1-segment.to()/direct.getLength()):segment.to();
                double mid=(from+to)/2;
                var part=RailRoutes.movementSegment(line,physical,from,mid);
                var rest=RailRoutes.movementSegment(line,physical,mid,to);
                require(part.a().equals(segment.a()) && rest.b().equals(segment.b()),"live wheel reports the quoted direction");
                require(book.headTravel(order,"APPROACH",index,part.span()),"first half of movement is recorded");
                require(!book.phaseComplete(order,"APPROACH"),"partial movement cannot settle a leg");
                require(book.headTravel(order,"APPROACH",index++,rest.span()),"remaining wheel movement completes the segment");
            }
            require(book.phaseComplete(order,"APPROACH"),"all segments prove station arrival for settlement");
            trainPose=leg.arrival();
        }
        require(Math.abs(trainPose.front().position-12)<1e-6,"the train returns to its original siding");
        book.register(UUID.randomUUID(),roadOwner,"Under fixed front meter",1000,List.of(RailGeometry.span(graph,cd,0,5)));
        require(RailRoutes.journeyGraph(graph,pose,left,null,true,false,book,payer,"FASTEST",0,new int[]{10000}).isEmpty(),"single-ended forward-only train cannot quote a backwards-only station leg");
        var reverse=RailRoutes.journeyGraph(graph,pose,left,null,true,true,book,payer,"FASTEST",0,new int[]{10000}).orElseThrow();
        require(reverse.path().backwards()&&Math.abs(reverse.path().distance()-10)<.001,"double-ended conductor permits actual reverse movement from rear head");
        require(Math.abs(reverse.arrival().front().getPosition(graph).x-15)<.001&&Math.abs(reverse.arrival().rear().getPosition(graph).x-5)<.001,"virtual train body retains its physical front/rear positions after reverse arrival");
        require(book.estimate(reverse.path().spans(),payer)==0&&book.estimate(reverse.meter().spans(),payer)==5,"reverse charge follows constant first-leading meter, not relocated rear navigation head");
        require(RailRoutes.journeyGraph(graph,pose,left,null,true,true,book,payer,"NO_TOLLS",0,new int[]{10000}).isEmpty(),"no-tolls mode also rejects paid reverse body prefix outside the navigation head path");
        require(Math.abs(reverse.meter().distance()-reverse.path().distance())<.001,"one reference point meters reverse distance exactly once");
        var forward=RailRoutes.journeyGraph(graph,reverse.arrival(),right,null,true,true,book,payer,"FASTEST",0,new int[]{10000}).orElseThrow();
        require(!forward.path().backwards()&&Math.abs(forward.path().distance()-30)<.001,"next leg starts from actual prior orientation and full train body offset");
        require(Math.abs(forward.arrival().front().getPosition(graph).x-45)<.001&&Math.abs(forward.arrival().rear().getPosition(graph).x-35)<.001,"chained delivery/return keeps correct train length");
        require(front.position==5&&front.node1==c&&rear.position==5&&rear.node1==b,"quote simulation never moves real source travelling points");
        require(book.debts().isEmpty()&&book.save().getList("Receipts",11).isEmpty(),"native quote scouts create no travel debts or movement receipts");
        boolean bounded=false;try{RailRoutes.journeyGraph(graph,pose,left,null,true,true,book,payer,"FASTEST",0,new int[]{1});}catch(IllegalArgumentException expected){bounded=expected.getMessage().equals("fleet_route_too_complex");}require(bounded,"path/body simulation is bounded before accepting payment");
        var fork=new TrackGraph();var fa=node(fork,0);var fb=node(fork,10);var fc=node(fork,20);var fd=node(fork,30);var fe=node(fork,40);var bypass=bend(fork,20,2);var fab=edge(fork,fa,fb);var tollEdge=edge(fork,fb,fc);edge(fork,fc,fd);edge(fork,fd,fe);edge(fork,fb,bypass);edge(fork,bypass,fd);book.register(UUID.randomUUID(),roadOwner,"Avoided branch",1000,List.of(RailGeometry.span(fork,tollEdge,0,tollEdge.getLength())));var forkPose=RailRoutes.pose(List.of(new TravellingPoint(fa,fb,fab,2,false),new TravellingPoint(fa,fb,fab,0,false)));var bypassTrip=RailRoutes.journeyGraph(fork,forkPose,station(fd,fe,5),null,true,false,book,payer,"CHEAPEST",0,new int[]{10000}).orElseThrow();require(bypassTrip.path().segments().stream().anyMatch(segment->segment.a().equals(RailRoutes.Node.of(bypass))||segment.b().equals(RailRoutes.Node.of(bypass))),"virtual leading point consumes selected native bypass switch");require(book.estimate(bypassTrip.meter().spans(),payer)==0&&Math.abs(bypassTrip.arrival().rear().getPosition(fork).x-33)<.01,"native following point keeps body on same free branch through the fork");
        System.out.println("PASS: "+checks+" native forward/reverse itinerary, fixed meter and quote isolation checks");
    }
}
