package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.economy.EconomyManager;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** Autonomous trade uses physical Create orders; import intentions are persisted before creation. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class MasterCityTradeService {
    private static final ZoneId ZONE=ZoneId.of("Europe/Minsk");
    private record SupplyQuote(UUID token,long expires,UUID contract,CargoWarehouseRegistry.Warehouse source,int quantity,OwnerRef supplier,long goods,CargoRoutePlanner.Route route) {}
    private static final Map<ServerPlayer,SupplyQuote> QUOTES=new WeakHashMap<>();
    private MasterCityTradeService(){}
    public static MasterCityTradeBook book(MinecraftServer s){return EconomyManager.get(s.overworld()).masterTrade();}
    public static OwnerRef payer(){return new OwnerRef(OwnerRef.Kind.FOREIGN_TRADE,MasterCityTradeBook.ACCOUNT_ID);}
    public static void clock(MinecraftServer s){long now=System.currentTimeMillis();book(s).time(now,Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate().toEpochDay());}
    public static CargoWarehouseRegistry.Warehouse warehouse(MinecraftServer s) {
        var b = book(s).binding();
        if (b == null) throw new IllegalArgumentException("master_not_bound");
        var w = CargoWarehouseRegistry.get(s).find(b.warehouse())
                .orElseThrow(() -> new IllegalArgumentException("master_warehouse_missing"));
        var owner = CargoWarehouseRegistry.access(s, w).owner();
        if (owner.kind() != OwnerRef.Kind.CITY || !owner.id().equals(b.city())
                || !w.point().equals(b.point()) || CityManager.get(s.overworld()).getCity(b.city()) == null)
            throw new IllegalArgumentException("master_binding_changed");
        requireCityReceiver(s, w);
        return w;
    }

    private static void requireCityReceiver(MinecraftServer s, CargoWarehouseRegistry.Warehouse warehouse) {
        var destination = CargoWarehouseRegistry.receivingInventory(s, warehouse);
        if (destination == null || CargoWarehouseRegistry.ticker(s, warehouse) == null
                || !CargoWarehouseRegistry.nativeAuthorized(s, warehouse))
            throw new IllegalArgumentException("master_infrastructure_unavailable");
        // A pickup counter holds personal parcels. The foreign trade account cannot collect them.
        if (CargoWarehouseRegistry.isPickup(s, destination))
            throw new IllegalArgumentException("master_pickup_receiver");
    }
    public static int stock(MinecraftServer s,CargoWarehouseRegistry.Warehouse w,ItemStack item){var ticker=CargoWarehouseRegistry.ticker(s,w);return ticker==null?0:Math.max(0,ticker.getAccurateSummary().getCountOf(item));}
    public static boolean pendingImport(MinecraftServer s,UUID warehouse){var b=book(s);return b.binding()!=null&&b.binding().warehouse().equals(warehouse)&&b.imports().stream().anyMatch(i->i.state()==MasterCityTradeBook.ImportState.INTENT||i.state()==MasterCityTradeBook.ImportState.APPLIED||i.state()==MasterCityTradeBook.ImportState.QUARANTINED);}
    public static void ensureSourceReady(MinecraftServer s,CargoWarehouseRegistry.Warehouse w){validateConfirmedImports(s,w);if(pendingImport(s,w.id()))throw new IllegalArgumentException("master_import_reconciliation_required");}
    static boolean needsReceipt(CargoCommerceBook.Offer offer,Collection<CargoCommerceBook.Order> orders,UUID id){return offer!=null&&offer.active()&&offer.remaining()>0||orders.stream().anyMatch(o->id.equals(o.offer())&&o.state()!=CargoCommerceBook.State.SETTLED&&o.state()!=CargoCommerceBook.State.CANCELLED&&o.state()!=CargoCommerceBook.State.REFUNDED);}
    private static Set<UUID> reservedImports(MinecraftServer server, MasterCityTradeBook book) {
        var reserved = new HashSet<UUID>();
        for (var order : EconomyManager.get(server.overworld()).cargo().orders()) {
            if (book.isImportOffer(order.offer()) && order.state() != CargoCommerceBook.State.SETTLED
                    && order.state() != CargoCommerceBook.State.CANCELLED && order.state() != CargoCommerceBook.State.REFUNDED)
                reserved.add(order.offer());
        }
        return reserved;
    }

    private static boolean needsReceipt(CargoCommerceBook commerce, MasterCityTradeBook.ImportBatch batch,
                                        Set<UUID> reserved) {
        if (batch.offer() == null) return false;
        var offer = commerce.offer(batch.offer()).orElse(null);
        return (offer != null && offer.active() && offer.remaining() > 0) || reserved.contains(batch.offer());
    }

    private static void validateConfirmedImports(MinecraftServer s, CargoWarehouseRegistry.Warehouse warehouse) {
        var b = book(s);
        if (b.binding() == null || !warehouse.id().equals(b.binding().warehouse())) return;
        var imports = b.imports();
        if (imports.isEmpty()) return;
        var reserved = reservedImports(s, b);
        var commerce = EconomyManager.get(s.overworld()).cargo();
        for (var batch : imports) {
            if (batch.state() != MasterCityTradeBook.ImportState.CONFIRMED || !needsReceipt(commerce, batch, reserved)) continue;
            var level = s.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, batch.buffer().dimension()));
            if (level == null || !level.hasChunkAt(batch.buffer().pos()))
                throw new IllegalArgumentException("master_buffer_unavailable");
            var target = batch.buffer().loaded(s);
            var receipt = target instanceof MasterCityCustomsBufferBlockEntity be
                    && be.instanceId().equals(b.binding().bufferInstance()) ? be.buffer().receipt(batch.id()) : new CompoundTag();
            if (!MasterCityImportReceipts.matches(receipt, batch.id(), batch.item(), batch.quantity())) {
                commerce.close(batch.offer());
                b.quarantineImport(batch.id(), "master_import_receipt_missing");
                if (target instanceof MasterCityCustomsBufferBlockEntity be)
                    be.buffer().quarantine("master_import_receipt_missing");
                throw new IllegalArgumentException("master_import_receipt_missing");
            }
        }
    }
    public static MasterCityCustomsBufferBlockEntity buffer(MinecraftServer s){var b=book(s).binding();if(b==null||!(b.buffer().loaded(s) instanceof MasterCityCustomsBufferBlockEntity be)||be.isRemoved()||!be.instanceId().equals(b.bufferInstance()))throw new IllegalArgumentException("master_customs_buffer_missing");return be;}
    public static void bind(ServerPlayer actor, UUID city, UUID warehouse) {
        requireOp(actor);
        var s = actor.getServer();
        var reserved = reservedImports(s, book(s));
        var commerce = EconomyManager.get(s.overworld()).cargo();
        if (book(s).imports().stream().anyMatch(i -> needsReceipt(commerce, i, reserved)))
            throw new IllegalArgumentException("master_active_obligations");
        var w = CargoWarehouseRegistry.get(s).find(warehouse)
                .orElseThrow(() -> new IllegalArgumentException("master_warehouse_missing"));
        var owner = CargoWarehouseRegistry.access(s,w).owner();
        if (owner.kind() != OwnerRef.Kind.CITY || !owner.id().equals(city)
                || CityManager.get(s.overworld()).getCity(city) == null)
            throw new IllegalArgumentException("master_warehouse_owner");
        requireCityReceiver(s, w);
        if (!(CargoInfrastructure.lookedAt(actor) instanceof MasterCityCustomsBufferBlockEntity customs))
            throw new IllegalArgumentException("master_look_at_customs_buffer");
        if (customs.buffer().locked()) throw new IllegalArgumentException("master_buffer_full_or_locked");
        book(s).bind(new MasterCityTradeBook.Binding(city, w.point(), w.id(),
                new CargoInfrastructure.Location(actor.level().dimension().location(), customs.getBlockPos()),
                customs.instanceId()), actor.getUUID());
        EconomyManager.get(s.overworld()).setMasterCity(city);
    }
    public static void requireOp(ServerPlayer actor){if(!actor.hasPermissions(2))throw new IllegalArgumentException("master_operator_required");}
    private static final Map<MinecraftServer, MasterCityPriceRound> ROUNDS = new WeakHashMap<>();
    private static final Map<MinecraftServer, Map<UUID,Integer>> SELLER_OFFSETS = new WeakHashMap<>();

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var s = event.getServer();
        long tick = s.overworld().getGameTime();
        if (tick % 4 != 0) return;
        if (tick % 20 == 0) {
            clock(s);
            reconcile(s);
        }
        if (!book(s).enabled()) {
            ROUNDS.remove(s);
            SELLER_OFFSETS.remove(s);
            return;
        }
        try {
            if (tick % 1200 == 0 && !ROUNDS.containsKey(s)) run(s, null);
            else if (ROUNDS.containsKey(s)) advance(s);
        } catch (IllegalArgumentException | NoSuchElementException | ArithmeticException invalid) {
            ROUNDS.remove(s);
            book(s).note(null, "WAIT", Objects.toString(invalid.getMessage(), "infrastructure unavailable"));
        }
    }

    public static void run(MinecraftServer s, UUID actor) {
        clock(s);
        var b = book(s);
        if (!b.enabled()) throw new IllegalArgumentException("master_paused");
        warehouse(s);
        if (!ROUNDS.containsKey(s)) MasterStoreContracts.refresh(s,b);
        // An operator refresh joins the existing sweep; never reset it to the first policy.
        ROUNDS.computeIfAbsent(s, server -> new MasterCityPriceRound(b, EconomyManager.get(s.overworld()).cargo(), actor));
        advance(s);
    }

    private static void advance(MinecraftServer s) {
        var round = ROUNDS.get(s);
        var b = book(s);
        if (!b.enabled() || !Objects.equals(round.binding, b.binding()) || round.todo.isEmpty()) {
            ROUNDS.remove(s);
            return;
        }
        var p = b.policy(round.todo.removeFirst()).orElseThrow();
        if (round.todo.isEmpty()) ROUNDS.remove(s);
        try {
            step(s, b, round, p);
        } catch (IllegalArgumentException | NoSuchElementException | ArithmeticException invalid) {
            b.note(round.actor, "WAIT", p.name() + " · " + Objects.toString(invalid.getMessage(), "unavailable"));
        }
    }

    private static void step(MinecraftServer s, MasterCityTradeBook b, MasterCityPriceRound round,
                             MasterCityTradeBook.Policy p) {
        var item = ItemStack.parseOptional(s.registryAccess(), p.item());
        if (MasterCityCatalog.prohibited(item)) return;
        var destination = warehouse(s);
        int stock = stock(s, destination, item), inbound = b.inbound(p.id());
        var local = round.observe(s, p, item);
        var price = b.measure(p, stock, inbound, local.quantity(), local.cityAsk());
        long since = b.shortage(p.id(), price.demand() > 0);
        var contract = b.open(p.id()).orElse(null);
        if (p.direction() == MasterCityTradeBook.Direction.OFF || price.demand() == 0) return;
        var offsets = SELLER_OFFSETS.computeIfAbsent(s, ignored -> new HashMap<>());
        long bid = contract == null ? price.bid() : contract.price();
        var probes = candidates(local.sellers(), bid, p.id(), offsets);
        if (contract != null && p.automatic() && contract.expires() > b.now()
                && automatic(s, contract, probes, item, stock, inbound)) {
            offsets.remove(p.id());
            return;
        }
        boolean delayed = b.now() - since >= p.delayMillis();
        boolean checkLocal = p.direction() == MasterCityTradeBook.Direction.BOTH && delayed;
        boolean found = checkLocal && hasSupplier(s, probes, destination, item, p, contract, bid);
        if (found && !p.automatic()) offsets.remove(p.id());
        boolean fallback = checkLocal && !found && !offsets.containsKey(p.id());
        if (fallback && contract != null) {
            b.closeContract(contract.id(), true, round.actor);
            contract = b.open(p.id()).orElse(null);
        }
        if (contract != null) return;
        int count = p.demand(stock, inbound, b.quotaUsed(p.id()));
        if (count < 1) return;
        if (p.direction() == MasterCityTradeBook.Direction.IMPORT || fallback) {
            if (!delayed || pendingImport(s, destination.id())) return;
            importGoods(s, p, count, round.actor);
            return;
        }
        if (citySaleCrosses(local, price.bid())) return;
        long affordable = Math.max(0, b.remainingBudget() - p.maximumFreight()) / price.bid();
        count = (int) Math.min(count, affordable);
        if (count < 1) return;
        var id = stable("contract/" + b.period() + "/" + p.id() + "/" + (b.now() / 60_000));
        var created = b.createContract(id, p.id(), count, p.partner() + " · " + p.name(),
                Math.addExact(b.now(), p.durationMillis()), round.actor);
        if (p.automatic() && automatic(s, created, probes, item, stock, inbound)) offsets.remove(p.id());
    }

    /** Resume the cheapest-first search across sweeps if the first two suppliers are unreachable. */
    static List<MasterCityPriceRound.Seller> candidates(List<MasterCityPriceRound.Seller> all, long bid,
                                                       UUID policy, Map<UUID,Integer> offsets) {
        int index = offsets.getOrDefault(policy, 0);
        if (index >= all.size() || all.get(index).offer().unitPrice() > bid) index = 0;
        int end = index;
        while (end < all.size() && end < index + 2 && all.get(end).offer().unitPrice() <= bid) end++;
        if (end < all.size() && all.get(end).offer().unitPrice() <= bid) offsets.put(policy, end);
        else offsets.remove(policy);
        return all.subList(index, end);
    }

    static boolean routeFits(long goods, long freight, long maximumFreight, long budget) {
        return goods > 0 && freight >= 0 && freight <= maximumFreight && goods <= budget && freight <= budget-goods;
    }

    private static boolean hasSupplier(MinecraftServer s, List<MasterCityPriceRound.Seller> probes,
                                       CargoWarehouseRegistry.Warehouse destination, ItemStack item,
                                       MasterCityTradeBook.Policy policy, MasterCityTradeBook.Contract contract, long bid) {
        var b = book(s);
        long freight = policy.maximumFreight();
        long budget = b.remainingBudget();
        if (contract != null) {
            int remaining = b.contractRemaining(contract);
            if (remaining < 1) return false;
            freight = MasterCityTradeBook.freightLimit(contract);
            budget = b.shipmentLimit(contract, remaining, 1);
        } else if (budget - freight < bid) {
            return false; // Not even a single unit can be reserved for a new local contract.
        }
        for (var seller : probes) {
            var route = CargoRoutePlanner.plan(s, payer(), seller.warehouse().point(), destination.point(),
                    CargoRoutePlanner.Preference.CHEAPEST, "ANY", 1, item).orElse(null);
            long goods = policy.automatic() ? seller.offer().unitPrice() : bid;
            if (route != null && route.trip().getBoolean("Fleet") && routeFits(goods,route.price(),freight,budget)) return true;
        }
        return false;
    }

    private static boolean citySaleCrosses(MasterCityPriceRound.Supply supply, long bid) {
        return supply.cityAsk() != 0 && supply.cityAsk() <= bid;
    }

    public static void validateCitySale(MinecraftServer s, CargoWarehouseRegistry.Warehouse w, ItemStack item, long price) {
        var b = book(s);
        if (b.binding() == null) return;
        var owner = CargoWarehouseRegistry.access(s, w).owner();
        if (owner.kind() != OwnerRef.Kind.CITY || !owner.id().equals(b.binding().city())) return;
        for (var p : b.policies()) {
            if (!ItemStack.isSameItemSameComponents(item, ItemStack.parseOptional(s.registryAccess(), p.item()))) continue;
            long bound = b.open(p.id()).map(MasterCityTradeBook.Contract::price).orElse(0L);
            if (p.direction() == MasterCityTradeBook.Direction.EXPORT || p.direction() == MasterCityTradeBook.Direction.BOTH)
                bound = Math.max(bound, b.bidCeiling(p));
            if (price <= bound) throw new IllegalArgumentException("master_city_resale_price");
        }
    }
    public static boolean maySupply(ServerPlayer actor,CargoWarehouseRegistry.Warehouse w){var owner=CargoWarehouseRegistry.access(actor.getServer(),w).owner();return owner.kind()==OwnerRef.Kind.COMPANY?EconomyManager.get(actor.serverLevel()).companies().permits(owner.id(),actor.getUUID(),com.example.examplemod.economy.company.CompanyBook.Permission.TRADE):CargoWarehouseRegistry.manages(actor,w);}
    private static boolean automatic(MinecraftServer s, MasterCityTradeBook.Contract contract,
                                     List<MasterCityPriceRound.Seller> probes, ItemStack item, int stock, int inbound) {
        var b = book(s);
        var policy = b.policy(contract.policy()).orElseThrow();
        long room = (long) policy.maximumStock() - stock - inbound;
        int remaining = b.contractRemaining(contract);
        if (remaining < 1 || room < 1) return false;
        for (var seller : probes) {
            var offer = seller.offer();
            if (offer.unitPrice() > contract.price()) break;
            int quantity = (int) Math.min(Math.min(room, 4096), Math.min(remaining, seller.available()));
            try {
                // Check route and freight cap before allocating an irreversible supply identity.
                var route = CargoRoutePlanner.plan(s, payer(), seller.warehouse().point(), b.binding().point(),
                        CargoRoutePlanner.Preference.CHEAPEST, "ANY", quantity, item).orElse(null);
                if (route == null || !route.trip().getBoolean("Fleet") || !routeFits(Math.multiplyExact(offer.unitPrice(),quantity), route.price(),
                        MasterCityTradeBook.freightLimit(contract), b.shipmentLimit(contract,remaining,quantity))) continue;
                UUID id = stable("auto/" + contract.id() + "/" + offer.id() + "/" + remaining + "/" + (b.now() / 60_000));
                if (b.supply(id).isPresent()) continue;
                supply(s, id, contract, offer.id(), quantity, route);
                return true;
            } catch (IllegalArgumentException | NoSuchElementException invalid) {
                b.note(null, "SUPPLIER_WAIT", offer.id() + " · " + Objects.toString(invalid.getMessage(), "unavailable"));
            }
        }
        return false;
    }

    private static SupplyQuote prepareSupply(ServerPlayer actor, UUID contractId, CompoundTag values) {
        var s = actor.getServer();
        clock(s);
        var b = book(s);
        if (!b.enabled()) throw new IllegalArgumentException("master_paused");
        var c = b.contract(contractId).orElseThrow(() -> new IllegalArgumentException("master_contract_changed"));
        if (c.state() != MasterCityTradeBook.ContractState.OPEN || c.expires() <= b.now())
            throw new IllegalArgumentException("master_contract_changed");
        var p = b.policy(c.policy()).orElseThrow();
        int quantity = Integer.parseInt(values.getString("Quantity"));
        int remaining = b.contractRemaining(c);
        if (quantity < 1 || quantity > 4096 || quantity > remaining)
            throw new IllegalArgumentException("master_contract_changed");
        var source = CargoWarehouseRegistry.get(s).find(UUID.fromString(values.getString("Source")))
                .orElseThrow(() -> new IllegalArgumentException("master_supplier_denied"));
        if (!maySupply(actor, source)) throw new IllegalArgumentException("master_supplier_denied");
        var owner = CargoWarehouseRegistry.access(s, source).owner();
        if (!MasterCitySupplyPlan.external(b.binding(), source.id(), owner))
            throw new IllegalArgumentException("master_city_cannot_supply_itself");
        var type = ItemStack.parseOptional(s.registryAccess(), p.item());
        if (MasterCityCatalog.prohibited(type)) throw new IllegalArgumentException("master_item_forbidden");
        if (CargoFulfillment.available(s, source, type) < quantity)
            throw new IllegalArgumentException("master_stock_needed");
        var destination = warehouse(s);
        MasterStore.requireRail(s,source,destination,payer());
        if ((long) stock(s, destination, type) + b.inbound(p.id()) + quantity > p.maximumStock())
            throw new IllegalArgumentException("master_stock_limit");
        var preference = CargoRoutePlanner.Preference.valueOf(values.contains("Preference")
                ? values.getString("Preference") : "CHEAPEST");
        String service = values.contains("Service") ? values.getString("Service") : "ANY";
        var route = CargoRoutePlanner.plan(s, payer(), source.point(), destination.point(), preference, service, quantity, type)
                .orElseThrow(() -> new IllegalArgumentException("delivery_route_unavailable"));
        long goods = Math.multiplyExact(c.price(), quantity);
        if (!routeFits(goods,route.price(),MasterCityTradeBook.freightLimit(c),b.shipmentLimit(c,remaining,quantity)))
            throw new IllegalArgumentException("master_contract_budget");
        return new SupplyQuote(UUID.randomUUID(), s.overworld().getGameTime() + 1200, c.id(), source,
                quantity, owner, goods, route);
    }

    public static CompoundTag quoteSupply(ServerPlayer actor, UUID contract, CompoundTag values) {
        QUOTES.remove(actor);
        var s = actor.getServer();
        try {
            var quote = prepareSupply(actor, contract, values);
            var b = book(s);
            var c = b.contract(contract).orElseThrow();
            var type = ItemStack.parseOptional(s.registryAccess(), b.policy(c.policy()).orElseThrow().item());
            var result = CargoFulfillment.routeQuote(actor, payer(), quote.source(), warehouse(s),
                    type, quote.quantity(), quote.goods(), quote.route());
            var owner = quote.supplier();
            long tax = owner.kind() == OwnerRef.Kind.COMPANY
                    ? EconomyManager.get(s.overworld()).companies().taxAmount(owner.id(), quote.goods()) : 0;
            result.putString("OwnerKind", owner.kind().name());
            result.putString("SupplierName", MasterCitySupplyPlan.account(owner.kind(), owner.name(s)));
            // Tax is applied by CompanyBook when the goods arrive, not when quoting.
            result.putLong("EstimatedTax", tax);
            result.putLong("EstimatedNet", quote.goods() - tax);
            result.putUUID("Token", quote.token());
            result.putBoolean("ExternalPayer", true);
            result.putString("PayerName", "Внешнеторговый бюджет Моржеграда");
            result.put("MapValues", values.copy());
            QUOTES.put(actor, quote);
            return result;
        } catch (IllegalArgumentException | NoSuchElementException | ArithmeticException invalid) {
            return blockedSupplyQuote(Objects.toString(invalid.getMessage(), "master_contract_changed"));
        }
    }

    static CompoundTag blockedSupplyQuote(String problem) {
        var result = new CompoundTag();
        result.putString("Status", "BLOCKED");
        result.putBoolean("ExternalPayer", true);
        result.putString("PayerName", "Внешнеторговый бюджет Моржеграда");
        var checks = new ListTag();
        String blocked = problem.contains("budget") ? "funds"
                : problem.contains("denied") || problem.contains("permission") ? "permissions"
                : problem.contains("route") ? "rail"
                : problem.contains("infrastructure") || problem.contains("receiver") || problem.equals("master_stock_limit")
                        ? "receiver" : problem.contains("stock") ? "stock" : "contract";
        var check = new CompoundTag();
        check.putString("Code", blocked);
        check.putString("Status", "BLOCKED");
        check.putString("MessageKey", "gui.createcityexpansioncore.logistics.check." + blocked);
        check.putString("Detail", problem);
        check.putString("ActionKey", "gui.createcityexpansioncore.logistics.check.fix");
        checks.add(check);
        result.put("Checks", checks);
        return result;
    }
    public static void supply(ServerPlayer actor,UUID contractId,CompoundTag values,UUID request,UUID token){var s=actor.getServer();var b=book(s);UUID id=stable("public/"+actor.getUUID()+"/"+request);var old=b.supply(id).orElse(null);if(old!=null){if(!old.contract().equals(contractId)||old.quantity()!=Integer.parseInt(values.getString("Quantity")))throw new IllegalArgumentException("Supply identity conflict");return;}var expected=QUOTES.get(actor);if(expected==null||!expected.token().equals(token)||expected.expires()<s.overworld().getGameTime())throw new IllegalArgumentException("delivery_quote_expired");var current=prepareSupply(actor,contractId,values);if(!expected.contract().equals(current.contract())||!expected.source().equals(current.source())||expected.quantity()!=current.quantity()||!expected.supplier().equals(current.supplier())||expected.goods()!=current.goods()||!expected.route().equals(current.route()))throw new IllegalArgumentException("delivery_quote_changed");var c=b.contract(contractId).orElseThrow();var p=b.policy(c.policy()).orElseThrow();UUID offerId=stable("contract-offer/"+id);var commerce=EconomyManager.get(s.overworld()).cargo();if(commerce.offer(offerId).isEmpty())commerce.publish(offerId,actor.getUUID(),expected.supplier(),expected.source().id(),p.item(),p.name(),expected.quantity(),c.price());try{supply(s,id,c,offerId,expected.quantity(),expected.route());}finally{commerce.close(offerId);}QUOTES.remove(actor);b.note(actor.getUUID(),"CONTRACT_SUPPLY",c.id()+" / "+expected.quantity());}
    private static void supply(MinecraftServer s,UUID id,MasterCityTradeBook.Contract c,UUID offer,int quantity,CargoRoutePlanner.Route expectedRoute){var b=book(s);if(b.supply(id).isPresent())return;var w=warehouse(s);var p=b.policy(c.policy()).orElseThrow();var item=ItemStack.parseOptional(s.registryAccess(),p.item());if((long)stock(s,w,item)+b.inbound(p.id())+quantity>p.maximumStock())throw new IllegalArgumentException("master_stock_limit");var record=b.beginSupply(id,c.id(),offer,quantity,b.now());try(var funding=b.funding(record.id())){CargoFulfillment.purchase(s,id,payer(),offer,w.id(),quantity,expectedRoute);b.dispatched(id);}catch(Exception invalid){var order=EconomyManager.get(s.overworld()).cargo().order(id).orElse(null);if(order==null)b.resolved(id,0,0,true);else if(order.state()==CargoCommerceBook.State.REFUNDED)b.resolved(id,0,totalRefund(s,id),true);else b.failed(id,Objects.toString(invalid.getMessage(),"dispatch interrupted"));if(invalid instanceof RuntimeException runtime)throw runtime;throw new IllegalStateException(invalid);}}
    private static long totalRefund(MinecraftServer s,UUID id){var economy=EconomyManager.get(s.overworld());return Math.addExact(economy.cargo().refunded(id),economy.roadTolls().trip(id).map(t->t.getLong("Refunded")).orElse(0L));}
    public static void reconcile(MinecraftServer s){var b=book(s);if(b.binding()!=null){var w=CargoWarehouseRegistry.get(s).find(b.binding().warehouse()).orElse(null);if(w!=null)try{validateConfirmedImports(s,w);}catch(IllegalArgumentException ignored){/* No replay: unavailable or mismatched physical evidence blocks dispatch. */}}var commerce=EconomyManager.get(s.overworld()).cargo();var shipments=CargoShipmentRegistry.get(s);for(var supply:b.supplies()){if(supply.state()==MasterCityTradeBook.SupplyState.COMPLETED||supply.state()==MasterCityTradeBook.SupplyState.CANCELLED)continue;var order=commerce.order(supply.shipment()).orElse(null);var shipment=shipments.find(supply.shipment()).orElse(null);if(order==null){if(supply.charged()==0)b.resolved(supply.id(),0,0,true);else b.failed(supply.id(),"financial shipment missing");continue;}if(order.state()==CargoCommerceBook.State.SETTLED&&shipment!=null&&shipment.physicalComplete()&&com.example.examplemod.economy.EconomyManager.get(s.overworld()).roadTolls().tripClosed(order.id()))b.resolved(supply.id(),shipment.delivered(),totalRefund(s,order.id()),false);else if(order.state()==CargoCommerceBook.State.REFUNDED&&com.example.examplemod.economy.EconomyManager.get(s.overworld()).roadTolls().tripClosed(order.id()))b.resolved(supply.id(),0,totalRefund(s,order.id()),true);else if(order.state()==CargoCommerceBook.State.CANCELLED&&shipment!=null&&com.example.examplemod.economy.EconomyManager.get(s.overworld()).roadTolls().tripClosed(order.id()))b.resolved(supply.id(),shipment.delivered(),totalRefund(s,order.id()),true);}
        var open = b.mapCandidates(128);
        var committed = b.mapCommitted(open);
        for (var c : open)
            if (committed.get(c.id()) >= c.quantity() || b.now() >= c.expires())
                b.closeContract(c.id(), b.now() >= c.expires(), null);
        if(b.binding()!=null)try{var customs=buffer(s);UUID pending=customs.buffer().pending();if(pending!=null){var batch=b.importBatch(pending).orElse(null);if(batch!=null&&batch.state()==MasterCityTradeBook.ImportState.CONFIRMED)customs.buffer().release(pending);else if(batch!=null&&batch.state()==MasterCityTradeBook.ImportState.ABANDONED)customs.buffer().resolve(pending,"Previously abandoned by operator");}}catch(IllegalArgumentException ignored){/* Replacing a customs block cannot authorize creation. */}
        for(var batch:b.imports())if(batch.state()==MasterCityTradeBook.ImportState.INTENT||batch.state()==MasterCityTradeBook.ImportState.APPLIED)try{confirmImport(s,batch.id(),null);}catch(IllegalArgumentException|NoSuchElementException ignored){/* A missing receipt never authorizes another creation. */}}
    private static boolean importGoods(MinecraftServer s,MasterCityTradeBook.Policy p,int quantity,UUID actor){var b=book(s);var target=buffer(s);var item=ItemStack.parseOptional(s.registryAccess(),p.item()).copyWithCount(quantity);if(target.buffer().capacity(item)!=quantity)return false;var batch=b.beginImport(stable("import/"+b.period()+"/"+p.id()+"/"+b.quotaUsed(p.id())),p.id(),quantity,actor);
        // Durable intent before touching chunk data: interrupted attempts are never replayed.
        EconomyManager.get(s.overworld()).setDirty();s.overworld().getDataStorage().save();net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        target.buffer().create(batch.id(),item,p.item());b.importApplied(batch.id());return true;}
    public static void confirmImport(MinecraftServer s,UUID id,UUID actor){
        var b=book(s);var batch=b.importBatch(id).orElseThrow();if(batch.state()==MasterCityTradeBook.ImportState.CONFIRMED)return;if(batch.state()==MasterCityTradeBook.ImportState.ABANDONED||batch.state()==MasterCityTradeBook.ImportState.QUARANTINED&&actor==null)throw new IllegalArgumentException("master_import_changed");
        var target=buffer(s);var receipt=target.buffer().receipt(id);if(!MasterCityImportReceipts.matches(receipt,id,batch.item(),batch.quantity()))throw new IllegalArgumentException("master_import_receipt_missing");
        // Flush this single physical custody unit while it is still locked, before financial confirmation.
        if(!target.buffer().durable(id)){target.buffer().durable(id,true);target.setChanged();try{((net.minecraft.server.level.ServerLevel)target.getLevel()).getChunkSource().save(true);net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();}catch(RuntimeException|Error failure){target.buffer().durable(id,false);throw failure;}}
        if(batch.state()==MasterCityTradeBook.ImportState.QUARANTINED)target.buffer().resolve(id,"Original physical receipt verified by "+actor);target.buffer().release(id);
        var destination=warehouse(s);
        var item=ItemStack.parseOptional(s.registryAccess(),batch.item());
        if (MasterCityCatalog.prohibited(item)) throw new IllegalArgumentException("master_item_forbidden");
        var city=CityManager.get(s.overworld()).getCity(b.binding().city());
        UUID principal=city.getOwner();
        listImport(b, EconomyManager.get(s.overworld()).cargo(), id, principal, actor, stock(s,destination,item),
                offer -> CargoOwners.get(s).change(s,principal,"offer/"+offer,principal,CargoTrainRegistry.AccessMode.PUBLIC,
                        new CargoOwners.Access(new OwnerRef(OwnerRef.Kind.CITY,city.getId()),
                                CargoTrainRegistry.AccessMode.PUBLIC,Set.of(),Set.of())));
    }

    /** Called only after confirming the physical receipt and checking the bound warehouse. */
    static void listImport(MasterCityTradeBook book,CargoCommerceBook commerce,UUID id,UUID principal,UUID actor,
                           int stock,java.util.function.Predicate<UUID> registerOwner) {
        var batch=book.importBatch(id).orElseThrow();
        if (batch.state()==MasterCityTradeBook.ImportState.CONFIRMED) return;
        if (batch.state()==MasterCityTradeBook.ImportState.ABANDONED
                || batch.state()==MasterCityTradeBook.ImportState.QUARANTINED && actor==null)
            throw new IllegalArgumentException("master_import_changed");
        var binding=book.binding();
        var owner=new OwnerRef(OwnerRef.Kind.CITY,binding.city());
        var policy=book.policy(batch.policy()).orElseThrow();
        UUID offer=stable("import-offer/"+id);
        var existing=commerce.offer(offer).orElse(null);
        long price=book.importPrice(id);
        if (existing!=null && (!existing.owner().equals(owner) || !existing.warehouse().equals(binding.warehouse())
                || !existing.item().equals(batch.item()) || existing.remaining()>batch.quantity()
                || existing.unitPrice()!=price)) throw new IllegalArgumentException("master_import_changed");
        if (stock < (existing==null ? batch.quantity() : existing.remaining()))
            throw new IllegalArgumentException("master_import_stock_not_linked");
        // Ownership or publication may fail. Keep the durable batch pending so it can be
        // listed on a later pass without minting another shipment or charging the quota twice.
        if (existing==null) {
            if (!registerOwner.test(offer)) throw new IllegalArgumentException("master_warehouse_owner");
            commerce.publish(offer,principal,owner,binding.warehouse(),batch.item(),policy.name(),batch.quantity(),price);
        } else {
            commerce.reopen(offer);
        }
        book.confirmImport(id,offer,actor);
    }
    public static void closeImportListing(ServerPlayer actor,UUID id){requireOp(actor);var s=actor.getServer();UUID offer=book(s).closeImportListing(id,actor.getUUID());EconomyManager.get(s.overworld()).cargo().close(offer);}
    public static void closeContract(ServerPlayer actor,UUID id){requireOp(actor);var b=book(actor.getServer());if(b.supplies().stream().anyMatch(s->s.contract().equals(id)&&s.state()!=MasterCityTradeBook.SupplyState.COMPLETED&&s.state()!=MasterCityTradeBook.SupplyState.CANCELLED))throw new IllegalArgumentException("master_contract_in_transit");b.closeContract(id,false,actor.getUUID());}
    public static void abandonImport(ServerPlayer actor,UUID id,String reason){requireOp(actor);var s=actor.getServer();var b=book(s);var batch=b.importBatch(id).orElseThrow();if(reason==null||reason.isBlank())throw new IllegalArgumentException("master_recovery_reason_required");if(batch.state()==MasterCityTradeBook.ImportState.CONFIRMED)throw new IllegalArgumentException("master_import_changed");if(batch.offer()!=null){var commerce=EconomyManager.get(s.overworld()).cargo();commerce.close(batch.offer());for(var order:commerce.orders())if(batch.offer().equals(order.offer())&&order.state()!=CargoCommerceBook.State.SETTLED&&order.state()!=CargoCommerceBook.State.CANCELLED&&order.state()!=CargoCommerceBook.State.REFUNDED)CargoFulfillment.cancel(actor,order.id());}b.abandonImport(id,actor.getUUID(),reason);var target=batch.buffer().loaded(s);if(target instanceof MasterCityCustomsBufferBlockEntity customs&&(customs.buffer().pending()==null||id.equals(customs.buffer().pending())))customs.buffer().resolve(id,reason);}
    public static UUID stable(String value){return UUID.nameUUIDFromBytes(("ccec/master/"+value).getBytes(StandardCharsets.UTF_8));}
}


