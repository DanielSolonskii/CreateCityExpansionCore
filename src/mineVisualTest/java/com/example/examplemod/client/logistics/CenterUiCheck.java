package com.example.examplemod.client.logistics;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;

/** Pure presentation tests; no claim of Minecraft rendering or Create runtime acceptance. */
public final class CenterUiCheck {
    private static int checks;
    private static void require(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    public static void run() {
        trainMarkers();
        var paper=new LogisticsMapOverlay.View(10,20,233,127);
        var corner=new LogisticsMapOverlay.View(230,140,22,23).clippedTo(paper);
        require(corner.contains(242.75,146.75),"the visible fraction of a clipped marker remains clickable");
        require(!corner.contains(243,146) && !corner.contains(242,147),"a marker cannot intercept clicks outside the paper");
        var outside=new LogisticsMapOverlay.View(250,150,22,23).clippedTo(paper);
        require(!outside.contains(250,150),"a fully clipped marker has no hit area");
        EquipmentWizardCheck.run();
        LogisticsTutorialCheck.run();
        LogisticsActivationCheck.run();
        responsiveWorkspace();
        for (String status : new String[]{"MISSING", "BLOCKED", "UNLOADED", "FAILED", "WAITING_POINT", "WAITING_ROUTE", "WAITING_TRAIN"})
            require(CenterPresentation.problem(status), "waiting and broken objects remain visible in problem filter");
        for (String status : new String[]{"COMPLETED", "CANCELLED", "AVAILABLE", "IN_TRANSIT"})
            require(!CenterPresentation.problem(status), "normal terminal states are not faults");
        require(!CenterPresentation.timedOut(1000, 12_999), "wait full response deadline");
        require(CenterPresentation.timedOut(1000, 13_000), "timeout becomes explicit");
        require(CenterPresentation.validNumber("Tariff", "0"), "free transport tariff is allowed");
        require(CenterPresentation.validNumber("Quantity", "1"), "positive quantity accepted");
        for (String value : new String[]{"", "0", "-1", "1.5", "9223372036854775808", "1e3"})
            require(!CenterPresentation.validNumber("Quantity", value), "invalid quantity rejected before sending");
        require(CenterPresentation.scrollLimit(50, 100) == 0 && CenterPresentation.scrollLimit(150, 100) == 50, "scroll never leaves empty overscroll");
        require(CenterPresentation.ease(-1, 160) == 0 && CenterPresentation.ease(160, 160) == 1, "motion bounded at endpoints");
        require(CenterPresentation.ease(80, 160) > 0 && CenterPresentation.ease(80, 160) < 1, "motion has intermediate frames");
        require(LogisticsMapOverlay.kindIcon("shipment")==7&&LogisticsMapOverlay.kindIcon("train")==2,"map parcels and trains have stable semantic icons");
        require(LogisticsMapOverlay.kindIcon("point")!=LogisticsMapOverlay.kindIcon("warehouse"),"terminal and warehouse markers remain visually distinct");
        System.out.println("PASS: " + checks + " logistics UI policy checks");
    }
    public static void main(String[] args) { run(); }

    private static void trainMarkers() {
        var dimension = ResourceLocation.parse("minecraft:overworld");
        var location = new CompoundTag();
        location.putString("Dimension",dimension.toString());
        var train = new CompoundTag();
        UUID id = UUID.randomUUID();
        train.putUUID("Id",id);
        train.putString("Kind","train");
        train.put("Location",location);
        train.putBoolean("CanOpen",false);
        var station = train.copy();
        station.putUUID("Id",UUID.randomUUID());
        station.putString("Kind","station");
        var markers = new ListTag();
        markers.add(train);
        markers.add(station);
        var snapshot = new CompoundTag();
        snapshot.put("Markers",markers);
        for (boolean full : new boolean[]{false,true,false}) {
            var index = LogisticsMapOverlay.indexMarkers(snapshot,dimension,full);
            require(index.get(id)==train,"train selectable before search, in search, and after reopening");
            require(index.containsKey(station.getUUID("Id"))==full,"short snapshot keeps non-train markers private");
            require(!LogisticsMapOverlay.canOpenMarker(index.get(id)),"public position alone cannot open a private train");
        }
        require(LogisticsMapOverlay.indexMarkers(snapshot,ResourceLocation.parse("minecraft:the_nether"),false).isEmpty(),
                "another dimension cannot keep an old train selection");
        train.putBoolean("CanOpen",true);
        require(LogisticsMapOverlay.canOpenMarker(LogisticsMapOverlay.indexMarkers(snapshot,dimension,false).get(id)),
                "owner can open the same train ID from the short feed");
        train.remove("CanOpen");
        require(LogisticsMapOverlay.canOpenMarker(train),"older access-filtered train snapshots remain usable");
        require(!LogisticsMapOverlay.canOpenMarker(station),"a station still requires an associated cargo point");
    }

    private static void responsiveWorkspace() {
        for (int width : new int[]{320, 426, 500, 580, 640, 854, 1280}) {
            for (int height : new int[]{180, 240, 260, 360, 480, 720}) {
                var layout = CenterLayout.of(width,height);
                var buttons=java.util.List.of(layout.previous(),layout.next(),layout.more(),layout.actions());
                for(var a:buttons){
                    require(a.x()>=0&&a.y()>=0&&a.right()<=width&&a.bottom()<=height,"footer fits scaled viewport");
                    for(var b:buttons)if(a!=b)require(!a.overlaps(b),"pagination and actions never overlap");
                }
                for(boolean home:new boolean[]{true,false}){
                    var grid=FreightDesk.grid(width,height,home);
                    int count=home?6:32;
                    require(grid.height()>=grid.cellHeight(),"a complete card fits");
                    require(grid.bottom()<=(home?height-29:layout.previous().y()),"footer remains reachable");
                    var last=grid.box(count-1,grid.limit(count));
                    require(last.bottom()<=grid.bottom()&&last.y()>=grid.top(),"last card completely readable");
                    for(int i=0;i<count;i++){
                        var box=grid.box(i,17);
                        require(box.x()>=0&&box.right()<=width&&box.width()>=140,"card stays inside window");
                        require(box.contains(box.x()+1,box.y()+1),"card is clickable");
                        require(!box.contains(box.right(),box.y()+1)&&!box.contains(box.x()+1,box.bottom()),"card gap excluded");
                        if(i>0)require(!box.overlaps(grid.box(i-1,17)),"no overlap");
                    }
                }
            }
        }
        var point=new net.minecraft.nbt.CompoundTag();
        point.putString("Kind","point");
        require(FreightDesk.next(point,"").equals("POINT_BIND"),"router first");
        point.putInt("RouterCount",1);
        point.putString("Status","LOCAL_READY");
        require(FreightDesk.next(point,"").equals("WAREHOUSE_REGISTER") && FreightDesk.caption(point).equals("local")
                && !CenterPresentation.problem("LOCAL_READY"), "A local terminal goes straight to warehouse setup");
        point.putString("Status","SETUP_REQUIRED");
        require(FreightDesk.next(point,"").equals("POINT_STATION"),"rail setup remains accessible");
        point.putInt("StationCount",1);
        require(FreightDesk.next(point,"").equals("POINT_POSTBOX"),"then postbox");
        point.putString("Status","CONFIGURED");
        require(FreightDesk.next(point,"").isEmpty(),"finished terminal does not ask to rebind");
        point.putString("Kind","warehouse");
        require(FreightDesk.next(point,"COUNTER").equals("WAREHOUSE_RECEIVER"),"bind real receiver");
        point.putBoolean("PickupReady",true);
        require(FreightDesk.next(point,"COUNTER").equals("PICKUP_OPEN"),"publish counter explicitly");
        require(FreightDesk.form(point,"PICKUP_OPEN")==null,"no action without server capability");
    }
}
