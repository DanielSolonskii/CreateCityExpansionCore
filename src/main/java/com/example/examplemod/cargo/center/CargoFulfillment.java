package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.example.examplemod.economy.EconomyManager;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Quote -> escrow -> single native request -> observed physical receipt -> idempotent settlement. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class CargoFulfillment {
    private record Prepared(UUID token,long expires,OwnerRef payer,OwnerRef seller,UUID offer,
                            CargoWarehouseRegistry.Warehouse source,CargoWarehouseRegistry.Warehouse destination,
                            ItemStack item,int quantity,long goods,CargoRoutePlanner.Route route,List<CargoCommerceBook.Fee> fees) {}
    // Warehouse records do not include access overrides or the inventory behind a rotated Packager.
    private record Quote(Prepared prepared, OwnerRef recipient, CargoInfrastructure.Location inventory) {
        static Quote capture(MinecraftServer server, Prepared prepared) {
            var destination = prepared.destination();
            return new Quote(prepared, CargoWarehouseRegistry.access(server, destination).owner(),
                    CargoWarehouseRegistry.receivingInventory(server, destination));
        }
    }
    private static final Map<ServerPlayer,Quote> QUOTES = new WeakHashMap<>();
    private CargoFulfillment() {}
    public static String stockKey(MinecraftServer s,ItemStack type){return UUID.nameUUIDFromBytes(type.copyWithCount(1).save(s.registryAccess()).toString().getBytes(StandardCharsets.UTF_8)).toString();}
    public static ItemStack stockChoice(ServerPlayer actor,CargoWarehouseRegistry.Warehouse warehouse,String token){var ticker=CargoWarehouseRegistry.ticker(actor.getServer(),warehouse);if(ticker==null)throw new IllegalArgumentException("delivery_source_unavailable");return ticker.warehouseStock(actor,warehouse.id()).orElseThrow().stream().map(CargoTickerBlockEntity.StockEntry::type).filter(item->stockKey(actor.getServer(),item).equals(token)).findFirst().orElseThrow();}
    private static Prepared prepare(ServerPlayer actor,UUID selected,boolean purchase,CompoundTag values){
        var s=actor.getServer();var registry=CargoWarehouseRegistry.get(s);var book=EconomyManager.get(actor.serverLevel()).cargo();
        var payer=CenterOperations.owner(values.getString("Owner"));if(!payer.canSpend(s,actor.getUUID()))throw new IllegalArgumentException("delivery_payer_denied");
        var offer = purchase ? book.offer(selected).orElseThrow(() -> new IllegalArgumentException("delivery_offer_changed")) : null;
        if (purchase) {
            var access = CargoOwners.get(s).access("offer/" + offer.id(), offer.creator(), CargoTrainRegistry.AccessMode.PUBLIC);
            if (!CargoOwners.permits(s, OwnerRef.player(actor.getUUID()), access))
                throw new IllegalArgumentException("delivery_offer_denied");
        }
        var source = registry.find(purchase ? offer.warehouse() : selected)
                .orElseThrow(() -> new IllegalArgumentException("delivery_source_unavailable"));
        UUID destinationId;
        try {
            destinationId = CenterOperations.id(values, "Destination");
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("delivery_receiver_unavailable", invalid);
        }
        var destination = registry.find(destinationId)
                .orElseThrow(() -> new IllegalArgumentException("delivery_receiver_unavailable"));
        requireDistinctWarehouses(source, destination);
        var inventory = CargoWarehouseRegistry.receivingInventory(s,destination);
        boolean pickup = purchase && "true".equals(values.getString("Pickup"));
        if (pickup && !registry.publishedPickup(destination.id())) throw new IllegalArgumentException("pickup_closed");
        if (pickup && !CargoWarehouseRegistry.isPickup(s, inventory)) throw new IllegalArgumentException("pickup_receiver_unavailable");
        if (inventory == null || pickup != CargoWarehouseRegistry.isPickup(s, inventory)
                || (pickup ? !payer.equals(OwnerRef.player(actor.getUUID()))
                           : !CargoWarehouseRegistry.permits(actor,destination))) {
            throw new IllegalArgumentException("delivery_receiver_unavailable");
        }
        OwnerRef seller=CargoWarehouseRegistry.access(s,source).owner();ItemStack item;
        int quantity;
        try {
            quantity = Integer.parseInt(values.getString("Quantity"));
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("delivery_quantity_invalid", invalid);
        }
        if (quantity < 1 || quantity > 4096) throw new IllegalArgumentException("delivery_quantity_invalid");
        if (purchase) {
            if (!offer.active() || quantity > offer.remaining() || !offer.owner().equals(seller))
                throw new IllegalArgumentException("delivery_offer_changed");
            item = ItemStack.parseOptional(s.registryAccess(), offer.item());
        }
        else {var sourceOwner=CargoWarehouseRegistry.access(s,source).owner();if(sourceOwner.kind()==OwnerRef.Kind.COMPANY?!EconomyManager.get(actor.serverLevel()).companies().permits(sourceOwner.id(),actor.getUUID(),com.example.examplemod.economy.company.CompanyBook.Permission.TRADE):!sourceOwner.manages(s,actor.getUUID()))throw new IllegalArgumentException("delivery_source_denied");if(!CargoWarehouseRegistry.permits(actor,source))throw new IllegalArgumentException("delivery_source_denied");item=stockChoice(actor,source,values.getString("Stock"));}
        if (MasterCityCatalog.prohibited(item)) throw new IllegalArgumentException("master_item_forbidden");
        if (purchase) MasterStore.requireRail(s,source,destination,payer);
        if(available(s,source,item)<quantity)throw new IllegalArgumentException("delivery_stock_unavailable");
        var route=CargoRoutePlanner.plan(s,payer,source.point(),destination.point(),CargoRoutePlanner.Preference.valueOf(values.contains("Preference")?values.getString("Preference"):"CHEAPEST"),values.contains("Service")?values.getString("Service"):"ANY",quantity,item).orElseThrow(()->new IllegalArgumentException("delivery_route_unavailable"));
        if (pickup) {
            var trip = route.trip();
            if (!trip.getBoolean("Fleet") && (!source.point().equals(destination.point()) || !route.legs().isEmpty()))
                throw new IllegalArgumentException("delivery_route_unavailable");
            // Include the physical counter in the quote identity. Moving it invalidates a prepared order.
            trip.put("Counter", inventory.save());
            trip.putBoolean("Pickup", true);
            route = new CargoRoutePlanner.Route(route.legs(), route.price(), trip);
        }
        var fees=fees(s,route);
        return new Prepared(UUID.randomUUID(),actor.serverLevel().getGameTime()+1200,payer,seller,purchase?offer.id():null,source,destination,item,quantity,purchase?book.goodsPrice(offer,payer,quantity):0,route,List.copyOf(fees));
    }
    private static void requireDistinctWarehouses(CargoWarehouseRegistry.Warehouse source, CargoWarehouseRegistry.Warehouse destination) {
        if (source.id().equals(destination.id())) throw new IllegalArgumentException("delivery_same_warehouse");
    }

    static void marketPrice(ServerPlayer actor, UUID id, CompoundTag values, CompoundTag row) {
        try {
            var prepared = prepare(actor, id, true, values);
            row.putLong("Total", Math.addExact(prepared.goods(), prepared.route().price()));
            row.putLong("Delivery", prepared.route().price());
        } catch (IllegalArgumentException | NoSuchElementException | ArithmeticException unavailable) {
            row.putString("Problem", Objects.toString(unavailable.getMessage(), "delivery_route_unavailable"));
        }
    }
    public static CompoundTag quote(ServerPlayer actor,UUID selected,boolean purchase,CompoundTag values){Prepared p;try{p=prepare(actor,selected,purchase,values);}catch(IllegalArgumentException|NoSuchElementException|ArithmeticException invalid){QUOTES.remove(actor);return blockedQuote(actor,selected,purchase,values,Objects.toString(invalid.getMessage(),"delivery_route_unavailable"));}QUOTES.put(actor, Quote.capture(actor.getServer(), p));
        if (p.route().fleet()) return fleetQuote(actor, p, values);
        var trip = p.route().trip();
        var t = new CompoundTag();
        if (trip.contains("Counter")) t.put("Counter", trip.getCompound("Counter"));
        t.putUUID("Token",p.token());t.putLong("Goods",p.goods());t.putLong("Transport",p.route().price());t.putLong("Total",Math.addExact(p.goods(),p.route().price()));t.putString("Source",p.source().name());t.putString("Destination",p.destination().name());t.putInt("Quantity",p.quantity());var route=new ListTag();for(var leg:p.route().legs()){var line=CargoLineRegistry.get(actor.getServer()).find(leg.line()).orElseThrow();var v=new CompoundTag();v.putString("Name",line.name());v.putLong("Price",leg.tariff());v.putString("Carrier",CargoLineRegistry.access(actor.getServer(),line).owner().name(actor.getServer()));v.putString("Terms",line.terms());route.add(v);}t.put("Route",route);if(p.source().point().equals(p.destination().point())){
            t.putBoolean("Local",true);
            t.put("MapValues",values.copy());
        } else {
            var mapRequest=new CompoundTag();
            var routeValues=values.copy();
            var points=new ListTag();
            if(CenterView.visiblePoint(actor,p.source().point())&&CenterView.visiblePoint(actor,p.destination().point())){
                routeValues.putString("SourcePoint",p.source().point().toString());
                routeValues.putString("DestinationPoint",p.destination().point().toString());
                mapRequest.put("MapRoute",routeValues);
                for(UUID id:List.of(p.source().point(),p.destination().point()))CenterView.option(points,id.toString(),"");
                t.put("MapPreview",CargoMapView.snapshot(actor,mapRequest,points));
            }
            t.put("MapValues",routeValues);
        }t.putLong("CarrierCost",p.route().price());t.putLong("Tolls",0);var checks=new ListTag();for(String code:List.of("permissions","stock","receiver","rail","train"))check(checks,code,"READY","");check(checks,"funds",EconomyManager.get(actor.serverLevel()).accounts().balance(p.payer())>=t.getLong("Total")?"READY":"BLOCKED","delivery_payer_denied");if(trip.getBoolean("RegularEtaUnknown"))check(checks,"regular_eta_unknown","WARNING","");t.put("Checks",checks);return t;}
    public static void confirm(ServerPlayer actor,CompoundTag request,boolean purchase){
        var economy = EconomyManager.get(actor.serverLevel());
        var book = economy.cargo();
        economy.roadTolls().captureLegacy(book.orders());
        UUID orderId = UUID.nameUUIDFromBytes((actor.getUUID() + "/" + request.getUUID("Request")).getBytes(StandardCharsets.UTF_8));
        var previous = book.order(orderId).orElse(null);
        if (previous != null) {
            var shipment = CargoShipmentRegistry.get(actor.getServer()).find(orderId).orElse(null);
            var values = request.getCompound("Values");
            if (shipment == null || !actor.getUUID().equals(shipment.creator())
                    || !previous.payer().equals(CenterOperations.owner(values.getString("Owner")))
                    || previous.quantity() != CenterOperations.number(values, "Quantity")
                    || !shipment.destinationWarehouse().equals(CenterOperations.id(values, "Destination"))
                    || shipment.pickup() != "true".equals(values.getString("Pickup"))
                    || !Objects.equals(previous.offer(), purchase ? request.getUUID("Selected") : null)
                    || !purchase && !shipment.sourceWarehouse().equals(request.getUUID("Selected")))
                throw new IllegalArgumentException("delivery_quote_changed");
            return;
        }
        var frozen = QUOTES.get(actor);
        if (frozen == null) throw new IllegalArgumentException("delivery_quote_expired");
        var expected = frozen.prepared();
        if(!request.hasUUID("QuoteToken")||!expected.token().equals(request.getUUID("QuoteToken"))||expected.expires()<actor.serverLevel().getGameTime())throw new IllegalArgumentException("delivery_quote_expired");
        var current=prepare(actor,request.getUUID("Selected"),purchase,request.getCompound("Values"));
        var fresh = Quote.capture(actor.getServer(), current);
        if (!expected.payer().equals(current.payer()) || !expected.seller().equals(current.seller())
                || !frozen.recipient().equals(fresh.recipient()) || !Objects.equals(frozen.inventory(), fresh.inventory())
                || !Objects.equals(expected.offer(), current.offer()) || !expected.source().equals(current.source())
                || !expected.destination().equals(current.destination())
                || !ItemStack.isSameItemSameComponents(expected.item(), current.item())
                || expected.quantity() != current.quantity() || expected.goods() != current.goods()
                || !expected.fees().equals(current.fees()) || !expected.route().equals(current.route()))
            throw new IllegalArgumentException("delivery_quote_changed");
        book.reserve(orderId,expected.payer(),expected.seller(),orderId,expected.offer(),expected.quantity(),expected.goods(),expected.fees());
        try {
            var server = actor.getServer();
            var route = expected.route();
            configureDispatch(server, orderId, route);
            if (route.fleet()) {
                var trip = route.trip();
                economy.roadTolls().reserveTrip(orderId, expected.payer(), trip.getLong("Tolls"), trip);
            }
            var shipment = CargoShipmentRegistry.get(server).create(server, orderId, actor.getUUID(),
                    expected.payer(), expected.source(), expected.destination(), expected.item(), expected.quantity(), route);
            prepareDispatch(server, shipment);
        }
        catch(RuntimeException invalid){book.refundUnattempted(orderId);EconomyManager.get(actor.serverLevel()).roadTolls().finishTrip(orderId);throw invalid;}
        QUOTES.remove(actor);
    }
    private static CompoundTag fleetQuote(ServerPlayer actor,Prepared p,CompoundTag values){var trip=p.route().trip();var t=new CompoundTag();if(trip.contains("Counter"))t.put("Counter",trip.getCompound("Counter"));t.putUUID("Token",p.token());t.putLong("Goods",p.goods());t.putLong("CarrierCost",trip.getLong("CarrierCost"));t.putLong("Tolls",trip.getLong("Tolls"));t.putLong("Transport",p.route().price());t.putLong("Total",Math.addExact(p.goods(),p.route().price()));t.putDouble("Distance",trip.getDouble("Distance"));t.putLong("EtaSeconds",trip.getLong("EtaSeconds"));t.putInt("Cycles",trip.getInt("Cycles"));t.putString("Source",p.source().name());t.putString("Destination",p.destination().name());t.putInt("Quantity",p.quantity());t.put("MapPreview",PublicFleetRegistry.map(actor.getServer(),trip));t.put("MapValues",values.copy());t.put("FrozenTrip",trip);t.putUUID("Train",trip.getUUID("Train"));t.putString("TrainName",PublicFleetRegistry.get(actor.getServer()).service(trip.getUUID("Train")).map(PublicFleetRegistry.Service::name).orElse(""));t.putString("CarrierName",OwnerRef.load(trip.getCompound("Carrier")).name(actor.getServer()));var routes=new ListTag();for(String phase:new TreeSet<>(trip.getCompound("Phases").getAllKeys())){var v=new CompoundTag();var phaseData=trip.getCompound("Phases").getCompound(phase);var path=RailRoutes.Path.load(phaseData.getCompound("Path"));var meter=RailRoutes.Path.load(phaseData.getCompound(phaseData.contains("MeterPath")?"MeterPath":"Path"));v.putString("Name",phase);v.putString("Phase",phase);v.putDouble("Distance",path.distance());v.putLong("Price",EconomyManager.get(actor.serverLevel()).roadTolls().estimate(meter.spans(),p.payer()));v.putString("Carrier",OwnerRef.load(trip.getCompound("Carrier")).name(actor.getServer()));routes.add(v);}t.put("Route",routes);var checks=new ListTag();for(String code:List.of("permissions","stock","receiver","rail","train","approach","return","funds")){var check=new CompoundTag();check.putString("Code",code);boolean funds=code.equals("funds")&&EconomyManager.get(actor.serverLevel()).accounts().balance(p.payer())<t.getLong("Total");check.putString("Status",funds?"BLOCKED":"READY");check.putString("MessageKey","gui.createcityexpansioncore.logistics.check."+code);check.putString("Detail",funds?Long.toString(t.getLong("Total")):"");checks.add(check);}if(trip.getBoolean("SearchLimited"))check(checks,"search_limited","WARNING","");if(trip.getBoolean("RegularEtaUnknown"))check(checks,"regular_eta_unknown","WARNING","");t.put("Checks",checks);return t;}
    private static CompoundTag blockedQuote(ServerPlayer actor, UUID selected, boolean purchase,
                                            CompoundTag values, String problem) {
        var result = new CompoundTag();
        result.putString("Status", "BLOCKED");
        var checks = new ListTag();
        result.put("Checks", checks);
        // Report the failing prerequisite. Re-running stock scans or pathfinding here can yield
        // unrelated errors (in particular, a local pickup has no stations or train).
        String failed = switch (problem) {
            case "delivery_offer_denied", "delivery_source_denied", "delivery_payer_denied" -> "permissions";
            case "delivery_same_warehouse", "delivery_receiver_unavailable", "pickup_closed",
                    "pickup_receiver_unavailable" -> "receiver";
            case "delivery_route_unavailable", "schedule_disconnected" -> "rail";
            default -> "stock";
        };
        if ("rail".equals(failed) || Set.of("delivery_stock_unavailable", "delivery_quantity_invalid",
                "delivery_offer_changed").contains(problem) && !values.getString("Destination").isBlank()) {
            var server = actor.getServer();
            var registry = CargoWarehouseRegistry.get(server);
            var offer = purchase ? EconomyManager.get(actor.serverLevel()).cargo().offer(selected).orElse(null) : null;
            var source = purchase && offer == null ? null : registry.find(purchase ? offer.warehouse() : selected).orElse(null);
            CargoWarehouseRegistry.Warehouse destination = null;
            try {
                destination = registry.find(CenterOperations.id(values, "Destination")).orElse(null);
            } catch (IllegalArgumentException ignored) {
                // Invalid input may also reference an offer that no longer exists.
            }
            if (source != null && destination != null && (purchase || CargoWarehouseRegistry.permits(actor, source))
                    && (CargoWarehouseRegistry.permits(actor, destination)
                        || (purchase && registry.publishedPickup(destination.id())))) {
                result.putBoolean("Local", source.point().equals(destination.point()));
                result.putString("Source", source.name());
                result.putString("Destination", destination.name());
            }
        }
        check(checks, failed, "BLOCKED", problem);
        return result;
    }
    private static void check(ListTag list,String code,String status,String detail){var t=new CompoundTag();t.putString("Code",code);t.putString("Status",status);t.putString("MessageKey","gui.createcityexpansioncore.logistics.check."+code);t.putString("Detail",detail);t.putString("ActionKey","gui.createcityexpansioncore.logistics.check.fix");list.add(t);}
    static int outstanding(MinecraftServer server, CargoShipmentRegistry.Shipment shipment) {
        if (shipment.stage() == CargoShipmentRegistry.Stage.COMPLETED || shipment.stage() == CargoShipmentRegistry.Stage.CANCELLED) return 0;
        var order = EconomyManager.get(server.overworld()).cargo().order(shipment.id()).orElse(null);
        if (order == null || order.state() == CargoCommerceBook.State.REFUNDED || order.state() == CargoCommerceBook.State.CANCELLED) return 0;
        return Math.max(0, shipment.quantity() - shipment.packaged());
    }

    public static int available(MinecraftServer server, CargoWarehouseRegistry.Warehouse warehouse, ItemStack item) {
        MasterCityTradeService.ensureSourceReady(server, warehouse);
        var ticker = CargoWarehouseRegistry.ticker(server, warehouse);
        if (ticker == null || !CargoWarehouseRegistry.nativeAuthorized(server, warehouse)) return 0;
        long count = ticker.getAccurateSummary().getCountOf(item);
        for (var shipment : CargoShipmentRegistry.get(server).active()) {
            if (shipment.sourceWarehouse().equals(warehouse.id()) && shipment.matchesItem(item))
                count -= outstanding(server, shipment);
        }
        count -= MasterStoreDelivery.reserved(server,warehouse,item);
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, count));
    }
    static List<CargoCommerceBook.Fee> fees(MinecraftServer server, CargoRoutePlanner.Route route) {
        if (route.legs().isEmpty()) return List.of();
        var carrier = route.fleet() ? route.fleetCarrier() : null;
        var fees = new ArrayList<CargoCommerceBook.Fee>(route.legs().size());
        for (int i = 0; i < route.legs().size(); i++) {
            var leg = route.legs().get(i);
            var recipient = carrier != null ? carrier : CargoLineRegistry.access(server,
                    CargoLineRegistry.get(server).find(leg.line()).orElseThrow()).owner();
            fees.add(new CargoCommerceBook.Fee(leg.line(), i, recipient, leg.tariff()));
        }
        return List.copyOf(fees);
    }
    static void prepareDispatch(MinecraftServer s,CargoShipmentRegistry.Shipment shipment) {
        if (shipment.fleet()) PublicFleetRegistry.get(s).prepare(s,shipment);
        else CargoCharters.get(s).prepare(s,shipment);
    }
    static void configureDispatch(MinecraftServer server, UUID order, CargoRoutePlanner.Route route) {
        var amounts = route.carrierPhases();
        if (!amounts.isEmpty()) EconomyManager.get(server.overworld()).cargo().configureCarrier(order, amounts);
    }
    /** Trusted server caller authorizes payer; all offer/native stock/receiver/dispatch constraints remain live. */
    public static UUID purchase(MinecraftServer s,UUID requestId,OwnerRef payer,UUID offerId,UUID destinationWarehouse,int quantity){
        return purchase(s,requestId,payer,offerId,destinationWarehouse,quantity,null);
    }
    public static UUID purchase(MinecraftServer s,UUID requestId,OwnerRef payer,UUID offerId,UUID destinationWarehouse,int quantity,CargoRoutePlanner.Route expectedRoute){
        var book=EconomyManager.get(s.overworld()).cargo();EconomyManager.get(s.overworld()).roadTolls().captureLegacy(book.orders());var old=book.order(requestId).orElse(null);if(old!=null){if(!old.payer().equals(payer)||!Objects.equals(old.offer(),offerId)||old.quantity()!=quantity)throw new IllegalArgumentException("Order identity conflict");return requestId;}
        var offer=book.offer(offerId).orElseThrow();var source=CargoWarehouseRegistry.get(s).find(offer.warehouse()).orElseThrow();var destination=CargoWarehouseRegistry.get(s).find(destinationWarehouse).orElseThrow();var item=ItemStack.parseOptional(s.registryAccess(),offer.item());
        requireDistinctWarehouses(source, destination);
        if (MasterCityCatalog.prohibited(item)) throw new IllegalArgumentException("master_item_forbidden");
        MasterStore.requireRail(s,source,destination,payer);
        if(!offer.active()||quantity<1||quantity>4096||quantity>offer.remaining()||item.isEmpty()||!offer.owner().equals(CargoWarehouseRegistry.access(s,source).owner())||!CargoOwners.permits(s,payer,CargoOwners.get(s).access("offer/"+offerId,offer.creator(),CargoTrainRegistry.AccessMode.PUBLIC))||CargoWarehouseRegistry.receivingInventory(s,destination)==null||CargoWarehouseRegistry.isPickup(s,CargoWarehouseRegistry.receivingInventory(s,destination))||available(s,source,item)<quantity)throw new IllegalArgumentException("delivery_stock_unavailable");
        var preference = expectedRoute == null ? CargoRoutePlanner.Preference.CHEAPEST : expectedRoute.preference();
        var route=CargoRoutePlanner.plan(s,payer,source.point(),destination.point(),preference,"ANY",quantity,item).orElseThrow(()->new IllegalArgumentException("delivery_route_unavailable"));if(expectedRoute!=null&&!expectedRoute.equals(route))throw new IllegalArgumentException("delivery_quote_changed");long goods=book.goodsPrice(offer,payer,quantity);
        book.reserve(requestId,payer,offer.owner(),requestId,offerId,quantity,goods,fees(s,route));
        try {
            configureDispatch(s, requestId, route);
            if (route.fleet()) {
                var trip = route.trip();
                EconomyManager.get(s.overworld()).roadTolls().reserveTrip(requestId, payer, trip.getLong("Tolls"), trip);
            }
            var shipment = CargoShipmentRegistry.get(s).create(s, requestId, offer.creator(), payer, source, destination,
                    item, quantity, route);
            prepareDispatch(s, shipment);
        }
        catch(RuntimeException invalid){book.refundUnattempted(requestId);EconomyManager.get(s.overworld()).roadTolls().finishTrip(requestId);throw invalid;}return requestId;
    }
    public static CompoundTag routeQuote(ServerPlayer actor,OwnerRef payer,CargoWarehouseRegistry.Warehouse source,CargoWarehouseRegistry.Warehouse destination,ItemStack item,int quantity,long goods,CargoRoutePlanner.Route route){var prepared=new Prepared(UUID.randomUUID(),actor.serverLevel().getGameTime()+1200,payer,CargoWarehouseRegistry.access(actor.getServer(),source).owner(),null,source,destination,item,quantity,goods,route,fees(actor.getServer(),route));if(route.fleet())return fleetQuote(actor,prepared,new CompoundTag());var result=new CompoundTag();result.putLong("Goods",goods);result.putLong("CarrierCost",route.price());result.putLong("Tolls",0);result.putLong("Transport",route.price());result.putLong("Total",Math.addExact(goods,route.price()));result.putString("Source",source.name());result.putString("Destination",destination.name());result.putInt("Quantity",quantity);
        if(source.point().equals(destination.point()))result.putBoolean("Local",true);
        else if(CenterView.visiblePoint(actor,source.point())&&CenterView.visiblePoint(actor,destination.point())){
            var map=new CompoundTag();var values=new CompoundTag();
            values.putString("SourcePoint",source.point().toString());
            values.putString("DestinationPoint",destination.point().toString());
            values.putString("Preference","CHEAPEST");map.put("MapRoute",values);
            var points=new ListTag();
            for(UUID point:List.of(source.point(),destination.point()))CenterView.option(points,point.toString(),"");
            result.put("MapPreview",CargoMapView.snapshot(actor,map,points));
        }
        result.put("Checks",new ListTag());return result;}
    public static void cancel(ServerPlayer actor,UUID shipmentId){
        var registry=CargoShipmentRegistry.get(actor.getServer());var shipment=registry.find(shipmentId).orElseThrow();
        var book=EconomyManager.get(actor.getServer().overworld()).cargo();var order=book.order(shipmentId).orElseThrow();
        boolean permitted=actor.hasPermissions(2)||order.payer().manages(actor.getServer(),actor.getUUID());
        if(!permitted)throw new IllegalArgumentException("shipment_cancel_denied");
        // A shared physical charter cannot be recalled by cancelling only its fare-bearing consignment.
        if (shipment.trip().contains("BasketShipments")) throw new IllegalArgumentException("shipment_not_cancellable");
        if(order.state()==CargoCommerceBook.State.CANCELLING){registry.requestCancellation(shipmentId);return;}
        if((order.state()==CargoCommerceBook.State.REFUNDED||order.state()==CargoCommerceBook.State.CANCELLED)&&shipment.stage()==CargoShipmentRegistry.Stage.CANCELLED)return;
        if(!shipment.canCancel(order,permitted))throw new IllegalArgumentException("shipment_not_cancellable");
        if(ShipmentCancellation.immediateRefund(order,shipment.stage(),shipment.packagingClaimed(),shipment.parcelCount())){
            if(!book.refundUnattempted(order.id()))throw new IllegalArgumentException("shipment_refund_unavailable");
            registry.cancelled(shipmentId);
        }else{
            if(!book.requestCancellation(order.id()))throw new IllegalArgumentException("shipment_not_cancellable");
            registry.requestCancellation(shipmentId);
        }
    }
    public static void publish(ServerPlayer actor, UUID warehouseId, CompoundTag values, UUID nonce) {
        var server = actor.getServer();
        var warehouse = CargoWarehouseRegistry.get(server).find(warehouseId).orElseThrow();
        if (!CargoWarehouseRegistry.manages(actor, warehouse)) throw new IllegalArgumentException("setup_permission");
        var owner = CargoWarehouseRegistry.access(server, warehouse).owner();
        CargoTrainRegistry.AccessMode mode;
        try {
            mode = CargoTrainRegistry.AccessMode.valueOf(values.getString("Access"));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("setup_permission", invalid);
        }
        var access = new CargoOwners.Access(owner, mode, Set.of(), Set.of());
        var type = stockChoice(actor, warehouse, values.getString("Stock"));
        long price = CenterOperations.number(values, "Price");
        if (MasterCityCatalog.prohibited(type)) throw new IllegalArgumentException("master_item_forbidden");
        MasterCityTradeService.validateCitySale(server, warehouse, type, price);
        var book = EconomyManager.get(actor.serverLevel()).cargo();
        var owners = CargoOwners.get(server);
        var offer = book.publish(nonce, actor.getUUID(), owner, warehouseId, (CompoundTag) type.save(actor.registryAccess()),
                type.getHoverName().getString(), Math.toIntExact(CenterOperations.number(values, "Quantity")), price);
        if (!owners.change(server, actor.getUUID(), "offer/" + offer.id(), actor.getUUID(),
                CargoTrainRegistry.AccessMode.PUBLIC, access)) {
            book.close(offer.id());
            throw new IllegalArgumentException("setup_permission");
        }
    }
    private static ServerPlayer operator(MinecraftServer s,CargoWarehouseRegistry.Warehouse w){var ticker=CargoWarehouseRegistry.ticker(s,w);if(ticker==null)return null;return s.getPlayerList().getPlayers().stream().filter(p->CargoWarehouseRegistry.manages(p,w)&&ticker.behaviour.mayInteract(p)).findFirst().orElse(null);}
    /** Reconcile independently saved financial and physical receipts without dispatching or paying again. */
    static boolean reconcileOrder(CargoCommerceBook book, RailTollBook tolls, CargoShipmentRegistry registry,
                                  CargoCommerceBook.Order order, CargoShipmentRegistry.Shipment shipment) {
        if (order.state() == CargoCommerceBook.State.SETTLED) {
            if (shipment.stage() == CargoShipmentRegistry.Stage.DELIVERED
                    && order.quantity() == shipment.quantity() && shipment.physicalComplete()) {
                registry.completed(shipment.id());
            }
            if (shipment.stage() == CargoShipmentRegistry.Stage.COMPLETED) book.checkedTerminal(order.id());
            return true;
        }
        if (order.state() == CargoCommerceBook.State.CANCELLED) {
            if (shipment.stage() != CargoShipmentRegistry.Stage.CANCELLED && shipment.cancellationResolved()) {
                registry.cancellationCompleted(shipment.id());
            }
            if (shipment.stage() == CargoShipmentRegistry.Stage.CANCELLED) book.checkedTerminal(order.id());
            return true;
        }
        if (order.state() == CargoCommerceBook.State.REFUNDED) {
            // A half-save can lose the fleet job that normally refunds the remaining toll budget.
            tolls.finishTrip(order.id());
            if (shipment.stage() != CargoShipmentRegistry.Stage.CANCELLED
                    && (shipment.closedBeforeDispatch() || (shipment.stage() == CargoShipmentRegistry.Stage.REQUESTED
                    && !shipment.packagingClaimed() && shipment.parcelCount() == 0))) {
                registry.cancelled(shipment.id());
            }
            if (shipment.stage() == CargoShipmentRegistry.Stage.CANCELLED && tolls.tripClosed(order.id())) book.checkedTerminal(order.id());
            return true;
        }
        if (book.refundRejectedShipment(shipment)) {
            registry.cancelled(shipment.id());
            return true;
        }
        return false;
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){var server=event.getServer();if(server.overworld().getGameTime()%20!=0)return;var registry=CargoShipmentRegistry.get(server);registry.reconcile(server);CargoCharters.get(server).tick(server);PublicFleetRegistry.get(server).tick(server);var economy=EconomyManager.get(server.overworld());var book=economy.cargo();int budget=4;
        for(var order:book.ordersToCheck()){
            var shipment = registry.find(order.shipment()).orElse(null);
            if (shipment == null) {
                // Dispatch setup can fail after debiting escrow but before a physical record exists.
                if (order.state() == CargoCommerceBook.State.REFUNDED && economy.roadTolls().finishTrip(order.id()))
                    book.checkedTerminal(order.id());
                continue;
            }
            if (reconcileOrder(book, economy.roadTolls(), registry, order, shipment)) continue;
            if ((order.state() == CargoCommerceBook.State.HELD || order.state() == CargoCommerceBook.State.ATTEMPTED)
                    && shipment.stage() != CargoShipmentRegistry.Stage.BLOCKED && shipment.stage() != CargoShipmentRegistry.Stage.CANCELLED) {
                try {
                    prepareDispatch(server, shipment);
                } catch (RuntimeException invalid) {
                    if (order.state() == CargoCommerceBook.State.HELD) registry.rejectBeforeDispatch(shipment, "charter_dispatch_blocked");
                    else registry.blocked(shipment.id(), "charter_dispatch_blocked");
                    continue;
                }
            }
            if(shipment.cancellationRequested()&&order.state()!=CargoCommerceBook.State.CANCELLING){book.requestCancellation(order.id());continue;}
            if(order.state()==CargoCommerceBook.State.CANCELLING){
                registry.requestCancellation(shipment.id());
                if (!shipment.cancellationResolved() && order.seller().available(server)
                        && (shipment.delivered()==0 || shipment.receivingOwnerValid(server))) {
                    boolean retry = book.payoutBackupFailed();
                    if (retry && server.overworld().getGameTime()%200!=0) continue;
                    try {
                        book.payPartial(order.id(),shipment.delivered(),shipment.recovered(),
                                () -> com.example.examplemod.cargo.CargoCheckpoint.backupBeforePartialPayout(server,economy));
                    } catch (java.io.UncheckedIOException failed) {
                        if (!retry) com.mojang.logging.LogUtils.getLogger().error("Cannot back up economy before partial payout",failed);
                    }
                }
                if(order.seller().available(server)&&order.fees().stream().allMatch(f->f.recipient().available(server))
                        &&(shipment.delivered()==0||shipment.receivingOwnerValid(server))&&shipment.cancellationResolved()
                        &&(!shipment.fleet()||PublicFleetRegistry.get(server).complete(shipment.id()))&&book.settleCancellation(order.id(),shipment.delivered(),shipment.recovered(),shipment::hopUnits))registry.cancellationCompleted(shipment.id());
                continue;
            }
            if(shipment.fleet()&&shipment.receivingOwnerValid(server)&&shipment.physicalComplete())book.settleGoods(order.id(),true);
            if(order.seller().available(server)&&order.fees().stream().allMatch(f->f.recipient().available(server))&&shipment.receivingOwnerValid(server)&&shipment.physicalComplete()&&(!shipment.fleet()||PublicFleetRegistry.get(server).complete(shipment.id()))&&book.settle(order.id(),true,shipment::hopComplete)){
                registry.completed(shipment.id());
                com.example.examplemod.auth.GameplayTelemetry.settled(server,order,shipment);
            }
            if(order.state()!=CargoCommerceBook.State.HELD||budget<=0||shipment.stage()!=CargoShipmentRegistry.Stage.REQUESTED)continue;
            var warehouse=CargoWarehouseRegistry.get(server).find(shipment.sourceWarehouse()).orElse(null);if(warehouse==null)continue;var ticker=CargoWarehouseRegistry.ticker(server,warehouse);if(ticker==null||!CargoWarehouseRegistry.nativeAuthorized(server,warehouse))continue;
            var seller = economy.accounts().saleRecipient(order.offer(),CargoWarehouseRegistry.access(server,warehouse).owner());
            if(!(order.seller().equals(seller) || MasterStoreDelivery.owns(economy.masterTrade(),order,warehouse,seller))
                    || !shipment.receivingOwnerValid(server)){registry.rejectBeforeDispatch(shipment,"Warehouse ownership changed before packaging");book.block(order.id(),"Ownership changed");continue;}
            if (!shipment.receiverIntact(server)) {
                registry.rejectBeforeDispatch(shipment, "delivery_receiver_unavailable");
                book.block(order.id(), "delivery_receiver_unavailable");
                continue;
            }
            try{MasterCityTradeService.ensureSourceReady(server,warehouse);}catch(IllegalArgumentException pending){registry.rejectBeforeDispatch(shipment,pending.getMessage());book.block(order.id(),pending.getMessage());continue;}if(ticker.shipmentStock(server,warehouse.id(),shipment.id())<shipment.quantity())continue;
            if(!(shipment.fleet()?PublicFleetRegistry.get(server).prepared(server,shipment):CargoCharters.get(server).prepared(server,shipment)))continue;
            if(!book.markAttempted(order.id()))continue;budget--;
            try{var result=ticker.requestShipment(server,warehouse.id(),shipment.id());if(result!=CargoTickerBlockEntity.RequestResult.DISPATCH_ATTEMPTED){registry.blocked(shipment.id(),result.name());book.block(order.id(),result.name());}}
            catch(RuntimeException failed){registry.blocked(shipment.id(),"Create request interrupted; no automatic retry");book.block(order.id(),"Create request interrupted");}
        }
    }
}
