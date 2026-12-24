package com.example.examplemod.cargo.center;

import com.example.examplemod.economy.EconomyManager;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

import static com.example.examplemod.cargo.center.MasterCityTradeService.*;
import static com.example.examplemod.cargo.center.MasterStoreBook.*;

/** Authenticated server endpoint for the master-city catalogue. Clients never supply stacks, fares or prices. */
public final class MasterStore {
    private MasterStore() {}
    record Quote(UUID token,long expires,CompoundTag basket,List<CargoRoutePlanner.Route> routes) {}
    private static final Map<ServerPlayer,Quote> quotes = new WeakHashMap<>();

    /** Link only the buyer's visible counter rows. The legacy Order field identifies a shipment. */
    public static void linkPickupOrders(ServerPlayer buyer, ListTag rows) {
        linkPickupOrders(buyer.getUUID(), book(buyer.serverLevel().getServer()).store.orders.values(), rows);
    }

    static void linkPickupOrders(UUID buyer, Collection<CompoundTag> orders, ListTag rows) {
        var parcels = new HashMap<UUID,List<CompoundTag>>();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompound(i);
            parcels.computeIfAbsent(row.getUUID("Order"), ignored -> new ArrayList<>()).add(row);
        }
        for (var order : orders) {
            if (!order.getBoolean("Pickup") || !buyer.equals(order.getUUID("Buyer"))) continue;
            for (Tag raw : legs(order)) {
                var matching = parcels.remove(((CompoundTag)raw).getUUID("Shipment"));
                if (matching != null) for (var row : matching) row.putUUID("StoreOrder", order.getUUID("Id"));
            }
            if (parcels.isEmpty()) break;
        }
    }

    public static CompoundTag handle(ServerPlayer actor,CompoundTag request) {
        var reply = new CompoundTag();
        reply.putString("Section","master_store");
        if (!request.hasUUID("Request")) { reply.putString("Result","master_cart_invalid"); return reply; }
        reply.putUUID("Request",request.getUUID("Request"));
        var server = actor.serverLevel().getServer();
        clock(server);
        var b = book(server);
        var payer = OwnerRef.player(actor.getUUID());
        var economy = EconomyManager.get(server.overworld());
        try {
            switch (request.getString("Action")) {
                case "STORE_VIEW" -> {
                    MasterStorePrices.list(server,b,request,reply);
                    destinations(actor,reply);
                    if (b.binding() != null)
                        reply.putString("CityName",new OwnerRef(OwnerRef.Kind.CITY,b.binding().city()).name(server));
                    reply.putBoolean("Enabled",b.enabled());
                }
                case "STORE_QUOTE" -> {
                    quotes.remove(actor);
                    var quote = prepare(actor,request,reply);
                    quotes.put(actor,quote);
                    reply.putUUID("Token",quote.token());
                }
                case "STORE_BUY" -> buy(actor,request,reply);
                case "STORE_ORDERS" -> MasterStoreDelivery.list(server,actor.getUUID(),request,reply);
                case "STORE_CANCEL" -> {
                    if (!request.getBoolean("Confirmed") || !request.hasUUID("OrderId"))
                        throw new IllegalArgumentException("master_order_unknown");
                    MasterStoreDelivery.cancel(actor,request.getUUID("OrderId"));
                }
                default -> throw new IllegalArgumentException("master_cart_invalid");
            }
            reply.putString("Result","ok");
        } catch (IllegalArgumentException | NoSuchElementException | ArithmeticException problem) {
            reply.putString("Result",Objects.toString(problem.getMessage(),"master_cart_invalid"));
        }
        reply.putLong("Balance",economy.accounts().balance(payer));
        return reply;
    }

    static void requireRail(MinecraftServer s,CargoWarehouseRegistry.Warehouse source,
                            CargoWarehouseRegistry.Warehouse destination,OwnerRef payer) {
        var binding = book(s).binding();
        if (binding == null) return;
        var city = new OwnerRef(OwnerRef.Kind.CITY,binding.city());
        if ((payer.equals(MasterCityTradeService.payer()) || city.equals(CargoWarehouseRegistry.access(s,source).owner()))
                && source.point().equals(destination.point())) throw new IllegalArgumentException("master_only_rail");
    }

    private static void destinations(ServerPlayer actor,CompoundTag reply) {
        var s = actor.serverLevel().getServer();
        var registry = CargoWarehouseRegistry.get(s);
        var warehouses = new ListTag();
        var pickups = new ListTag();
        var binding = book(s).binding();
        for (var w : registry.all().stream().sorted(Comparator.comparing(CargoWarehouseRegistry.Warehouse::name)
                .thenComparing(CargoWarehouseRegistry.Warehouse::id)).toList()) {
            boolean pickup = registry.publishedPickup(w.id());
            if (w.receiver() == null || !pickup && !CargoWarehouseRegistry.permits(actor,w)) continue;
            var target = CargoWarehouseRegistry.receivingInventory(s,w);
            boolean valid = target != null && pickup == CargoWarehouseRegistry.isPickup(s,target);
            if (pickup && valid) registry.rememberPickupLocation(w.id(),target);
            var row = new CompoundTag();
            var owner = CargoWarehouseRegistry.access(s,w).owner();
            row.putString("Value",w.id().toString()); row.putString("Name",w.name());
            row.putString("Owner",owner.name(s)); row.putString("Shop",owner.kind()+"/"+owner.id());
            row.putBoolean("Unavailable",!valid || binding != null && binding.point().equals(w.point()));
            var location = pickup ? registry.pickupLocation(w) : w.receiver();
            if (location != null) row.put("Location",location.save());
            var rows = pickup ? pickups : warehouses;
            if (rows.size() < 256) rows.add(row);
        }
        reply.put("Warehouses",warehouses); reply.put("PickupPoints",pickups);
    }

    private static Quote prepare(ServerPlayer actor,CompoundTag request,CompoundTag reply) {
        var s = actor.serverLevel().getServer();
        var b = book(s);
        if (!b.enabled()) throw new IllegalArgumentException("master_paused");
        var lines = request.getList("Cart",Tag.TAG_COMPOUND);
        if (lines.isEmpty() || lines.size() > MAX_LINES) throw new IllegalArgumentException("master_cart_invalid");
        if (request.getBoolean("Air")) return MasterAirdrop.quote(actor,lines,reply);
        var source = warehouse(s);
        buffer(s);
        var registry = CargoWarehouseRegistry.get(s);
        var target = registry.find(UUID.fromString(request.getString("Destination")))
                .orElseThrow(() -> new IllegalArgumentException("delivery_receiver_unavailable"));
        var inventory = CargoWarehouseRegistry.receivingInventory(s,target);
        boolean pickup = request.getBoolean("Pickup");
        if (inventory == null || pickup != CargoWarehouseRegistry.isPickup(s,inventory)
                || (pickup ? !registry.publishedPickup(target.id()) : !CargoWarehouseRegistry.permits(actor,target)))
            throw new IllegalArgumentException("delivery_receiver_unavailable");
        if (source.point().equals(target.point())) throw new IllegalArgumentException("master_only_rail");
        var payer = OwnerRef.player(actor.getUUID());
        var order = new CompoundTag();
        order.putUUID("Buyer",actor.getUUID()); order.putUUID("Source",source.id()); order.putUUID("Target",target.id());
        order.putUUID("City",b.binding().city()); order.putUUID("Buffer",b.binding().bufferInstance());
        order.put("Receiver",target.receiver().save()); order.put("Inventory",inventory.save());
        order.put("Owner",CargoWarehouseRegistry.access(s,target).owner().save());
        order.putString("Destination",target.name()); order.putBoolean("Pickup",pickup);
        var cart = new ListTag();
        var trips = new ListTag();
        var routes = new ArrayList<CargoRoutePlanner.Route>();
        var rules = MasterStorePrices.rules(b);
        var names = new LinkedHashSet<String>();
        var seen = new HashSet<String>();
        long goods = 0, transport = 0, tolls = 0, eta = 0;
        var rows = new ListTag();
        for (Tag raw : lines) {
            var line = (CompoundTag)raw;
            String id = line.getString("Id");
            int quantity = line.getInt("Quantity");
            if (quantity < 1 || quantity > 4096 || !seen.add(id)) throw new IllegalArgumentException("master_cart_invalid");
            var product = MasterCityCatalog.find(s,id);
            if (product == null || MasterCityCatalog.prohibited(product.stack())) throw new IllegalArgumentException("master_item_forbidden");
            var policy = rules.get(id);
            var rate = MasterStorePrices.quote(b,product,policy);
            var item = product.stack();
            long price = rate.ask();
            goods = Math.addExact(goods,Math.multiplyExact(price,quantity));
            int stock = Math.min(quantity,MasterStoreDelivery.free(s,source,item));
            if (quantity-stock > b.importRoom(policy,id)) throw new IllegalArgumentException("master_item_quota");
            var row = new CompoundTag();
            row.putString("Id",id); row.putString("Name",product.name()); row.putLong("Price",price); row.putInt("Quantity",quantity);
            cart.add(row.copy());
            row.putInt("Stock",stock); row.putInt("Import",quantity-stock); rows.add(row);
            int left = quantity;
            while (left > 0) {
                if (trips.size() >= MAX_TRIPS) throw new IllegalArgumentException("master_transaction_limit");
                int units = Math.min(left,buffer(s).buffer().getSlots()*item.getMaxStackSize());
                var route = CargoRoutePlanner.plan(s,payer,source.point(),target.point(),
                        CargoRoutePlanner.Preference.CHEAPEST,"CHARTER",units,item)
                        .filter(r -> r.trip().getBoolean("Fleet")).orElseThrow(() -> new IllegalArgumentException("delivery_route_unavailable"));
                var plan = route.trip();
                if (pickup) {
                    plan.putBoolean("Pickup",true); plan.put("Counter",inventory.save());
                    route = new CargoRoutePlanner.Route(route.legs(),route.price(),plan);
                }
                routes.add(route);
                var part = new CompoundTag();
                part.putString("Id",id); part.putInt("Quantity",units); part.putLong("Price",price);
                part.put("Item",item.save(s.registryAccess())); trips.add(part);
                names.add(PublicFleetRegistry.get(s).service(plan.getUUID("Train")).orElseThrow().name());
                transport = Math.addExact(transport,route.price());
                tolls = Math.addExact(tolls,plan.getLong("Tolls"));
                eta = Math.addExact(eta,plan.getLong("EtaSeconds"));
                left -= units;
            }
        }
        order.put("Cart",cart); order.put("Trips",trips);
        boolean joint = MasterStoreConvoy.fits(s,routes,order);
        if (joint) {
            order.putBoolean("Joint",true);
            transport = routes.getFirst().price();
            tolls = routes.getFirst().trip().getLong("Tolls");
            eta = routes.getFirst().trip().getLong("EtaSeconds");
        }
        long total = Math.addExact(goods,transport);
        if (total > b.maximum()) throw new IllegalArgumentException("master_transaction_limit");
        order.putLong("Total",total);
        reply.put("Rows",rows); reply.putLong("Goods",goods); reply.putLong("Transport",transport);
        reply.putLong("Tolls",tolls); reply.putLong("Total",total); reply.putLong("EtaSeconds",eta);
        reply.putString("TrainName",String.join(", ",names)); reply.putInt("Trips",joint ? 1 : trips.size());
        return new Quote(UUID.randomUUID(),s.overworld().getGameTime()+1200,order,List.copyOf(routes));
    }

    private static void buy(ServerPlayer actor,CompoundTag request,CompoundTag reply) {
        if (!request.getBoolean("Confirmed") || !request.hasUUID("Token")) throw new IllegalArgumentException("delivery_quote_expired");
        var s = actor.serverLevel().getServer();
        var id = stable("store/"+actor.getUUID()+"/"+request.getUUID("Request"));
        var old = book(s).store.orders.get(id);
        if (old != null) {
            if (!old.getUUID("Token").equals(request.getUUID("Token")) || !old.get("Requested").equals(request.get("Cart"))
                    || old.getBoolean("Air") != request.getBoolean("Air")
                    || (!old.getBoolean("Air") && !old.getUUID("Target").toString().equals(request.getString("Destination")))
                    || old.getBoolean("Pickup") != request.getBoolean("Pickup")) throw new IllegalArgumentException("delivery_quote_changed");
        } else {
            var quote = quotes.remove(actor);
            if (quote == null || !quote.token().equals(request.getUUID("Token")) || quote.expires() < s.overworld().getGameTime())
                throw new IllegalArgumentException("delivery_quote_expired");
            var fresh = prepare(actor,request,new CompoundTag());
            if (!quote.basket().equals(fresh.basket()) || !quote.routes().equals(fresh.routes()))
                throw new IllegalArgumentException("delivery_quote_changed");
            var order = quote.basket();
            order.putUUID("Id",id); order.putUUID("Token",quote.token()); order.putLong("Created",book(s).now());
            order.put("Requested",request.getList("Cart",Tag.TAG_COMPOUND).copy());
            if (order.getBoolean("Air")) MasterAirdrop.reserve(s,order);
            else MasterStoreDelivery.reserve(s,order,quote.routes());
        }
        reply.putUUID("OrderId",id);
    }
}
