package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.economy.EconomyManager;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.trains.RailwaySavedData;
import com.simibubi.create.content.trains.entity.TrainRelocationPacket;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.logistics.packagePort.PackagePortTarget.TrainStationFrogportTarget;
import com.simibubi.create.content.logistics.packagePort.postbox.PostboxBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBlockItem;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;

import java.util.*;

/** Two independent customers of one public train. Only Create and vanilla hoppers move the goods. */
@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class MorzhegradRailGameTest {
    private static final long INITIAL = 100_000, FREIGHT = 5;

    @GameTest(template = "atlas_interchange", timeoutTicks = 2400, batch = "morzhegrad_rail")
    public static void tradeAcrossStations(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var carrier = CargoSetupGameTest.player(level, "HarbourRail");
        var merchant = CargoSetupGameTest.player(level, "StoneMerchant");
        var mayor = CargoSetupGameTest.player(level, "PortMayor");
        var operator = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), "PortOperator"),
                ClientInformation.createDefault()) {
            @Override public boolean hasPermissions(int level) { return level <= 2; }
        };
        var economy = EconomyManager.get(level);
        economy.accounts().credit(OwnerRef.player(merchant.getUUID()), INITIAL);
        var city = CityManager.get(server.overworld()).createCity("Morzhegrad", mayor.getUUID(),
                level.dimension().location(), new BlockPos(69001, 70, 69001));
        var origin = test.absolutePos(new BlockPos(24, 1, 24));
        var base = new BlockPos(origin.getX() & ~15, level.getMaxBuildHeight() - 26, origin.getZ() & ~15);
        for (int step = 0; step < 16; step++) {
            var rail = base.offset(step, 0, 2);
            level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(rail, create("track").setValue(TrackBlock.SHAPE, TrackShape.XO));
        }

        var town = terminalAtMorzhegrad(test, mayor, base.offset(4, 0, 8), true);
        var shop = terminalAtMorzhegrad(test, merchant, base.offset(11, 0, 8), false);
        var stock = (BarrelBlockEntity) level.getBlockEntity(shop.source());
        stock.setItem(0, new ItemStack(Items.GRANITE, 7));
        var townAccess = new CargoOwners.Access(new OwnerRef(OwnerRef.Kind.CITY, city.getId()),
                CargoTrainRegistry.AccessMode.PUBLIC, Set.of(), Set.of());
        test.assertTrue(CargoOwners.get(server).change(server, mayor.getUUID(), "warehouse/" + town.warehouse().id(),
                mayor.getUUID(), CargoTrainRegistry.AccessMode.PRIVATE, townAccess), "Assign the port warehouse to the city");
        var book = MasterCityTradeService.book(server);
        var policy = new MasterCityTradeBook.Policy(UUID.randomUUID(), "Granite",
                (CompoundTag) Items.GRANITE.getDefaultInstance().save(server.registryAccess()),
                MasterCityTradeBook.Direction.EXPORT, 4, 64, 4, 4, 10, 25, FREIGHT, false);
        var sequence = test.startSequence();
        sequence.thenWaitUntil(() -> {
            test.assertTrue(town.station().getStation() != null && shop.station().getStation() != null, "Stations");
            test.assertTrue(CargoWarehouseRegistry.nativeAuthorized(server, town.warehouse()), "City stock network");
            test.assertTrue(CargoFulfillment.available(server, shop.warehouse(), Items.GRANITE.getDefaultInstance()) == 7,
                    "Seven granite blocks are physically available for sale");
        }).thenExecute(() -> {
            town.link(test, mayor);
            shop.link(test, merchant);
            aim(operator, town.source());
            MasterCityTradeService.bind(operator, city.getId(), town.warehouse().id());
            book.configureBudget(10_000, operator.getUUID());
            book.policy(policy, operator.getUUID());
            book.enabled(true, operator.getUUID());
            MasterCityTradeService.run(server, operator.getUUID());
        }).thenWaitUntil(() -> {
            // Policy sweeps rotate their starting row by minute and advance one row at a time.
            test.assertTrue(book.hasOpen(policy.id()), "Awaiting the granite export contract");
        }).thenExecute(() -> {
            var contract = book.open(policy.id()).orElseThrow();
            var denied = MasterCityTradeService.quoteSupply(merchant, contract.id(), shop.supplyTerms());
            test.assertTrue(!denied.hasUUID("Token") && book.supplies().isEmpty()
                    && economy.accounts().balance(OwnerRef.player(merchant.getUUID())) == INITIAL,
                    "Without a train the seller cannot dispatch or lose money");
            assertStoreRefusal(test, merchant, morzhegradCart(shop, "minecraft:stone"), "delivery_route_unavailable");
            assertStoreRefusal(test, merchant, morzhegradCart(town, "minecraft:stone"), "master_only_rail");
            loadMorzhegradTrain(test, carrier, town.station());
        }).thenWaitUntil(() -> {
            var train = town.station().getStation().getPresentTrain();
            test.assertTrue(train != null && train.hasForwardConductor() && train.hasBackwardConductor(), "Conductors");
        }).thenExecute(() -> {
            var home = town.station().getStation();
            PublicFleetRegistry.get(server).publish(carrier, home.getPresentTrain().id,
                    OwnerRef.player(carrier.getUUID()), home.id, 0, FREIGHT);
        });
        testMorzhegradExport(test, sequence, merchant, carrier, shop, town, policy);
        testMorzhegradImport(test, sequence, merchant, carrier, shop, town);
        testMorzhegradCancellation(test, sequence, merchant, carrier, shop);
        testMorzhegradInterruptedImport(test, sequence, merchant, shop);
        testMorzhegradPriceChange(test, sequence, merchant, carrier, shop);
        testMorzhegradPickup(test, sequence, merchant, carrier, shop);
        sequence.thenSucceed();
    }

    private static void testMorzhegradExport(GameTestHelper test, GameTestSequence sequence,
                                              ServerPlayer merchant, ServerPlayer carrier, Terminal shop,
                                              Terminal town, MasterCityTradeBook.Policy policy) {
        var level = test.getLevel();
        var server = level.getServer();
        var economy = EconomyManager.get(level);
        var book = MasterCityTradeService.book(server);
        var seller = OwnerRef.player(merchant.getUUID());
        var engine = new java.util.concurrent.atomic.AtomicReference<com.simibubi.create.content.trains.entity.Train>();
        sequence.thenExecute(() -> {
            var contract = book.open(policy.id()).orElseThrow();
            var terms = shop.supplyTerms();
            var quote = MasterCityTradeService.quoteSupply(merchant, contract.id(), terms);
            test.assertTrue(quote.hasUUID("Token") && quote.getLong("Goods") == 40
                    && quote.getLong("Total") == 40 + FREIGHT, "Export quotation: " + quote);
            var request = UUID.randomUUID();
            for (int repeat = 0; repeat < 2; repeat++)
                MasterCityTradeService.supply(merchant, contract.id(), terms, request, quote.getUUID("Token"));
            test.assertTrue(book.supplies().size() == 1 && economy.accounts().balance(seller) == INITIAL,
                    "Repeated confirmation does not duplicate a shipment or pay before delivery");
        }).thenWaitUntil(() -> {
            var shipment=book.supplies().getFirst().shipment();
            var fleet=PublicFleetRegistry.get(server);
            test.assertTrue("CHARTER_APPROACH".equals(fleet.progress(shipment)), "Awaiting pickup run");
            var train=RailwaySavedData.load(server).getTrains().values().stream()
                    .filter(t -> fleet.hasJob(t.id) && carrier.getUUID().equals(t.owner)).findFirst().orElse(null);
            test.assertTrue(train!=null && train.getCurrentStation()==null && Math.abs(train.speed)>0, "Train departed");
            engine.set(train);
        }).thenExecute(() -> {
            var shipment=book.supplies().getFirst().shipment();
            var fleet=PublicFleetRegistry.get(server);
            var train=engine.get();
            var carriage=train.carriages.getFirst().anyAvailableEntity();
            var target=town.station().edgePoint.getGlobalPosition().east(2);
            var packet=new TrainRelocationPacket(train.id,target,new Vec3(-1,0,0),carriage.getId(),false,null);
            var schedule=train.runtime.getSchedule();
            aim(merchant,target);
            aim(carrier,target);
            var wrench=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create","wrench"));
            carrier.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(wrench));
            merchant.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(wrench));
            double speed=train.speed;
            packet.handle(carrier);
            test.assertTrue(train.speed==speed, "Cannot move a healthy freight train");
            train.crash();
            fleet.tick(server);
            test.assertTrue(train.derailed && train.runtime.paused && fleet.hasJob(train.id), "Crash holds the same job");
            packet.handle(merchant);
            test.assertTrue(train.derailed, "A customer cannot move the carrier's train");
            carrier.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            packet.handle(carrier);
            test.assertTrue(train.derailed, "Repair requires a wrench");
            carrier.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(wrench));
            new TrainRelocationPacket(train.id,target,new Vec3(1,0,0),carriage.getId(),false,null).handle(carrier);
            test.assertTrue(train.derailed, "A reversed train would be stranded on its assigned route");
            new TrainRelocationPacket(train.id,target.east(),new Vec3(-1,0,0),carriage.getId(),false,null).handle(carrier);
            test.assertTrue(train.derailed, "Repair cannot skip a paid stretch of track");
            packet.handle(carrier);
            test.assertTrue(!train.derailed && train.graph!=null, "Owner can rerail the train with Create's wrench");
            fleet.tick(server);
            test.assertTrue(train.runtime.getSchedule()==schedule && !train.runtime.paused
                    && "CHARTER_APPROACH".equals(fleet.progress(shipment)), "Original pickup run resumed");
            carrier.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            merchant.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            com.mojang.logging.LogUtils.getLogger().info("PASS Morzhegrad derailment and wrench repair on the way to pickup");
        }).thenWaitUntil(() -> {
            var train=engine.get();
            var shipment=book.supplies().getFirst().shipment();
            test.assertTrue("CHARTER_DELIVERY".equals(PublicFleetRegistry.get(server).progress(shipment))
                    && train.getCurrentStation()==null && train.carriages.getFirst().getLeadingPoint().position>7.8,
                    "Loaded train passed the first block on its way back");
        }).thenExecute(() -> engine.get().crash()).thenIdle(24).thenExecute(() -> {
            var train=engine.get();
            var shipment=CargoShipmentRegistry.get(server).find(book.supplies().getFirst().shipment()).orElseThrow();
            test.assertTrue(train.derailed && train.runtime.paused && shipment.packaged()==4 && shipment.delivered()==0
                    && economy.accounts().balance(seller)==INITIAL, "Freight remains aboard without early payment");
            var target=shop.station().edgePoint.getGlobalPosition().west();
            aim(carrier,target);
            carrier.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(
                    BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create","wrench"))));
            new TrainRelocationPacket(train.id,target,new Vec3(-1,0,0),
                    train.carriages.getFirst().anyAvailableEntity().getId(),false,null).handle(carrier);
            carrier.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            test.assertTrue(!train.derailed && PublicFleetRegistry.get(server).hasJob(train.id), "Loaded train repaired");
            com.mojang.logging.LogUtils.getLogger().info("PASS Morzhegrad loaded derailment and return to travelled track");
        }).thenWaitUntil(() -> {
            var supply = book.supplies().getFirst();
            var shipment = CargoShipmentRegistry.get(server).find(supply.shipment()).orElseThrow();
            if (shipment.delivered() == 0)
                test.assertTrue(economy.accounts().balance(seller) == INITIAL, "No payment in transit");
            test.assertTrue(supply.state() == MasterCityTradeBook.SupplyState.COMPLETED,
                    "Export not settled: " + supply + " / " + shipment.history());
        }).thenIdle(25).thenExecute(() -> {
            var shipment = CargoShipmentRegistry.get(server).find(book.supplies().getFirst().shipment()).orElseThrow();
            var source = (BarrelBlockEntity) level.getBlockEntity(shop.source());
            var receiver = (BarrelBlockEntity) level.getBlockEntity(town.sink());
            test.assertTrue(shipment.delivered() == 4 && shipment.physicalComplete()
                    && shipment.history().stream().anyMatch(event -> event.startsWith("IN_TRANSIT"))
                    && shipment.history().stream().anyMatch(event -> event.startsWith("UNLOADED"))
                    && source.countItem(Items.GRANITE) == 3 && receiver.countItem(Items.GRANITE) == 4,
                    "Physical export and stock conservation: " + shipment.history());
            test.assertTrue(book.paid() == 40 + FREIGHT && economy.accounts().balance(seller) == INITIAL + 40
                    && economy.accounts().balance(OwnerRef.player(carrier.getUUID())) == FREIGHT, "Export accounting");
            com.mojang.logging.LogUtils.getLogger().info("PASS Morzhegrad export: 4 granite, 40 CR, 5 CR freight. {}", shipment.history());
        });
    }

    private static void testMorzhegradCatalogue(GameTestHelper test, ServerPlayer actor, Terminal shop) {
        var entries = MasterCityCatalog.entries(test.getLevel().getServer());
        var seen = new HashSet<String>();
        int page = 0;
        boolean more;
        do {
            var request = morzhegradRequest("STORE_VIEW");
            request.putInt("Page", page);
            var view = MasterStore.handle(actor, request);
            var rows = view.getList("Rows", Tag.TAG_COMPOUND);
            test.assertTrue("ok".equals(view.getString("Result")) && view.getBoolean("Enabled")
                    && view.getInt("Page") == page && !rows.isEmpty() && view.getInt("Total") == entries.size()
                    && request.getUUID("Request").equals(view.getUUID("Request")), "Bad catalog page " + page);
            if (page == 0) {
                test.assertTrue(view.getList("Warehouses", Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                        .anyMatch(row -> shop.warehouse().id().toString().equals(row.getString("Value"))
                                && !row.getBoolean("Unavailable")), "Customer's own warehouse is available");
            }
            for (Tag raw : rows) {
                var row = (CompoundTag) raw;
                test.assertTrue(!row.getString("Name").isBlank() && row.getLong("Price") > 0
                        && seen.add(row.getString("Id")), "Incomplete or repeated product: " + row);
            }
            more = view.getBoolean("More");
            page++;
        } while (more);
        test.assertTrue(entries.size() > 128 && seen.size() == entries.size()
                        && entries.stream().allMatch(entry -> seen.contains(entry.id()))
                        && seen.containsAll(List.of("minecraft:stone", "create:andesite_casing"))
                        && Collections.disjoint(seen, List.of("minecraft:command_block", "minecraft:barrier", "create:creative_motor")),
                "All permitted catalog entries must be visible to a non-operator");
        var search = morzhegradRequest("STORE_VIEW");
        search.putString("Search", "create:andesite_casing");
        search.putString("Mod", "create");
        var results = MasterStore.handle(actor, search).getList("Rows", Tag.TAG_COMPOUND);
        test.assertTrue(results.stream().map(CompoundTag.class::cast).anyMatch(row ->
                "create:andesite_casing".equals(row.getString("Id"))), "Find a modded product by ID");
        var localized = morzhegradRequest("STORE_VIEW");
        localized.putString("Search", "Тестовый перевод кожуха");
        var matches = new java.util.BitSet();
        var registry = BuiltInRegistries.ITEM;
        matches.set(registry.getId(registry.get(ResourceLocation.parse("create:andesite_casing"))));
        localized.putLongArray("NameMatches", matches.toLongArray());
        var view = MasterStore.handle(actor, localized);
        test.assertTrue(view.getInt("Total") == 1 && "create:andesite_casing".equals(
                view.getList("Rows", Tag.TAG_COMPOUND).getCompound(0).getString("Id")), "Client translation match");
        var filtered = morzhegradRequest("STORE_VIEW");
        filtered.putString("Search", localized.getString("Search"));
        filtered.putLongArray("NameMatches", matches.toLongArray());
        filtered.putString("Mod", "minecraft");
        test.assertTrue(MasterStore.handle(actor, filtered).getInt("Total") == 0, "Translation respects mod filter");
        com.mojang.logging.LogUtils.getLogger().info("PASS Morzhegrad storefront: {} unique products on {} pages", seen.size(), page);
    }

    private static CompoundTag morzhegradRequest(String action) {
        var request = new CompoundTag();
        request.putUUID("Request", UUID.randomUUID());
        request.putString("Action", action);
        request.putString("Section", "master_store");
        return request;
    }

    /** Exercise both codecs and the real rate-limited packet handler, without a remote socket. */
    private static CompoundTag morzhegradPacket(ServerPlayer actor, CompoundTag request) {
        var wire = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), actor.registryAccess());
        var previous = actor.connection;
        try {
            actor.connection = new ServerGamePacketListenerImpl(actor.getServer(), new Connection(PacketFlow.SERVERBOUND),
                    actor, CommonListenerCookie.createInitial(actor.getGameProfile(), false)) {
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundCustomPayloadPacket envelope && envelope.payload() instanceof CenterState state)
                        CenterState.CODEC.encode(wire, state);
                }
            };
            CenterRequest.CODEC.encode(wire, new CenterRequest(request));
            CenterService.handle(actor, CenterRequest.CODEC.decode(wire).data());
            var response = CenterState.CODEC.decode(wire).data();
            if (wire.isReadable() || !response.getUUID("Request").equals(request.getUUID("Request"))
                    || !"master_store".equals(response.getString("Section")))
                throw new AssertionError("Mismatched shop reply " + response);
            return response;
        } finally {
            actor.connection = previous;
            wire.release();
        }
    }

    private static CompoundTag morzhegradCart(Terminal shop, String firstItem) {
        var request = morzhegradRequest("STORE_QUOTE");
        request.putString("Destination", shop.warehouse().id().toString());
        request.putBoolean("Pickup", false);
        var cart = new ListTag();
        for (String id : List.of(firstItem, "create:andesite_casing")) {
            var line = new CompoundTag();
            line.putString("Id", id);
            line.putInt("Quantity", id.equals(firstItem) ? 4 : 2);
            cart.add(line);
        }
        request.put("Cart", cart);
        return request;
    }

    private static void assertStoreRefusal(GameTestHelper test, ServerPlayer buyer, CompoundTag request, String reason) {
        var server = test.getLevel().getServer();
        var accounts = EconomyManager.get(test.getLevel()).accounts();
        var owner = OwnerRef.player(buyer.getUUID());
        long oldBalance = accounts.balance(owner);
        int oldOrders = CargoShipmentRegistry.get(server).all().size();
        var reply = MasterStore.handle(buyer, request);
        test.assertTrue(!reply.hasUUID("Token") && reason.equals(reply.getString("Result"))
                        && oldBalance == accounts.balance(owner)
                        && oldOrders == CargoShipmentRegistry.get(server).all().size(),
                "Refused basket must not debit or dispatch: " + request + " / " + reply);
    }

    private static void testMorzhegradImport(GameTestHelper test, GameTestSequence sequence,
                                              ServerPlayer merchant, ServerPlayer carrier, Terminal shop, Terminal town) {
        var level = test.getLevel();
        var server = level.getServer();
        var economy = EconomyManager.get(level);
        var accounts = economy.accounts();
        var buyer = OwnerRef.player(merchant.getUUID());
        var plan = new CompoundTag();
        var query = morzhegradCart(shop, "minecraft:stone");
        var receiver = (BarrelBlockEntity) level.getBlockEntity(shop.sink());
        var casing = BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:andesite_casing"));
        var registry = CargoShipmentRegistry.get(server);
        sequence.thenExecute(() -> {
            testMorzhegradCatalogue(test, merchant, shop);
            for (String forbidden : List.of("minecraft:command_block", "minecraft:barrier", "create:creative_motor"))
                assertStoreRefusal(test, merchant, morzhegradCart(shop, forbidden), "master_item_forbidden");
            // The first product occupies all 27 customs slots. Two independent trips are required.
            var large = morzhegradCart(shop, "minecraft:stone");
            large.getList("Cart", Tag.TAG_COMPOUND).getCompound(0).putInt("Quantity", 27 * 64);
            var split = MasterStore.handle(merchant, large);
            test.assertTrue(split.hasUUID("Token") && split.getInt("Trips") == 2 && split.getLong("Transport") == 2 * FREIGHT,
                    "Do not bundle a basket larger than customs capacity: " + split);
            var quote = morzhegradPacket(merchant, query);
            test.assertTrue("ok".equals(quote.getString("Result")) && quote.hasUUID("Token")
                    && quote.getInt("Trips") == 1 && quote.getLong("Transport") == FREIGHT
                    && quote.getLong("Goods") > 0 && quote.getLong("Total") == quote.getLong("Goods") + FREIGHT
                    && accounts.balance(buyer) == INITIAL + 40,
                    "Quote two products before paying: " + quote);
            plan.put("Quote", quote);
        }).thenIdle(6).thenExecute(() -> {
            var quote = plan.getCompound("Quote");
            var confirm = morzhegradConfirmation(query, quote);
            var reply = morzhegradPacket(merchant, confirm);
            test.assertTrue("ok".equals(reply.getString("Result")) && reply.hasUUID("OrderId"),
                    "Checkout must accept the live train and destination: " + reply);
            plan.putUUID("Id", reply.getUUID("OrderId"));
            plan.putLong("Total", quote.getLong("Total"));
            plan.putInt("Trips", quote.getInt("Trips"));
            var repeat = MasterStore.handle(merchant, confirm.copy());
            test.assertTrue(repeat.hasUUID("OrderId") && plan.getUUID("Id").equals(repeat.getUUID("OrderId"))
                    && accounts.balance(buyer) == INITIAL + 40 - plan.getLong("Total")
                    && receiver.isEmpty() && merchant.getInventory().countItem(Items.STONE) == 0,
                    "Double confirmation must hold the total once and must never dispense items directly: " + repeat);
            var orders = MasterStore.handle(merchant, morzhegradRequest("STORE_ORDERS")).getList("Rows", Tag.TAG_COMPOUND);
            test.assertTrue(orders.size() == 1 && orders.getCompound(0).getUUID("Id").equals(plan.getUUID("Id"))
                    && orders.getCompound(0).getLong("Total") == plan.getLong("Total")
                    && orders.getCompound(0).getList("Cart", Tag.TAG_COMPOUND).size() == 2,
                    "One traceable basket with two products: " + orders);
            test.assertTrue(MasterStore.handle(carrier, morzhegradRequest("STORE_ORDERS"))
                    .getList("Rows", Tag.TAG_COMPOUND).isEmpty(), "Carrier cannot browse customer orders");
        }).thenWaitUntil(() -> {
            // Count physical stops, independently of quoted trips, the manifest and parcel count.
            boolean present = shop.station().getStation().getPresentTrain() != null;
            if (present && !plan.getBoolean("AtStation")) plan.putInt("Arrivals", plan.getInt("Arrivals") + 1);
            plan.putBoolean("AtStation", present);
            var deliveries = registry.all().stream()
                    .filter(shipment -> shipment.sourceWarehouse().equals(town.warehouse().id())).toList();
            test.assertTrue(deliveries.size() == 2 && deliveries.stream().allMatch(shipment ->
                            shipment.stage() == CargoShipmentRegistry.Stage.COMPLETED && shipment.physicalComplete()
                            && shipment.parcelCount() == 1
                            && shipment.destinationWarehouse().equals(shop.warehouse().id()) && shipment.fleet()
                            && shipment.history().stream().anyMatch(event -> event.startsWith("IN_TRANSIT"))
                            && shipment.history().stream().anyMatch(event -> event.startsWith("UNLOADED"))),
                    "Awaiting import trains: " + deliveries.stream().map(CargoShipmentRegistry.Shipment::history).toList()
                            + " / " + MasterCityTradeService.book(server).store.orders.get(plan.getUUID("Id")).getString("Problem"));
        }).thenIdle(40).thenExecute(() -> {
            var orders = MasterStore.handle(merchant, morzhegradRequest("STORE_ORDERS")).getList("Rows", Tag.TAG_COMPOUND);
            test.assertTrue(orders.size() == 1 && "DELIVERED".equals(orders.getCompound(0).getString("Status"))
                            && !orders.getCompound(0).getBoolean("CanCancel")
                            && receiver.countItem(Items.STONE) == 4 && receiver.countItem(casing) == 2
                            && merchant.getInventory().countItem(Items.STONE) == 0 && merchant.getInventory().countItem(casing) == 0,
                    "Both requested products arrived in the warehouse by train: " + orders);
            test.assertTrue(accounts.balance(buyer) == INITIAL + 40 - plan.getLong("Total")
                    && MasterCityTradeService.book(server).importRevenue() == plan.getCompound("Quote").getLong("Goods")
                    && accounts.balance(OwnerRef.player(carrier.getUUID())) == 2 * FREIGHT,
                    "Exactly one buyer charge, one freight fee for both products plus the earlier export");
            test.assertTrue(plan.getInt("Arrivals") == plan.getInt("Trips"),
                    "Quoted and actual arrivals differ: " + plan.getInt("Trips") + " / " + plan.getInt("Arrivals"));
            com.mojang.logging.LogUtils.getLogger().info(
                    "PASS Morzhegrad import: 4 stone, 2 andesite casings, {} CR, 2 parcels, train arrivals: {}",
                    plan.getLong("Total"), plan.getInt("Arrivals"));
        });
    }

    private static CompoundTag morzhegradConfirmation(CompoundTag query, CompoundTag quote) {
        var confirm = query.copy();
        confirm.putString("Action", "STORE_BUY");
        confirm.putUUID("Request", UUID.randomUUID());
        confirm.putBoolean("Confirmed", true);
        confirm.putUUID("Token", quote.getUUID("Token"));
        return confirm;
    }

    private static void testMorzhegradCancellation(GameTestHelper test, GameTestSequence sequence,
                                                   ServerPlayer merchant, ServerPlayer carrier, Terminal shop) {
        var level = test.getLevel();
        var server = level.getServer();
        var accounts = EconomyManager.get(level).accounts();
        var buyer = OwnerRef.player(merchant.getUUID());
        var before = new CompoundTag();
        var request = morzhegradCart(shop, "minecraft:stone");
        sequence.thenExecute(() -> {
            before.putLong("Balance", accounts.balance(buyer));
            var quote = MasterStore.handle(merchant, request);
            test.assertTrue(quote.hasUUID("Token"), "Reorder for cancellation: " + quote);
            var order = MasterStore.handle(merchant, morzhegradConfirmation(request, quote));
            test.assertTrue(order.hasUUID("OrderId") && accounts.balance(buyer)
                            == before.getLong("Balance") - quote.getLong("Total"), "Fresh basket reserved");
            var snapshot = MasterCityTradeService.book(server).save().getCompound("Store");
            var restored = new MasterStoreBook();
            restored.load(snapshot);
            test.assertTrue(restored.active.contains(order.getUUID("OrderId")) && restored.save().equals(snapshot),
                    "Pending basket survives an NBT round trip");
            var cancel = morzhegradRequest("STORE_CANCEL");
            cancel.putBoolean("Confirmed", true);
            cancel.putUUID("OrderId", order.getUUID("OrderId"));
            var guest = MasterStore.handle(carrier, cancel.copy());
            test.assertTrue(!"ok".equals(guest.getString("Result")) && accounts.balance(buyer)
                            == before.getLong("Balance") - quote.getLong("Total"), "A stranger cannot cancel the order");
            cancel.putUUID("Request", UUID.randomUUID());
            var result = MasterStore.handle(merchant, cancel);
            test.assertTrue("ok".equals(result.getString("Result")), "Cancel pending order: " + result);
            MasterStore.handle(merchant, cancel.copy());
        }).thenWaitUntil(() -> test.assertTrue(accounts.balance(buyer) == before.getLong("Balance")
                        && MasterCityTradeService.book(server).store.active.isEmpty(),
                "The full price including all freight must be returned")).thenIdle(25).thenExecute(() -> {
            var receiver = (BarrelBlockEntity) level.getBlockEntity(shop.sink());
            test.assertTrue(receiver.countItem(Items.STONE) == 4 && accounts.balance(buyer) == before.getLong("Balance")
                    && accounts.balance(OwnerRef.player(carrier.getUUID())) == 2 * FREIGHT,
                    "No delivery, duplicate refund or carrier payment on pre-dispatch cancellation");
            com.mojang.logging.LogUtils.getLogger().info("PASS Morzhegrad cancellation: refunded basket and freight once");
        });
    }

    private static void testMorzhegradInterruptedImport(GameTestHelper test, GameTestSequence sequence,
                                                        ServerPlayer merchant, Terminal shop) {
        var server = test.getLevel().getServer();
        var economy = EconomyManager.get(test.getLevel());
        var buyer = OwnerRef.player(merchant.getUUID());
        var book = MasterCityTradeService.book(server);
        var before = new CompoundTag();
        sequence.thenExecute(() -> {
            before.putLong("Balance", economy.accounts().balance(buyer));
            before.putLong("Created", book.createdUnits());
            before.put("Contents", MasterCityTradeService.buffer(server).buffer()
                    .save(server.registryAccess()).getCompound("Contents").copy());
            var cart = morzhegradCart(shop, "minecraft:stone");
            var quote = MasterStore.handle(merchant, cart);
            test.assertTrue(quote.hasUUID("Token"), "Quote interrupted import: " + quote);
            var paid = MasterStore.handle(merchant, morzhegradConfirmation(cart, quote));
            test.assertTrue(paid.hasUUID("OrderId") && economy.accounts().balance(buyer)
                            == before.getLong("Balance") - quote.getLong("Total"), "Real payment held before interruption");
            var key = paid.getUUID("OrderId");
            before.putUUID("OrderId", key);
            // Model a server stop between saving the intent and writing the physical customs receipt.
            // Only the two saved intent fields are injected. No inventory or payment is synthesized.
            var saved = book.save();
            var order = saved.getCompound("Store").getList("Orders", Tag.TAG_COMPOUND).stream()
                    .map(CompoundTag.class::cast).filter(row -> key.equals(row.getUUID("Id"))).findFirst().orElseThrow();
            var first = MasterStoreBook.legs(order).getCompound(0);
            first.putUUID("Receipt", MasterCityTradeService.stable("store-import/" + first.getUUID("Shipment")));
            first.putInt("Import", first.getInt("Quantity"));
            book.load(saved);
        }).thenIdle(25).thenExecute(() -> {
            var key = before.getUUID("OrderId");
            var view = MasterStore.handle(merchant, morzhegradRequest("STORE_ORDERS"));
            var entry = view.getList("Rows", Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                    .filter(row -> key.equals(row.getUUID("Id"))).findFirst().orElseThrow();
            test.assertTrue(entry.getBoolean("CanCancel") && !entry.hasUUID("Shipment"),
                    "The buyer can cancel the unresolved import: " + entry);
            var cancel = morzhegradRequest("STORE_CANCEL");
            cancel.putUUID("OrderId", key);
            cancel.putBoolean("Confirmed", true);
            var result = morzhegradPacket(merchant, cancel);
            test.assertTrue("ok".equals(result.getString("Result")), "Cancel missing receipt: " + result);
        }).thenIdle(30).thenExecute(() -> {
            var order = book.store.orders.get(before.getUUID("OrderId"));
            test.assertTrue(order.getBoolean("Closed") && economy.accounts().balance(buyer) == before.getLong("Balance")
                            && book.createdUnits() == before.getLong("Created")
                            && MasterCityTradeService.buffer(server).buffer().save(server.registryAccess())
                                    .getCompound("Contents").equals(before.get("Contents")),
                    "Missing receipt must permit one full refund without minting any stock");
            for (Tag raw : MasterStoreBook.legs(order)) {
                var id = ((CompoundTag)raw).getUUID("Shipment");
                test.assertTrue(CargoShipmentRegistry.get(server).find(id).isEmpty()
                                && economy.cargo().order(id).orElseThrow().state() == CargoCommerceBook.State.REFUNDED,
                        "Neither line may dispatch after an interrupted import");
            }
            com.mojang.logging.LogUtils.getLogger().info("PASS Morzhegrad interrupted import: no stock, no dispatch, full refund");
        });
    }

    private static CompoundTag morzhegradMarketRate(ServerPlayer customer, String id) {
        var request = morzhegradRequest("STORE_VIEW");
        request.putString("Product", id);
        request.putString("Search", id);
        var page = MasterStore.handle(customer, request);
        return page.getList("Rows", Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                .filter(row -> id.equals(row.getString("Id"))).findFirst().orElseThrow();
    }

    /** Exercise a distinct commodity so a previous import or a manual rule cannot move this quote. */
    private static void testMorzhegradPriceChange(GameTestHelper test, GameTestSequence sequence,
                                                  ServerPlayer merchant, ServerPlayer carrier, Terminal shop) {
        var level = test.getLevel();
        var server = level.getServer();
        var accounts = EconomyManager.get(level).accounts();
        var buyer = OwnerRef.player(merchant.getUUID());
        var book = MasterCityTradeService.book(server);
        var receiver = (BarrelBlockEntity) level.getBlockEntity(shop.sink());
        var plan = new CompoundTag();
        String id = "minecraft:iron_block";
        int units = 128;
        var query = morzhegradCart(shop, id);
        var lines = query.getList("Cart", Tag.TAG_COMPOUND);
        lines.removeLast();
        lines.getCompound(0).putInt("Quantity", units);
        sequence.thenExecute(() -> {
            var customs = MasterCityTradeService.buffer(server).inventory();
            for (int slot = 0; slot < 2; slot++) {
                test.assertTrue(customs.insertItem(slot, new ItemStack(Items.IRON_BLOCK, 64), false).isEmpty(),
                        "Stock two stacks of iron blocks in the city's physical inventory");
            }
        }).thenWaitUntil(() -> test.assertTrue(MasterStoreDelivery.free(server, MasterCityTradeService.warehouse(server),
                Items.IRON_BLOCK.getDefaultInstance()) == units, "Stock Link must discover the existing city stock"))
        .thenExecute(() -> {
            long ask = morzhegradMarketRate(merchant, id).getLong("Price");
            plan.putLong("Price", ask);
            plan.putLong("CreatedUnits", book.createdUnits());
            plan.putLong("Balance", accounts.balance(buyer));
            var quote = morzhegradPacket(merchant, query);
            var row = quote.getList("Rows", Tag.TAG_COMPOUND).getCompound(0);
            test.assertTrue(ask > 0 && quote.hasUUID("Token") && quote.getLong("Total") == units * ask + FREIGHT
                            && row.getInt("Stock") == units && row.getInt("Import") == 0,
                    "Quote must use existing stock and one train: " + quote);
            plan.put("Quote", quote);
        }).thenIdle(8).thenExecute(() -> {
            test.assertTrue(morzhegradMarketRate(merchant, id).getLong("Price") == plan.getLong("Price")
                            && accounts.balance(buyer) == plan.getLong("Balance") && book.store.history(id).isEmpty(),
                    "A quote alone cannot change balance, demand or price");
            var confirm = morzhegradConfirmation(query, plan.getCompound("Quote"));
            var order = morzhegradPacket(merchant, confirm);
            test.assertTrue(order.hasUUID("OrderId"), "Accept in-stock offer: " + order);
            var key = order.getUUID("OrderId");
            plan.putUUID("Order", key);
            // Reload the actual trade book, including the pending paid basket, before the next game tick.
            var file = java.nio.file.Path.of("morzhegrad-before-dispatch.nbt");
            try {
                NbtIo.writeCompressed(book.save(), file);
                book.load(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
            } catch (java.io.IOException failure) {
                throw new AssertionError("Reload the trade book", failure);
            }
            var replay = MasterStore.handle(merchant, confirm);
            test.assertTrue(book.store.active.contains(key) && replay.getUUID("OrderId").equals(key)
                            && accounts.balance(buyer) == plan.getLong("Balance") - plan.getCompound("Quote").getLong("Total")
                            && morzhegradMarketRate(merchant, id).getLong("Price") == plan.getLong("Price"),
                    "A replay after recovery must not charge twice or move the market before delivery");
        }).thenWaitUntil(() -> test.assertTrue(book.store.active.isEmpty() && receiver.countItem(Items.IRON_BLOCK) == units,
                "Waiting for the in-stock shipment after NBT reload"))
        .thenIdle(30).thenExecute(() -> {
            var row = morzhegradMarketRate(merchant, id);
            var order = book.store.orders.get(plan.getUUID("Order"));
            var trip = MasterStoreBook.legs(order).getCompound(0);
            var shipment = CargoShipmentRegistry.get(server).find(trip.getUUID("Shipment")).orElseThrow();
            test.assertTrue(shipment.fleet() && shipment.physicalComplete() && shipment.delivered() == units
                            && !trip.hasUUID("Receipt") && book.createdUnits() == plan.getLong("CreatedUnits")
                            && accounts.balance(buyer) == plan.getLong("Balance") - plan.getCompound("Quote").getLong("Total")
                            && accounts.balance(OwnerRef.player(carrier.getUUID())) == 3 * FREIGHT,
                    "City stock moved without any new customs creation or duplicate charge");
            test.assertTrue(row.getLong("Price") > plan.getLong("Price") && book.store.history(id).size() == 1,
                    "One confirmed delivery raises the live price exactly once: " + row);
            MasterCityTradeService.run(server, null);
        }).thenIdle(40).thenExecute(() -> {
            var row = morzhegradMarketRate(merchant, id);
            test.assertTrue(row.hasUUID("Contract") && row.getLong("Bid") > 0 && row.getLong("Bid") < row.getLong("Price"),
                    "The city should post a public replenishment contract below the new sale price: " + row);
            var contract = book.contract(row.getUUID("Contract")).orElseThrow();
            test.assertTrue(contract.state() == MasterCityTradeBook.ContractState.OPEN && contract.quantity() > 0
                            && book.store.automatic.contains(contract.policy()) && contract.price() == row.getLong("Bid"),
                    "The displayed bid points to a real open purchase contract");
            com.mojang.logging.LogUtils.getLogger().info(
                    "PASS Morzhegrad price: {} iron blocks from stock, NBT reload, {} -> {} CR, public bid {} x {} CR",
                    units, plan.getLong("Price"), row.getLong("Price"), contract.quantity(), contract.price());
        });
    }

    private static void testMorzhegradPickup(GameTestHelper test, GameTestSequence sequence,
                                             ServerPlayer merchant, ServerPlayer carrier, Terminal shop) {
        var level = test.getLevel();
        var server = level.getServer();
        var customer = CargoSetupGameTest.player(level, "ParcelBuyer");
        var buyer = OwnerRef.player(customer.getUUID());
        var accounts = EconomyManager.get(level).accounts();
        var registry = CargoWarehouseRegistry.get(server);
        var counter = shop.sink();
        var terms = morzhegradCart(shop, "minecraft:bricks");
        terms.getList("Cart", Tag.TAG_COMPOUND).removeLast();
        terms.putBoolean("Pickup", true);
        var plan = new CompoundTag();
        sequence.thenExecute(() -> {
            accounts.credit(buyer, INITIAL);
            test.assertTrue(registry.detachReceiver(merchant, shop.warehouse().id()), "Detach the empty receiving packager");
            var barrel = (BarrelBlockEntity) level.getBlockEntity(counter);
            for (int i = 0; i < barrel.getContainerSize(); i++) {
                if (!barrel.getItem(i).isEmpty())
                    test.assertTrue(merchant.getInventory().add(barrel.removeItemNoUpdate(i)), "Move paid stock to the owner");
            }
            level.setBlockAndUpdate(counter, CargoBlocks.PICKUP.get().defaultBlockState());
            test.assertTrue(registry.attachReceiverAt(merchant, shop.warehouse().id(), shop.warehouse().receiver()),
                    "Publish a counter under a different owner");
            var view = MasterStore.handle(customer, morzhegradRequest("STORE_VIEW"));
            test.assertTrue(view.getList("PickupPoints", Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                            .anyMatch(row -> shop.warehouse().id().toString().equals(row.getString("Value"))
                                    && row.contains("Location") && !row.getBoolean("Unavailable")),
                    "Morzhegrad lists third-party public counters");
            var stale = MasterStore.handle(customer, terms);
            test.assertTrue(stale.hasUUID("Token"), "Pickup quotation: " + stale);
            registry.setPickupOpen(merchant, shop.warehouse().id(), false);
            assertStoreRefusal(test, customer, morzhegradConfirmation(terms, stale), "delivery_receiver_unavailable");
            registry.setPickupOpen(merchant, shop.warehouse().id(), true);
            terms.putUUID("Request", UUID.randomUUID());
            var quote = MasterStore.handle(customer, terms);
            test.assertTrue(quote.hasUUID("Token"), "Fresh quote for reopened pickup point: " + quote);
            var order = MasterStore.handle(customer, morzhegradConfirmation(terms, quote));
            test.assertTrue(order.hasUUID("OrderId"), "Checkout at the public counter: " + order);
            plan.putLong("Total", quote.getLong("Total"));
            for (var actor : List.of(customer, merchant))
                actor.setPos(counter.getX() + .5, counter.getY(), counter.getZ() + 1.5);
        }).thenWaitUntil(() -> test.assertTrue(
                        !CargoDeliveryReceipts.pickupView(customer, counter, false).getList("Rows", Tag.TAG_COMPOUND).isEmpty()
                                && MasterCityTradeService.book(server).store.active.isEmpty(),
                "Awaiting receipt at the public counter")).thenExecute(() -> {
            var receipts = CargoDeliveryReceipts.get(server);
            var rows = CargoDeliveryReceipts.pickupView(customer, counter, false).getList("Rows", Tag.TAG_COMPOUND);
            var parcel = rows.getCompound(0).getUUID("Parcel");
            test.assertTrue(rows.size() == 1 && customer.getInventory().countItem(Items.BRICKS) == 0
                            && CargoDeliveryReceipts.pickupView(merchant, counter, false)
                                    .getList("Rows", Tag.TAG_COMPOUND).isEmpty() && !receipts.claim(merchant, counter, parcel),
                    "Only the buyer can see and collect the parcel");
            test.assertTrue(receipts.claim(customer, counter, parcel) && !receipts.claim(customer, counter, parcel)
                            && customer.getInventory().countItem(Items.BRICKS) == 4
                            && accounts.balance(buyer) == INITIAL - plan.getLong("Total")
                            && accounts.balance(OwnerRef.player(carrier.getUUID())) == 4 * FREIGHT,
                    "Personal collection and carrier payment happen once");
            com.mojang.logging.LogUtils.getLogger().info("PASS Morzhegrad pickup: third-party counter, 4 bricks collected once");
        });
    }

    record Terminal(CargoWarehouseRegistry.Warehouse warehouse, StationBlockEntity station,
                            BlockPos source, BlockPos sink, BlockPos router) {
        void link(GameTestHelper test, ServerPlayer owner) {
            var level = test.getLevel();
            station.updateName(warehouse.name());
            var pos = router.above();
            level.setBlockAndUpdate(pos, create("white_postbox"));
            var box = (PostboxBlockEntity) level.getBlockEntity(pos);
            box.addressFilter = CargoAddress.postboxFilter(warehouse.point());
            box.target = new TrainStationFrogportTarget(station.getBlockPos().subtract(pos));
            box.target.register(box, level, pos);
            aim(owner, station.getBlockPos());
            test.assertTrue(CargoLineRegistry.get(level.getServer()).attachStation(owner, warehouse.point()),
                    "Attach postbox and station to " + warehouse.name());
        }

        CompoundTag supplyTerms() {
            var terms = new CompoundTag();
            terms.putString("Source", warehouse.id().toString());
            terms.putString("Quantity", "4");
            return terms;
        }
    }

    static Terminal terminalAtMorzhegrad(GameTestHelper test, ServerPlayer actor, BlockPos router, boolean port) {
        var level = test.getLevel();
        var server = level.getServer();
        String name = port ? "Morzhegrad West" : "Quarry East";
        var point = CargoPointRegistry.create(server, actor.getUUID(), name);
        var block = CargoBlocks.ROUTER.get();
        level.setBlockAndUpdate(router, block.defaultBlockState());
        block.setPlacedBy(level, router, block.defaultBlockState(), actor, new ItemStack(block));
        test.assertTrue(CargoPointRegistry.bindRouter(actor, point.id(), level, router), "Bind " + name);

        var stationPos = router.north(2);
        level.setBlockAndUpdate(stationPos, create("track_station"));
        var station = (StationBlockEntity) level.getBlockEntity(stationPos);
        var settings = new CompoundTag();
        settings.putUUID("Id", UUID.randomUUID());
        settings.put("TargetTrack", NbtUtils.writeBlockPos(new BlockPos(0, 0, -4)));
        settings.putBoolean("TargetDirection", port);
        settings.putBoolean("Ortho", true);
        station.edgePoint.read(settings, level.registryAccess(), false);

        var sender = router.south().above();
        var receiver = router.north().below();
        var packager = create("packager").setValue(BlockStateProperties.FACING, Direction.EAST);
        level.setBlockAndUpdate(sender.west(), port ? CargoBlocks.CUSTOMS_BUFFER.get().defaultBlockState() : Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(sender, packager);
        level.setBlockAndUpdate(receiver.west(), Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(receiver, packager);
        var hopper = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(sender.below(), hopper);
        level.setBlockAndUpdate(router.below(), hopper);
        var link = sender.above();
        level.setBlockAndUpdate(link, create("stock_link").setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR));
        var ticker = router.south(4);
        level.setBlockAndUpdate(ticker.below(), Blocks.STONE.defaultBlockState());
        var counter = new ItemStack(CargoBlocks.TICKER_ITEM.get());
        actor.setItemInHand(InteractionHand.MAIN_HAND, counter);
        aim(actor, link);
        test.assertTrue(counter.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(link), Direction.UP, link, false))).consumesAction()
                && LogisticallyLinkedBlockItem.networkFromStack(counter) != null, "Tune Stock Link");
        aim(actor, ticker);
        test.assertTrue(counter.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(ticker.below()), Direction.UP, ticker.below(), false))).consumesAction(),
                "Place freight ticker");
        actor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        var registry = CargoWarehouseRegistry.get(server);
        var warehouse = registry.register(actor, point.id(), name, OwnerRef.player(actor.getUUID()));
        test.assertTrue(registry.attachReceiverAt(actor, warehouse.id(), new CargoInfrastructure.Location(
                level.dimension().location(), receiver)), "Bind receiver");
        return new Terminal(registry.find(warehouse.id()).orElseThrow(), station, sender.west(), receiver.west(), router);
    }

    static void loadMorzhegradTrain(GameTestHelper test, ServerPlayer carrier, StationBlockEntity from) {
        var level = test.getLevel();
        test.assertTrue(from.enterAssemblyMode(carrier), "Enter train assembly");
        var bogey = from.edgePoint.getGlobalPosition().relative(from.getAssemblyDirection()).above();
        level.setBlockAndUpdate(bogey, create("small_bogey").setValue(AbstractBogeyBlock.AXIS, Direction.Axis.X));
        var burner = bogey.above();
        level.setBlockAndUpdate(bogey.west(), create("railway_casing"));
        level.setBlockAndUpdate(bogey.east(), create("railway_casing"));
        level.setBlockAndUpdate(burner, create("blaze_burner")
                .setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING));
        level.setBlockAndUpdate(burner.east(), create("controls").setValue(ControlsBlock.FACING, Direction.WEST));
        level.setBlockAndUpdate(burner.west(), create("controls").setValue(ControlsBlock.FACING, Direction.EAST));
        level.setBlockAndUpdate(burner.south(), create("blue_seat"));
        level.setBlockAndUpdate(bogey.south(), Blocks.BARREL.defaultBlockState());
        var min = bogey.offset(-1, 0, 0);
        var max = bogey.offset(2, 2, 2);
        level.addFreshEntity(new SuperGlueEntity(level, new AABB(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ())));
        from.assemble(carrier.getUUID());
        from.exitAssemblyMode();
    }

    private static void aim(ServerPlayer actor, BlockPos pos) {
        actor.moveTo(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 90);
    }

    private static BlockState create(String name) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", name)).defaultBlockState();
    }
}
