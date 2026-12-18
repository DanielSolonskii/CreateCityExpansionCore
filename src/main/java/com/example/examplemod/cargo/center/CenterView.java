package com.example.examplemod.cargo.center;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.cargo.*;
import com.example.examplemod.city.CityManager;
import com.simibubi.create.content.trains.RailwaySavedData;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Only authorized objects are serialized. Pages and stock details are bounded; no chunk loading. */
public final class CenterView {
    private CenterView() {}
    public static boolean visiblePoint(ServerPlayer actor, UUID point) {
        var server = actor.getServer();
        return CargoPointRegistry.find(server, point).isPresent() && visiblePoint(actor, point,
                CenterOperations.access(actor, "point", point), CargoLineRegistry.get(server).all(),
                CargoWarehouseRegistry.get(server).all());
    }
    private static boolean visiblePoint(ServerPlayer actor, UUID point, CargoOwners.Access access,
                                        Collection<CargoLineRegistry.Line> lines,
                                        Collection<CargoWarehouseRegistry.Warehouse> warehouses) {
        var server = actor.getServer();
        var viewer = OwnerRef.player(actor.getUUID());
        return CargoOwners.permits(server, viewer, access)
                || lines.stream().anyMatch(line -> CargoOwners.permits(server, viewer, CargoLineRegistry.access(server, line))
                        && line.stops().stream().anyMatch(stop -> stop.point().equals(point)))
                || warehouses.stream().anyMatch(w -> w.point().equals(point) && CargoWarehouseRegistry.permits(actor, w));
    }
    public static CompoundTag snapshot(ServerPlayer actor,CompoundTag q){
        if ("atlas_trade".equals(q.getString("Section"))) return PublicTradeMap.snapshot(actor,q);
        if(EconomicCenter.section(q.getString("Section")))return EconomicCenter.snapshot(actor,q);
        var s=actor.getServer();var requester=OwnerRef.player(actor.getUUID());var data=new CompoundTag();var all=new ArrayList<CompoundTag>();var choices=new CompoundTag();String section=q.getString("Section");data.putString("Section",section);
        var trains=CargoTrainRegistry.get(s).registrations();var points=CargoPointRegistry.get(s).points();var warehouses=CargoWarehouseRegistry.get(s).all();var lines=CargoLineRegistry.get(s).all();var live=RailwaySavedData.load(s).getTrains();
        if (section.equals("dashboard")) {
            UUID user = actor.getUUID();
            var inbox = CargoDeliveryReceipts.get(s).waitingOrders(user);
            data.putInt("WaitingOrders", inbox.size());
            data.putInt("ActiveShipments", (int) CargoShipmentRegistry.get(s).all().stream()
                    .filter(sh -> sh.stage()!=CargoShipmentRegistry.Stage.COMPLETED && sh.stage()!=CargoShipmentRegistry.Stage.CANCELLED)
                    .filter(sh -> ShipmentInspection.permits(actor, sh)).count());
            data.putInt("WarehouseCount",(int) warehouses.stream().filter(w -> CargoWarehouseRegistry.manages(actor,w)).count());
            data.putInt("PointCount",(int) points.stream().filter(p -> CargoOwners.point(s,p).manages(s,user)).count());
            data.putInt("TrainCount",(int) live.values().stream().filter(t -> user.equals(t.owner)).count());
            data.putInt("PickupCount",(int) warehouses.stream().filter(w -> CargoWarehouseRegistry.get(s).publishedPickup(w.id()))
                    .filter(w -> CargoWarehouseRegistry.manages(actor,w)).count());
            data.putBoolean("Implemented",true);
            data.putBoolean("Operator",actor.hasPermissions(2));
            return data;
        }
        var owners=new ListTag();ownerOption(owners,"PLAYER/"+actor.getUUID(),PlayerNames.name(actor),"PLAYER");var subjects=new ListTag();for(var p:s.getPlayerList().getPlayers())ownerOption(subjects,"PLAYER/"+p.getUUID(),PlayerNames.name(p),"PLAYER");
        for(var city:CityManager.get(s.overworld()).getCities()){ownerOption(subjects,"CITY/"+city.getId(),city.getName(),"CITY");if(city.canManageInfrastructure(actor.getUUID()))ownerOption(owners,"CITY/"+city.getId(),city.getName(),"CITY");}choices.put("Owners",owners);choices.put("Subjects",subjects);EconomicCenter.fillOwners(actor,choices);
        var nativeTrains=new ListTag();for(var train:live.values())if(actor.getUUID().equals(train.owner)&&CargoTrainRegistry.find(s,train.id).isEmpty())option(nativeTrains,train.id.toString(),train.name.getString());choices.put("NativeTrains",nativeTrains);
        var trainOptions=new ListTag();int trainCount=0;for(var t:trains){var access=CenterOperations.access(actor,"train",t.trainId());if(!CargoOwners.permits(s,requester,access))continue;trainCount++;option(trainOptions,t.trainId().toString(),t.displayName());if(!section.equals("trains")&&!section.equals("access"))continue;
            var nativeTrain=live.get(t.trainId());String station=nativeTrain==null||nativeTrain.getCurrentStation()==null?"":nativeTrain.getCurrentStation().name;var row=object(actor,t.trainId(),"train",t.displayName(),station.isEmpty()?access.owner().name(s):station,nativeTrain==null?"MISSING":nativeTrain.derailed||nativeTrain.invalid?"BLOCKED":"AVAILABLE",access);
            row.putString("CurrentStation",station);row.putString("ScheduleState",CargoSchedules.state(nativeTrain));
            row.putInt("ScheduleEntries",nativeTrain==null||nativeTrain.runtime.getSchedule()==null?0:nativeTrain.runtime.getSchedule().entries.size());
            if(nativeTrain!=null)for(var dimension:nativeTrain.getPresentDimensions()){var pos=nativeTrain.getPositionInDimension(dimension);if(pos.isPresent()){row.put("Location",new CargoInfrastructure.Location(dimension.location(),pos.get()).save());break;}}all.add(row);}
        choices.put("Trains",trainOptions);data.putInt("TrainCount",trainCount);
        var pointOptions=new ListTag();var managedPointOptions=new ListTag();var stationOptions=new ListTag();var routerOptions=new ListTag();int pointCount=0;
        for(var p:points){var access=CenterOperations.access(actor,"point",p.id());if(!visiblePoint(actor,p.id(),access,lines,warehouses))continue;pointCount++;option(pointOptions,p.id().toString(),p.name());
            boolean selectedTerminal = section.equals("points") && q.hasUUID("Selected") && p.id().equals(q.getUUID("Selected"));
            if ((section.equals("warehouses") || selectedTerminal) && access.owner().manages(s, actor.getUUID()))
                option(managedPointOptions, p.id().toString(), p.name());
            if(section.equals("points")||section.equals("access")){var row=object(actor,p.id(),"point",p.name(),"","WAITING_POINT",access);p.routers().stream().findFirst().ifPresent(r->row.put("Location",new CargoInfrastructure.Location(r.dimension(),r.pos()).save()));pointDetails(actor,p,row);all.add(row);}
            for(var binding:CargoLineRegistry.get(s).stations().entrySet())if(binding.getValue().equals(p.id())){var station=CargoRailConnections.station(s,binding.getKey());option(stationOptions,binding.getKey().toString(),station==null?p.name():p.name()+" / "+station.station().name);}}
        choices.put("Points",pointOptions);choices.put("ManagedPoints",managedPointOptions);choices.put("Stations",stationOptions);choices.put("Routers",routerOptions);data.putInt("PointCount",pointCount);
        var warehouseOptions=new ListTag();int warehouseCount=0;for(var w:warehouses){if(!CargoWarehouseRegistry.permits(actor,w))continue;warehouseCount++;option(warehouseOptions,w.id().toString(),w.name());if(!section.equals("warehouses")&&!section.equals("access"))continue;
            var ticker=CargoWarehouseRegistry.ticker(s,w);
            String tickerStatus;
            if(ticker==null){tickerStatus=equipmentState(s,w.ticker(),CargoTickerBlockEntity.class);if(tickerStatus.equals("CONNECTED"))tickerStatus="SETUP_REQUIRED";}
            else if (!com.simibubi.create.Create.LOGISTICS.logisticsNetworks.containsKey(w.network()))
                tickerStatus = "NETWORK_PENDING";
            else tickerStatus=CargoWarehouseRegistry.nativeAuthorized(s,w)?"CONNECTED":"SETUP_REQUIRED";
            var row=object(actor,w.id(),"warehouse",w.name(),"",tickerStatus,CargoWarehouseRegistry.access(s,w));row.put("Location",w.ticker().save());
            var registry = CargoWarehouseRegistry.get(s);
            row.putBoolean("PickupOpen", registry.publishedPickup(w.id()));
            row.putBoolean("PickupReady", CargoWarehouseRegistry.isPickup(s,CargoWarehouseRegistry.receivingInventory(s,w)));
            row.putString("PointName",CargoPointRegistry.find(s,w.point()).map(CargoPointRegistry.Point::name).orElse(""));
            String receiverStatus=w.receiver()==null?"NOT_CONFIGURED":equipmentState(s,w.receiver(),com.simibubi.create.content.logistics.packager.PackagerBlockEntity.class);
            if(receiverStatus.equals("CONNECTED")&&(!CargoWarehouseRegistry.nearReceiverRouter(s,w)||CargoWarehouseRegistry.receivingInventory(s,w)==null))receiverStatus="SETUP_REQUIRED";
            row.putString("Receiver",receiverStatus);
            row.putString("TickerStatus",tickerStatus);
            if ("CONNECTED".equals(tickerStatus) && !"CONNECTED".equals(receiverStatus))
                row.putString("Status", w.receiver() == null ? "DISPATCH_ONLY" : "SETUP_REQUIRED");
            if(w.receiver()!=null)row.put("ReceiverLocation",w.receiver().save());
            if (q.hasUUID("Selected") && q.getUUID("Selected").equals(w.id())) {
                var pending = new HashMap<String,Long>();
                int incoming = 0, outgoing = 0;
                for (var shipment : CargoShipmentRegistry.get(s).all()) {
                    if (shipment.stage() == CargoShipmentRegistry.Stage.COMPLETED || shipment.stage() == CargoShipmentRegistry.Stage.CANCELLED) continue;
                    boolean from = shipment.sourceWarehouse().equals(w.id());
                    boolean to = shipment.destinationWarehouse().equals(w.id());
                    if (!from && !to) continue;
                    if (from) {
                        int units = CargoFulfillment.outstanding(s, shipment);
                        if (units > 0) pending.merge(CargoFulfillment.stockKey(s,shipment.type()), (long) units, Long::sum);
                    }
                    if (!ShipmentInspection.permits(actor, shipment)) continue;
                    if (from) outgoing++;
                    if (to) incoming++;
                }
                row.putInt("Incoming", incoming);
                row.putInt("Outgoing", outgoing);
                var items = new ListTag();
                var options = new ListTag();
                var stock = ticker == null ? Optional.<List<CargoTickerBlockEntity.StockEntry>>empty() : ticker.warehouseStock(actor,w.id());
                String search = q.getString("StockSearch").toLowerCase(Locale.ROOT);
                if (stock.isPresent()) for (var entry : stock.get()) {
                    var type = entry.type();
                    String name = type.getHoverName().getString();
                    if (!name.toLowerCase(Locale.ROOT).contains(search)) continue;
                    if (items.size() >= 128) { row.putBoolean("StockLimited",true); break; }
                    String key = CargoFulfillment.stockKey(s,type);
                    int free = (int) Math.max(0, entry.available() - pending.getOrDefault(key,0L));
                    var item = new CompoundTag();
                    item.putString("Name",name);
                    item.putInt("Count",entry.available());
                    item.putInt("Free",free);
                    itemName(item,type);
                    item.put("Item",type.copyWithCount(1).save(s.registryAccess()));
                    items.add(item);
                    var option = new CompoundTag();
                    option.putString("Value",key);
                    option.putString("Name",name);
                    option.putInt("Count",free);
                    itemName(option,type);
                    options.add(option);
                }
                row.put("Stock",items);
                row.putBoolean("StockAvailable",stock.isPresent());
                choices.put("Stock",options);
            }
            all.add(row);
        }
        choices.put("Warehouses",warehouseOptions);data.putInt("WarehouseCount",warehouseCount);
        if(section.equals("lines"))for(var l:lines){var access=CargoLineRegistry.access(s,l);if(!CargoOwners.permits(s,requester,access))continue;boolean connected=true;var details=new ListTag();for(int i=0;i<l.stops().size();i++){var stop=l.stops().get(i);var t=new CompoundTag();t.putString("Name",CargoPointRegistry.find(s,stop.point()).map(CargoPointRegistry.Point::name).orElse("MISSING"));var st=CargoRailConnections.station(s,stop.station());t.putString("Detail",st==null?"STATION_MISSING":st.station().name);details.add(t);if(i>0&&CargoRailConnections.path(s,l.stops().get(i-1).station(),stop.station()).isEmpty())connected=false;}
            boolean equipped=true,ready=true;for(int i=1;i<l.stops().size();i++){var a=l.stops().get(i-1);var b=l.stops().get(i);equipped &= CargoRoutePlanner.equipment(s,a.point(),a.station())&&CargoRoutePlanner.equipment(s,b.point(),b.station());ready &= CargoLineRegistry.get(s).availableTrain(s,l,requester,a.point(),b.point())!=null;}
            var row=object(actor,l.id(),"line",l.name(),"",!l.enabled()?"DISABLED":!connected?"BLOCKED":!equipped?"WAITING_POINT":!ready?"WAITING_TRAIN":"CONFIGURED",access);
            details.clear();for(var stop:l.stops()){var station=CargoRailConnections.station(s,stop.station());CenterCardData.part(details,"station",station==null?"":station.station().name,station==null?"MISSING":"CONNECTED",CargoPointRegistry.find(s,stop.point()).map(CargoPointRegistry.Point::name).orElse(""));}
            for(UUID id:new TreeSet<>(l.trains())){var train=live.get(id);CenterCardData.part(details,"train",train==null?"":train.name.getString(),CargoSchedules.state(train),"");}
            row.put("Details",details);row.putInt("StationCount",l.stops().size());row.putInt("LineTrainCount",l.trains().size());row.putString("Mode",l.mode().name());row.putLong("Tariff",l.tariff());row.putString("Terms",l.terms());row.putBoolean("Enabled",l.enabled());all.add(row);}
        var book=com.example.examplemod.economy.EconomyManager.get(actor.serverLevel()).cargo();
        if(section.equals("trade")||section.equals("access"))for(var offer:book.offers()){var access=CenterOperations.access(actor,"offer",offer.id());if(!CargoOwners.permits(s,requester,access)||!offer.active()&&!access.owner().manages(s,actor.getUUID()))continue;var warehouse=CargoWarehouseRegistry.get(s).find(offer.warehouse()).orElse(null);var row=object(actor,offer.id(),"offer",offer.itemName(),"",offer.active()?"QUEUED":"DISABLED",access);row.putLong("Price",offer.unitPrice());row.putInt("Remaining",offer.remaining());boolean visibleWarehouse=warehouse!=null && CargoWarehouseRegistry.permits(actor,warehouse);row.putString("WarehouseName",visibleWarehouse?warehouse.name():"");row.putString("TermsCode","stock_unreserved");itemName(row,net.minecraft.world.item.ItemStack.parseOptional(s.registryAccess(),offer.item()));if(visibleWarehouse)row.put("Location",warehouse.ticker().save());all.add(row);}
        Set<UUID> shipmentPoints=new HashSet<>(), shipmentLines=new HashSet<>();
        if(section.equals("shipments")) {
            for(var raw:pointOptions) shipmentPoints.add(UUID.fromString(((CompoundTag)raw).getString("Value")));
            for(var line:lines) if(CargoOwners.permits(s,requester,CargoLineRegistry.access(s,line))) shipmentLines.add(line.id());
        }
        var receipts = CargoDeliveryReceipts.get(s);
        Set<UUID> waiting = "shipments".equals(section) ? receipts.waitingOrders(actor.getUUID()) : Set.of();
        data.putInt("WaitingOrders", waiting.size());
        int activeShipments = 0;
        int shipmentCount=0;for(var shipment:CargoShipmentRegistry.get(s).all()){boolean visible=ShipmentInspection.permits(actor,shipment);if(!visible)continue;shipmentCount++;
            boolean active = shipment.stage()!=CargoShipmentRegistry.Stage.COMPLETED && shipment.stage()!=CargoShipmentRegistry.Stage.CANCELLED;
            if (active) activeShipments++;
            if(section.equals("shipments")){var row=CenterService.row(shipment.id(),shipment.type().getHoverName().getString(),shipment.problem(),shipment.stage().name());row.putString("Kind","shipment");row.putString("Dispatch",shipment.trip().getBoolean("Fleet")?PublicFleetRegistry.get(s).progress(shipment.id()):CargoCharters.get(s).progress(shipment.id()));if(shipment.trip().getBoolean("Fleet"))row.putString("Warning",PublicFleetRegistry.get(s).warning(shipment.id()));row.putString("OwnerName",shipment.owner().name(s));
                itemName(row,shipment.type());row.putInt("ItemCount",shipment.quantity());
                row.putInt("Quantity",shipment.quantity());row.putInt("Packaged",shipment.packaged());row.putInt("Delivered",shipment.delivered());row.putInt("Recovered",shipment.recovered());row.putBoolean("CancellationRequested",shipment.cancellationRequested());
                row.putString("SourceName",CargoWarehouseRegistry.get(s).find(shipment.sourceWarehouse()).filter(w->CargoWarehouseRegistry.permits(actor,w)).map(CargoWarehouseRegistry.Warehouse::name).orElse(""));
                row.putBoolean("Active", active);
                var routeNodes=new ListTag();
                if(shipmentPoints.contains(shipment.finalPoint()) && shipment.route().size()<=32
                        && shipment.route().stream().allMatch(leg->ShipmentInspection.visibleLeg(actor,shipment,leg,shipmentPoints,shipmentLines::contains))) {
                    for(var leg:shipment.route()){var node=new CompoundTag();node.putString("Name",CargoPointRegistry.find(s,leg.from()).map(CargoPointRegistry.Point::name).orElse(""));routeNodes.add(node);}
                    var dest=new CompoundTag();dest.putString("Name",CargoPointRegistry.find(s,shipment.finalPoint()).map(CargoPointRegistry.Point::name).orElse(""));routeNodes.add(dest);
                }
                row.put("RouteNodes",routeNodes);row.putString("DestinationName",CargoWarehouseRegistry.get(s).find(shipment.destinationWarehouse()).filter(w->CargoWarehouseRegistry.permits(actor,w)).map(CargoWarehouseRegistry.Warehouse::name).orElse(""));
                if (shipment.pickup() && shipment.creator().equals(actor.getUUID())) {
                    row.put("Location", shipment.counter().save());
                    row.putBoolean("Pickup", true);
                    row.putBoolean("Waiting", waiting.contains(shipment.id()));
                    row.putBoolean("CounterKnown", receipts.available());
                    row.putString("DestinationName", CargoWarehouseRegistry.get(s).find(shipment.destinationWarehouse())
                            .map(CargoWarehouseRegistry.Warehouse::name).orElse(""));
                }
                var details=new ListTag();for(String event:shipment.history()){var t=new CompoundTag();t.putString("Name",ShipmentInspection.historyLabel(event));details.add(t);}row.put("Details",details);var order=book.order(shipment.id()).orElse(null);
                if(q.hasUUID("Selected") && q.getUUID("Selected").equals(shipment.id()))
                    row.putString("WaitReason",ShipmentInspection.reason(actor,shipment,shipment.latestObservation(),order));
                if(order!=null){row.putString("OrderState",order.state().name());row.putLong("TotalCr",order.total());row.putBoolean("CanCancel",shipment.canCancel(order,actor.hasPermissions(2)||order.payer().manages(s,actor.getUUID())));
                    if (book.hasPartial(order.id())) {
                        long paid = book.partialSellerPayment(order.id()), refunded = book.refunded(order.id());
                        row.putLong("GoodsPaid",paid);
                        row.putLong("GoodsRefund",refunded);
                        row.putLong("GoodsHeld",order.goods()-paid-refunded);
                    }
                    if(shipment.trip().getBoolean("Fleet")){
                        var trip=shipment.trip();var reserve=com.example.examplemod.economy.EconomyManager.get(actor.serverLevel()).roadTolls().trip(shipment.id()).orElse(new CompoundTag());
                        row.putLong("TotalCr",Math.addExact(order.total(),trip.getLong("Tolls")));var facts=new ListTag();
                        paymentFact(facts,"goods",order.goods());paymentFact(facts,"carrier",trip.getLong("CarrierCost"));paymentFact(facts,"carrier_paid",book.carrierEarned(order.id()));
                        paymentFact(facts,"toll_reserve",reserve.getLong("Reserved"));paymentFact(facts,"toll_used",reserve.getLong("Reserved")-reserve.getLong("Remaining")-reserve.getLong("Refunded"));paymentFact(facts,"toll_refund",reserve.getLong("Refunded"));paymentFact(facts,"order_refund",book.refunded(order.id()));row.put("Facts",facts);
                    }
                }all.add(row);}}
        {
            var shipments = CargoShipmentRegistry.get(s);
            for (var order : book.orders()) {
                if (order.state() == CargoCommerceBook.State.SETTLED || order.state() == CargoCommerceBook.State.REFUNDED
                        || order.state() == CargoCommerceBook.State.CANCELLED || shipments.find(order.shipment()).isPresent()) continue;
                if (!actor.hasPermissions(2) && !order.payer().operates(s,actor.getUUID())
                        && !order.seller().operates(s,actor.getUUID())) continue;
                shipmentCount++; activeShipments++;
                if (!"shipments".equals(section)) continue;
                var row = CenterService.row(order.id(), order.id().toString(), "", "BLOCKED");
                row.putString("NameKey","ccec.center.order_review");
                row.putString("Kind","order_review");
                row.putLong("TotalCr",order.total());
                row.putInt("Quantity",order.quantity());
                all.add(row);
            }
        }
        data.putInt("ShipmentCount",shipmentCount);
        data.putInt("ActiveShipments", activeShipments);
        if(section.equals("lines")){var network=new ListTag();for(var node:all){if(network.size()>=128)break;network.add(node.copy());}data.put("Network",network);data.putBoolean("NetworkLimited",all.size()>128);}
        String search=q.getString("Search").toLowerCase(Locale.ROOT);all.removeIf(row->!row.getString("Name").toLowerCase(Locale.ROOT).contains(search));all.sort(Comparator.comparing(r->r.getString("Name"),String.CASE_INSENSITIVE_ORDER));
        if ("shipments".equals(section)) all.sort(Comparator.comparingInt(row ->
                row.getBoolean("Waiting") ? 0 : row.getBoolean("Active") || row.getString("Kind").equals("order_review") ? 1 : 2));
        if ("warehouses".equals(section)) all.sort(Comparator.comparing(row -> !row.getBoolean("Manage")));
        data.putInt("Total",all.size());int page=Math.max(0,Math.min(q.getInt("Page"),Math.max(0,(all.size()-1)/32)));data.putInt("Page",page);var rows=new ListTag();for(int i=page*32;i<Math.min(all.size(),page*32+32);i++)rows.add(all.get(i));data.put("Rows",rows);data.put("Choices",choices);
        CompoundTag selected=null;if(q.hasUUID("Selected"))for(var row:all)if(row.getUUID("Id").equals(q.getUUID("Selected")))selected=row;
        data.put("Forms",CenterForms.forms(section,selected));if(selected!=null)data.put("SelectedRow",selected.copy());
        if(section.equals("map"))data.put("Map",CargoMapView.snapshot(actor,q,pointOptions));
        data.putBoolean("Implemented",true);data.putBoolean("Operator",actor.hasPermissions(2));return data;
    }
    static CompoundTag object(ServerPlayer actor,UUID id,String kind,String name,String detail,String status,CargoOwners.Access access){var t=CenterService.row(id,name,detail,status);t.putString("Kind",kind);t.putBoolean("Manage",access.owner().manages(actor.getServer(),actor.getUUID()));t.putString("OwnerValue",access.owner().kind()+"/"+access.owner().id());t.putString("OwnerName",access.owner().name(actor.getServer()));t.putString("Access",access.mode().name());var allowed=new ListTag();for(UUID player:access.players())ownerOption(allowed,"PLAYER/"+player,com.example.examplemod.auth.PlayerNames.name(actor.getServer(),player),"PLAYER");for(UUID city:access.cities())ownerOption(allowed,"CITY/"+city,Optional.ofNullable(CityManager.get(actor.serverLevel()).getCity(city)).map(c->c.getName()).orElse(""),"CITY");for(UUID company:access.companies())ownerOption(allowed,"COMPANY/"+company,new OwnerRef(OwnerRef.Kind.COMPANY,company).name(actor.getServer()),"COMPANY");t.put("Allowed",allowed);return t;}
    private static void ownerOption(ListTag list,String value,String name,String kind){if(list.size()>=256)return;var t=new CompoundTag();t.putString("Value",value);t.putString("Name",name);t.putString("OwnerKind",kind);list.add(t);}
    private static void paymentFact(ListTag facts,String key,long amount){var t=new CompoundTag();t.putString("LabelKey","ccec.rail."+key);t.putString("Value",amount+" CR");t.putInt("Icon",6);facts.add(t);}
    private static void itemName(CompoundTag row,net.minecraft.world.item.ItemStack item){if(!item.isEmpty()&&!item.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME))row.putString("ItemKey",item.getDescriptionId());}
    private static String equipmentState(net.minecraft.server.MinecraftServer server,CargoInfrastructure.Location location,Class<?> type){var level=server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,location.dimension()));if(level==null||!level.hasChunkAt(location.pos()))return "UNLOADED";return type.isInstance(location.loaded(server))?"CONNECTED":"MISSING";}
    private static void pointDetails(ServerPlayer actor,CargoPointRegistry.Point point,CompoundTag row){
        var server=actor.getServer();var routers=new ListTag();var stations=new ListTag();var boundRouters=new ListTag();var boundStations=new ListTag();int automatic=0,count=0,unavailable=0;
        for(var ref:point.routers()) {var router=CargoInfrastructure.router(server,ref);if(router!=null&&router.automaticRouting())automatic++;if(router==null)unavailable++;
            String routerState=router==null?equipmentState(server,new CargoInfrastructure.Location(ref.dimension(),ref.pos()),CargoRouterBlockEntity.class):"CONNECTED";
            if(router==null&&routerState.equals("CONNECTED"))routerState="MISSING"; // A new block at the old position is not the bound instance.
            CenterCardData.part(routers,"router","",routerState,ref.pos().toShortString());option(boundRouters,ref.instanceId().toString(),ref.pos().toShortString());
            var boxLocation=new CargoInfrastructure.Location(ref.dimension(),ref.pos().above());var box=boxLocation.loaded(server);
            String boxState=box instanceof com.simibubi.create.content.logistics.packagePort.postbox.PostboxBlockEntity p?p.acceptsPackages&&CargoAddress.postboxFilter(point.id()).equals(p.getFilterString())?"CONNECTED":"NOT_CONFIGURED":equipmentState(server,boxLocation,com.simibubi.create.content.logistics.packagePort.postbox.PostboxBlockEntity.class);
            CenterCardData.part(routers,"postbox","",boxState,ref.pos().above().toShortString());}
        boolean charterReady=false;
        for(var binding:CargoLineRegistry.get(server).stations().entrySet())if(binding.getValue().equals(point.id())){
            count++;
            var station=CargoRailConnections.station(server,binding.getKey());
            String name=station==null?"":station.station().name;
            boolean ready=station!=null&&CargoRoutePlanner.equipment(server,point.id(),binding.getKey());
            charterReady|=ready;
            CenterCardData.part(stations,"station",name,station==null?"MISSING":ready?"CONNECTED":"SETUP_REQUIRED","");
            option(boundStations,binding.getKey().toString(),name.isBlank()?"—":name);
        }
        CenterCardData.point(row,routers,stations,point.routers().size(),count,automatic,unavailable);row.put("BoundRouters",boundRouters);row.put("BoundStations",boundStations);
        boolean localReady = count == 0 && unavailable < point.routers().size();
        row.putString("Status", charterReady ? "CONFIGURED" : point.routers().isEmpty() ? "WAITING_POINT"
                : localReady ? "LOCAL_READY" : "SETUP_REQUIRED");
    }
    static void option(ListTag list,String value,String name){if(list.size()>=256)return;var t=new CompoundTag();t.putString("Value",value);t.putString("Name",name);list.add(t);}
}
