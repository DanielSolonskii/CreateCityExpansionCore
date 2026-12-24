package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.CargoTrainRegistry.AccessMode;
import com.example.examplemod.cargo.*;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import com.simibubi.create.content.logistics.packagePort.PackagePortTarget.TrainStationFrogportTarget;
import com.simibubi.create.content.logistics.packagePort.postbox.PostboxBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import com.example.examplemod.economy.EconomyManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class PublicTradeGameTest {
    private static CompoundTag namedOffer(CompoundTag response,UUID id) {
        for(var tag:response.getList("Offers",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)tag;
            if(row.getString("Kind").equals("offer") && row.getUUID("OpenId").equals(id))return row;
        }
        return new CompoundTag();
    }
    private static boolean cappedOfferPage(CompoundTag response) {
        // The map shares this list with contracts and intakes, each with a separate cap.
        var rows = response.getList("Offers", Tag.TAG_COMPOUND);
        return rows.size() <= PublicTradeMap.MAX_ROWS && rows.stream().map(CompoundTag.class::cast)
                .filter(row -> row.getString("Kind").equals("offer")).count() == PublicTradeMap.PER_KIND;
    }

    @GameTest(template="auger_empty",timeoutTicks=300)
    public static void publishedTermsAndPrivatePlaces(GameTestHelper h){
        var level=h.getLevel(); var server=level.getServer();
        var viewer=new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"TradeGuest"),ClientInformation.createDefault());
        var seller=OwnerRef.player(UUID.randomUUID());
        var warehouse=UUID.randomUUID();
        var point=UUID.randomUUID();
        var existing=CargoWarehouseRegistry.get(server).save(new CompoundTag(),server.registryAccess());
        var entry=new CompoundTag();
        entry.putUUID("Id",warehouse);entry.putString("Name","Private staging dock");entry.putUUID("Creator",seller.id());
        entry.putUUID("Point",point);entry.putUUID("Instance",UUID.randomUUID());entry.putUUID("Network",UUID.randomUUID());
        var source=new CargoInfrastructure.Location(level.dimension().location(),new BlockPos(89999,85,-89999));
        entry.put("Ticker",source.save());
        existing.getList("Entries",Tag.TAG_COMPOUND).add(entry);
        // Load the same metadata format as a pre-existing save. No loaded block is needed for a published offer.
        server.overworld().getDataStorage().set("ccec_cargo_warehouses",CargoWarehouseRegistry.load(existing,server.registryAccess()));
        var book=EconomyManager.get(server.overworld()).cargo(); var id=UUID.randomUUID();
        var stack=Items.IRON_INGOT.getDefaultInstance();
        book.publish(id,seller.id(),seller,warehouse,(CompoundTag)stack.save(server.registryAccess()),"Iron offer",15,3);
        var req=new CompoundTag();req.putString("Dimension",level.dimension().location().toString());req.putString("Search","minecraft:iron_ingot");
        var result=namedOffer(PublicTradeMap.snapshot(viewer,req),id);
        h.assertTrue(result.getInt("Quantity")==15 && result.getLong("UnitPrice")==3 && !result.contains("Location") && !result.contains("Place")
                && !result.contains("Stock") && !result.contains("Orders"),"published terms do not expose private warehouse");
        UUID secondOffer = UUID.randomUUID();
        UUID hiddenOffer = UUID.randomUUID();
        var secondSeller = OwnerRef.player(UUID.randomUUID());
        var itemTag = (CompoundTag) stack.save(server.registryAccess());
        book.publish(secondOffer, secondSeller.id(), secondSeller, warehouse, itemTag, "Iron offer", 8, 5);
        book.publish(hiddenOffer, seller.id(), seller, warehouse, itemTag, "Iron offer", 8, 1);
        var owners=CargoOwners.get(server);
        h.assertTrue(owners.change(server, seller.id(), "offer/" + hiddenOffer, seller.id(), AccessMode.PUBLIC,
                new CargoOwners.Access(seller, AccessMode.PRIVATE, Set.of(), Set.of())), "restrict marketplace offer");
        var marketRequest = new CompoundTag();
        marketRequest.putString("Search", "Iron offer");
        var products = CargoMarket.view(viewer, marketRequest).getList("Rows", Tag.TAG_COMPOUND);
        h.assertTrue(products.size() == 1 && products.getCompound(0).getInt("Offers") == 2
                && products.getCompound(0).getLong("Price") == 3, "group public offers by item and hide private terms");
        marketRequest.putString("Product", products.getCompound(0).getString("Product"));
        var listings = CargoMarket.view(viewer, marketRequest).getList("Rows", Tag.TAG_COMPOUND);
        h.assertTrue(listings.size() == 2 && listings.stream().map(CompoundTag.class::cast)
                .noneMatch(row -> row.getUUID("Id").equals(hiddenOffer)), "product shows only visible sellers");
        book.close(secondOffer);
        book.close(hiddenOffer);
        var publicAccess=new CargoOwners.Access(seller,AccessMode.PUBLIC,Set.of(),Set.of());
        var privateAccess=new CargoOwners.Access(seller,AccessMode.PRIVATE,Set.of(),Set.of());
        h.assertTrue(owners.change(server,seller.id(),"warehouse/"+warehouse,seller.id(),AccessMode.PRIVATE,publicAccess),"publish warehouse access");
        var located=PublicTradeMap.lookup(viewer,"offer",id);
        h.assertTrue(located!=null && source.save().equals(located.getCompound("Location")),"permitted warehouse opens from current lookup");
        h.assertTrue(owners.change(server,seller.id(),"offer/"+id,seller.id(),AccessMode.PUBLIC,privateAccess),"restrict offer");
        h.assertTrue(PublicTradeMap.lookup(viewer,"offer",id)==null && namedOffer(PublicTradeMap.snapshot(viewer,req),id).isEmpty(),
                "old marker and new search both lose the offer");
        h.assertTrue(owners.change(server,seller.id(),"offer/"+id,seller.id(),AccessMode.PUBLIC,publicAccess),"re-publish offer");
        h.assertTrue(book.close(id) && PublicTradeMap.lookup(viewer,"offer",id)==null,"closed public offer is unavailable");
        var iron = (CompoundTag)stack.save(server.registryAccess());
        var published=new ArrayList<UUID>();
        for(int i=0;i<=PublicTradeMap.PER_KIND;i++){
            UUID listing=UUID.randomUUID();published.add(listing);
            book.publish(listing,seller.id(),seller,warehouse,iron,"Iron "+i,1,3);
        }
        var page=PublicTradeMap.snapshot(viewer,req);
        h.assertTrue(cappedOfferPage(page),"public offer page remains capped");
        UUID offPage=published.stream().filter(listing->namedOffer(page,listing).isEmpty()).findFirst().orElseThrow();
        var restore=req.copy();restore.putString("SelectedKind","offer");restore.putUUID("SelectedObject",offPage);
        var exact=PublicTradeMap.snapshot(viewer,restore);
        h.assertTrue(cappedOfferPage(exact) &&
                exact.getCompound("SelectedTrade").getUUID("OpenId").equals(offPage),"selected off-page public card is independently confirmed");
        restore.putString("Search","no matching terms");
        exact=PublicTradeMap.snapshot(viewer,restore);
        h.assertTrue(exact.getList("Offers",Tag.TAG_COMPOUND).isEmpty() && exact.getCompound("SelectedTrade").getUUID("OpenId").equals(offPage),
                "restoring a card leaves the current search unchanged");
        h.assertTrue(owners.change(server,seller.id(),"offer/"+offPage,seller.id(),AccessMode.PUBLIC,privateAccess),"revoke selected offer");
        h.assertTrue(!PublicTradeMap.snapshot(viewer,restore).contains("SelectedTrade"),"retained identifiers cannot recover a withdrawn card");
        published.forEach(book::close);
        var restrictedIds = new HashSet<UUID>();
        for (int i = 0; i < 512; i++) {
            UUID hidden = UUID.randomUUID();
            restrictedIds.add(hidden);
            book.publish(hidden,seller.id(),seller,warehouse,iron,"Restricted",1,3);
            h.assertTrue(owners.change(server,seller.id(),"offer/"+hidden,seller.id(),AccessMode.PUBLIC,privateAccess),"restrict listing");
        }
        var latest = UUID.randomUUID();
        book.publish(latest,seller.id(),seller,warehouse,iron,"Published",1,3);
        var firstPage = PublicTradeMap.snapshot(viewer,req).getList("Offers",Tag.TAG_COMPOUND);
        h.assertTrue(firstPage.stream().map(CompoundTag.class::cast).noneMatch(row -> row.hasUUID("OpenId") && restrictedIds.contains(row.getUUID("OpenId"))),
                "the first bounded scan exposes no private listings");
        h.assertTrue(firstPage.stream().map(CompoundTag.class::cast).noneMatch(row -> row.hasUUID("OpenId") && latest.equals(row.getUUID("OpenId"))),
                "the first bounded scan stops before the final public listing");
        h.assertTrue(!namedOffer(PublicTradeMap.snapshot(viewer,req),latest).isEmpty(),
                "the next bounded scan reaches a public offer behind 512 private listings");
        h.succeed();
    }

    private record Seller(ServerPlayer actor, CargoWarehouseRegistry.Warehouse warehouse,
                          PackagerBlockEntity packager, BarrelBlockEntity stock) {}

    @GameTest(template = "auger_empty", timeoutTicks = 450)
    public static void marketplacePurchaseWithPhysicalReceipt(GameTestHelper test) {
        physicalPurchase(test, false, false);
    }

    @GameTest(template = "atlas_interchange", timeoutTicks = 1200)
    public static void marketplacePurchaseByTrain(GameTestHelper test) {
        physicalPurchase(test, true, false);
    }

    @GameTest(template = "atlas_interchange", timeoutTicks = 1200, batch = "parcel_counter")
    public static void pickupPurchaseByCharter(GameTestHelper test) {
        physicalPurchase(test, true, true);
    }

    /** Two sellers of the same item, three real counters, one local buyer without a warehouse or a train. */
    @GameTest(template = "auger_empty", timeoutTicks = 450, batch = "shop_pickup")
    public static void localShopCounter(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var buyer = player(level, "ShopCustomer");
        var merchant = player(level, "ShopMerchant");
        var other = player(level, "OtherMerchant");
        var point = CargoPointRegistry.create(server, merchant.getUUID(), "Local shops");
        var base = test.absolutePos(new BlockPos(1, 2, 1));
        var routerPos = base.offset(1, 0, 1);
        place(level, merchant, routerPos, CargoBlocks.ROUTER.get().defaultBlockState());
        var router = (CargoRouterBlockEntity) level.getBlockEntity(routerPos);
        test.assertTrue(CargoPointRegistry.bindRouter(merchant, point.id(), level, routerPos), "Connect the local router");
        var seller = seller(merchant, point.id(), base.offset(2, 0, 3));
        var rival = seller(other, point.id(), base.offset(2, 0, 6));
        var receivers = new ArrayList<PackagerBlockEntity>();
        var outlets = new ArrayList<CargoWarehouseRegistry.Warehouse>();
        for (int i = 0; i < 3; i++) {
            var pos = base.offset(5, 0, 1 + 3 * i);
            receivers.add(packager(level, pos));
            level.setBlockAndUpdate(pos.west(), CargoBlocks.PICKUP.get().defaultBlockState());
            outlets.add(warehouse(i < 2 ? merchant : other, point.id(), pos.east(2), pos));
        }
        var entries = new ArrayList<>(outlets);
        entries.add(seller.warehouse());
        entries.add(rival.warehouse());
        var saved = CargoWarehouseRegistry.get(server).save(new CompoundTag(), server.registryAccess());
        for (var w : entries) {
            var tag = new CompoundTag();
            tag.putUUID("Id", w.id());
            tag.putUUID("Creator", w.creator());
            tag.putUUID("Point", w.point());
            tag.putString("Name", "Local " + entries.indexOf(w));
            tag.put("Ticker", w.ticker().save());
            tag.putUUID("Instance", w.tickerInstance());
            tag.putUUID("Network", w.network());
            saved.getList("Entries", Tag.TAG_COMPOUND).add(tag);
        }
        var registry = CargoWarehouseRegistry.load(saved, server.registryAccess());
        server.overworld().getDataStorage().set("ccec_cargo_warehouses", registry);
        for (var w : outlets) {
            var actor = w.creator().equals(merchant.getUUID()) ? merchant : other;
            test.assertTrue(registry.attachReceiverAt(actor, w.id(), w.receiver()), "Open each physical counter");
        }
        var item = Items.GOLD_INGOT.getDefaultInstance();
        var buyerOwner = OwnerRef.player(buyer.getUUID());
        var sellerOwner = OwnerRef.player(merchant.getUUID());
        var accounts = EconomyManager.get(level).accounts();
        accounts.credit(buyerOwner, 20);
        UUID selected = UUID.randomUUID(), foreign = UUID.randomUUID(), request = UUID.randomUUID();
        UUID shipment = UUID.nameUUIDFromBytes((buyer.getUUID() + "/" + request).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String shop = "PLAYER/" + merchant.getUUID();
        var counter = receivers.get(1).getBlockPos().west();
        UUID interruptedRequest = UUID.randomUUID();
        UUID interrupted = UUID.nameUUIDFromBytes((buyer.getUUID() + "/" + interruptedRequest)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        test.startSequence().thenWaitUntil(() -> test.assertTrue(
                CargoFulfillment.available(server, seller.warehouse(), item) == 12
                        && CargoFulfillment.available(server, rival.warehouse(), item) == 12, "Both shops have actual stock"))
            .thenExecute(() -> {
                var invalid = new CompoundTag();
                invalid.putString("Stock", CargoFulfillment.stockKey(server, item));
                invalid.putString("Quantity", "8");
                invalid.putString("Price", "3");
                invalid.putString("Access", "UNKNOWN");
                assertDenied(test, () -> CargoFulfillment.publish(merchant, seller.warehouse().id(), invalid, selected),
                        "setup_permission");
                test.assertTrue(EconomyManager.get(level).cargo().offer(selected).isEmpty(),
                        "A failed private listing must never become public");
                publish(seller, item, selected, 3);
                publish(rival, item, foreign, 2);
                var catalog = CargoMarket.view(buyer, new CompoundTag());
                var directory = catalog.getList("Shops", Tag.TAG_COMPOUND);
                test.assertTrue(directory.stream().map(CompoundTag.class::cast)
                        .anyMatch(row -> shop.equals(row.getString("Value")) && row.getInt("Offers") == 1),
                        "Shop belongs to the merchant and counts visible offers");
                var query = new CompoundTag();
                query.putString("Shop", shop);
                var store = CargoMarket.view(buyer, query);
                var points = store.getList("PickupPoints", Tag.TAG_COMPOUND);
                test.assertTrue(points.size() == 2 && points.stream().map(CompoundTag.class::cast)
                        .allMatch(p -> shop.equals(p.getString("Shop")) && !p.getBoolean("Unavailable"))
                        && points.stream().map(CompoundTag.class::cast).anyMatch(p ->
                                p.getString("Value").equals(outlets.get(1).id().toString())
                                        && p.getCompound("Location").getLong("Pos") == counter.asLong()),
                        "Map exposes both shop counters, neither the rival counter nor a private source");
                var products = store.getList("Rows", Tag.TAG_COMPOUND);
                test.assertTrue(products.size() == 1 && products.getCompound(0).getLong("Price") == 3,
                        "Another shop's cheaper item cannot leak into this shop");
                query.putString("Product", products.getCompound(0).getString("Product"));
                var values = new CompoundTag();
                values.putString("Pickup", "true");
                values.putString("Destination", outlets.get(1).id().toString());
                values.putString("Quantity", "4");
                query.put("Values", values);
                var offers = CargoMarket.view(buyer, query).getList("Rows", Tag.TAG_COMPOUND);
                test.assertTrue(offers.size() == 1 && offers.getCompound(0).getUUID("Id").equals(selected)
                        && offers.getCompound(0).getLong("Total") == 12 && offers.getCompound(0).getLong("Delivery") == 0,
                        "Four units cost 12 CR delivered locally without a train");
                query.putUUID("Checkout", foreign);
                test.assertTrue(!CargoMarket.view(buyer, query).contains("Checkout"), "Checkout respects the shop filter");
                query.putUUID("Checkout", selected);
                var stale = query.copy();
                stale.getCompound("Values").putString("Destination", outlets.get(2).id().toString());
                test.assertTrue(!CargoMarket.view(buyer, stale).contains("Checkout"),
                        "A stale counter from another shop cannot replace the selected shop's pickup");
                var checkout = CargoMarket.view(buyer, query);
                var terms = checkout.getCompound("Values");
                test.assertTrue(terms.getString("Destination").equals(outlets.get(1).id().toString())
                        && terms.getString("Owner").equals("PLAYER/" + buyer.getUUID())
                        && checkout.getCompound("Checkout").getList("Forms", Tag.TAG_COMPOUND).stream()
                        .map(CompoundTag.class::cast).anyMatch(form -> form.getString("Action").equals("BUY")),
                        "Checkout retains selected pickup and payer");
                for (String amount : List.of("9", "0", "999999999999999999999")) {
                    var invalidAmount = terms.copy();
                    invalidAmount.putString("Quantity", amount);
                    var blocked = CargoFulfillment.quote(buyer, selected, true, invalidAmount);
                    var checks = blocked.getList("Checks", Tag.TAG_COMPOUND);
                    String cause = amount.equals("9") ? "delivery_offer_changed" : "delivery_quantity_invalid";
                    test.assertTrue(!blocked.hasUUID("Token") && blocked.getBoolean("Local") && checks.size() == 1
                            && cause.equals(checks.getCompound(0).getString("Detail"))
                            && "BLOCKED".equals(checks.getCompound(0).getString("Status")),
                            "Show the actual local quantity problem without suggesting a train");
                }
                var quote = CargoFulfillment.quote(buyer, selected, true, terms);
                test.assertTrue(quote.hasUUID("Token") && quote.getLong("Total") == 12
                        && accounts.balance(buyerOwner) == 20, "Quote has no financial side effects");
                var order = new CompoundTag();
                order.putUUID("Selected", selected);
                order.putUUID("Request", request);
                order.putUUID("QuoteToken", quote.getUUID("Token"));
                order.put("Values", terms);
                CargoFulfillment.confirm(buyer, order, true);
                CargoFulfillment.confirm(buyer, order, true);
                var conflict = order.copy();
                conflict.getCompound("Values").putString("Destination", outlets.getFirst().id().toString());
                assertDenied(test, () -> CargoFulfillment.confirm(buyer, conflict, true), "delivery_quote_changed");
                test.assertTrue(accounts.balance(buyerOwner) == 8 && accounts.balance(sellerOwner) == 0,
                        "A duplicate confirmation reserves funds only once");
                var registryView = CargoShipmentRegistry.get(server);
                var dimension = level.dimension().location();
                test.assertTrue(quote.getBoolean("Local") && quote.getCompound("Counter").getLong("Pos") == counter.asLong()
                                && registryView.incomingAt(buyer.getUUID(), dimension, counter) == 1
                                && registryView.incomingAt(merchant.getUUID(), dimension, counter) == 0
                                && registryView.incomingAt(buyer.getUUID(), dimension, receivers.getFirst().getBlockPos().west()) == 0,
                        "Only the buyer sees a pending delivery at the quoted counter");
            })
            .thenWaitUntil(() -> test.assertTrue(!seller.packager().inventory.extractItem(0, 1, true).isEmpty(), "Stock packed"))
            .thenExecute(() -> test.assertTrue(router.inputHandler().insertItem(0,
                    seller.packager().inventory.extractItem(0, 1, false), false).isEmpty(), "Parcel reaches router"))
            .thenWaitUntil(() -> test.assertTrue(!router.inputHandler().extractItem(0, 1, true).isEmpty(), "Local parcel arrived"))
            .thenExecute(() -> {
                var box = router.inputHandler().extractItem(0, 1, false);
                test.assertTrue(!receivers.get(0).unwrapBox(box.copy(), false)
                        && receivers.get(1).unwrapBox(box, false), "Only the selected outlet accepts the box");
            })
            .thenWaitUntil(() -> test.assertTrue(accounts.balance(sellerOwner) == 12, "Seller paid on physical delivery"))
            .thenExecute(() -> {
                var query = new CompoundTag();
                query.putString("Section", "shipments");
                query.putUUID("Selected", shipment);
                var mine = CenterView.snapshot(buyer, query);
                var row = mine.getCompound("SelectedRow");
                test.assertTrue(mine.getInt("WaitingOrders") == 1 && row.getBoolean("Pickup") && row.getBoolean("Waiting")
                                && CargoShipmentRegistry.get(server).incomingAt(buyer.getUUID(), level.dimension().location(), counter) == 0
                                && row.getCompound("Location").getLong("Pos") == counter.asLong(),
                        "Only buyer sees their collection address and waiting count");
                for (var guest : List.of(merchant, other)) {
                    var view = CenterView.snapshot(guest, query);
                    var otherRow = view.getCompound("SelectedRow");
                    test.assertTrue(view.getInt("WaitingOrders") == 0 && !otherRow.contains("Location")
                            && !otherRow.contains("Waiting"), "Order does not disclose collection details to a seller");
                }
                var receipts = CargoDeliveryReceipts.get(server);
                buyer.setPos(counter.getX() + .5, counter.getY(), counter.getZ() + 1.5);
                merchant.setPos(buyer.getX(), buyer.getY(), buyer.getZ());
                var parcels = CargoDeliveryReceipts.pickupView(buyer, counter, false).getList("Rows", Tag.TAG_COMPOUND);
                test.assertTrue(parcels.size() == 1, "Buyer sees exactly one parcel");
                var parcel = parcels.getCompound(0).getUUID("Parcel");
                var bag = buyer.getInventory();
                for (int slot = 1; slot < 36; slot++) bag.setItem(slot, new ItemStack(Items.STONE, 64));
                bag.setItem(0, new ItemStack(Items.GOLD_INGOT, 62));
                test.assertTrue(!receipts.claim(merchant, counter, parcel) && receipts.claim(buyer, counter, parcel)
                                && bag.getItem(0).getCount() == 64 && !receipts.claim(buyer, counter, parcel)
                                && receipts.waitingOrders(buyer.getUUID()).contains(shipment),
                        "Two ingots fit, the rest stay in the buyer's parcel even after another attempt");
                bag.setItem(1, ItemStack.EMPTY);
                test.assertTrue(receipts.claim(buyer, counter, parcel) && !receipts.claim(buyer, counter, parcel)
                                && bag.getItem(1).is(Items.GOLD_INGOT) && bag.getItem(1).getCount() == 2
                                && receipts.waitingOrders(buyer.getUUID()).isEmpty()
                                && !CenterView.snapshot(buyer, query).getCompound("SelectedRow").getBoolean("Waiting"),
                        "The buyer collects only the remainder and the waiting marker disappears");
                var delivery = new CompoundTag();
                delivery.putString("Owner", "PLAYER/" + buyer.getUUID());
                delivery.putString("Pickup", "true");
                delivery.putString("Destination", outlets.getFirst().id().toString());
                delivery.putString("Quantity", "1");
                var quote = CargoFulfillment.quote(buyer, selected, true, delivery);
                var order = new CompoundTag();
                order.putUUID("Selected", selected);
                order.putUUID("Request", interruptedRequest);
                order.putUUID("QuoteToken", quote.getUUID("Token"));
                order.put("Values", delivery);
                CargoFulfillment.confirm(buyer, order, true);
                test.assertTrue(accounts.balance(buyerOwner) == 5, "Second purchase has a real hold");
                level.setBlockAndUpdate(receivers.getFirst().getBlockPos().west(), Blocks.BARREL.defaultBlockState());
            })
            .thenWaitUntil(() -> test.assertTrue(accounts.balance(buyerOwner) == 8
                    && EconomyManager.get(level).cargo().order(interrupted).orElseThrow().state() == CargoCommerceBook.State.REFUNDED,
                    "Replacing the pickup with an ordinary barrel before packaging releases the hold"))
            .thenExecute(() -> {
                var rejected = CargoShipmentRegistry.get(server).find(interrupted).orElseThrow();
                test.assertTrue(rejected.stage() == CargoShipmentRegistry.Stage.CANCELLED && rejected.parcelCount() == 0
                                && accounts.balance(sellerOwner) == 12
                                && EconomyManager.get(level).cargo().offer(selected).orElseThrow().remaining() == 4,
                        "Only undelivered units return to the listing without a second payment");
                cityStorefront(test, seller, buyer, outlets.get(1), outlets.get(2), counter, base.above(2));
            }).thenSucceed();
    }

    private static void cityStorefront(GameTestHelper test, Seller seller, ServerPlayer buyer,
                                       CargoWarehouseRegistry.Warehouse outlet, CargoWarehouseRegistry.Warehouse rival,
                                       BlockPos counter, BlockPos customs) {
        var level = test.getLevel();
        var server = level.getServer();
        var owner = seller.actor();
        var op = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), "MarketOperator"),
                ClientInformation.createDefault()) {
            @Override public boolean hasPermissions(int level) { return level <= 2; }
        };
        var manager = com.example.examplemod.city.CityManager.get(server.overworld());
        var city = manager.createCity("Market city", owner.getUUID(), level.dimension().location(), new BlockPos(69001, 70, 69001));
        var warehouse = seller.warehouse();
        var location = new CargoInfrastructure.Location(level.dimension().location(), seller.packager().getBlockPos());
        var registry = CargoWarehouseRegistry.get(server);
        test.assertTrue(registry.attachReceiverAt(owner, warehouse.id(), location), "The regular warehouse has a barrel receiver");
        var access = new CargoOwners.Access(new OwnerRef(OwnerRef.Kind.CITY, city.getId()), AccessMode.PUBLIC, Set.of(), Set.of());
        var request = new CompoundTag();
        var terms = new CompoundTag();
        terms.putString("Owner", "PLAYER/" + buyer.getUUID());
        terms.putString("Quantity", "1");
        terms.putString("Pickup", "true");
        terms.putString("Destination", outlet.id().toString());
        var listing = EconomyManager.get(level).cargo().offers().stream()
                .filter(o -> o.warehouse().equals(warehouse.id()) && o.active() && o.remaining() > 0).findFirst().orElseThrow();
        var quote = CargoFulfillment.quote(buyer, listing.id(), true, terms);
        request.putUUID("Request", UUID.randomUUID());
        request.putUUID("Selected", listing.id());
        request.putUUID("QuoteToken", quote.getUUID("Token"));
        request.put("Values", terms);
        test.assertTrue(CargoOwners.get(server).change(server, owner.getUUID(), "warehouse/" + outlet.id(),
                owner.getUUID(), AccessMode.PRIVATE, access), "Assign the counter to the city after obtaining a quote");
        assertDenied(test, () -> CargoFulfillment.confirm(buyer, request, true), "delivery_quote_changed");
        test.assertTrue(EconomyManager.get(level).accounts().balance(OwnerRef.player(buyer.getUUID())) == 8,
                "Changing the owner of the counter must invalidate the quote before a debit");
        test.assertTrue(CargoOwners.get(server).change(server, owner.getUUID(), "warehouse/" + warehouse.id(),
                owner.getUUID(), AccessMode.PRIVATE, access), "Assign the warehouse to the city");
        level.setBlockAndUpdate(customs, CargoBlocks.CUSTOMS_BUFFER.get().defaultBlockState());
        op.moveTo(customs.getX() + .5, customs.getY() + 1, customs.getZ() + .5, 0, 90);
        var command = new CompoundTag();
        command.putString("Action", "MASTER_BIND");
        command.putBoolean("Confirmed", true);
        command.putUUID("Request", UUID.randomUUID());
        var values = new CompoundTag();
        values.putString("Warehouse", city.getId() + "/" + warehouse.id());
        command.put("Values", values);
        MasterCityCenter.execute(op, command);
        var book = MasterCityTradeService.book(server);
        test.assertTrue(book.binding().warehouse().equals(warehouse.id()), "Bind the ordinary city warehouse");
        assertDenied(test, () -> registry.attachReceiverAt(owner, warehouse.id(), outlet.receiver()), "setup_warehouse_master");
        var transfer = new CompoundTag();
        transfer.putString("Action", "ACCESS");
        transfer.putString("Kind", "warehouse");
        transfer.putUUID("Selected", warehouse.id());
        var change = new CompoundTag();
        change.putString("Owner", "PLAYER/" + owner.getUUID());
        change.putString("Access", "PRIVATE");
        transfer.put("Values", change);
        assertDenied(test, () -> CenterOperations.execute(owner, transfer), "setup_warehouse_master");
        test.assertTrue(location.equals(registry.find(warehouse.id()).orElseThrow().receiver())
                        && !registry.publishedPickup(warehouse.id()), "Failed changes keep the city receiving warehouse intact");
        var config = new CompoundTag();
        config.putString("Section", "master_city");
        config.putString("Focus", "MARKET_CONFIG");
        var setup = MasterCityCenter.snapshot(op, config);
        var choices = setup.getCompound("Choices");
        test.assertTrue(setup.getBoolean("Bound") && !setup.contains("Reason")
                        && choices.getList("Counters", Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                                .anyMatch(c -> c.getString("Value").equals(outlet.id().toString()))
                        && choices.getList("MasterWarehouses", Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                                .noneMatch(c -> c.getString("Value").endsWith(outlet.id().toString())),
                "The pickup counter and the receiving warehouse have different roles");
        command.putString("Action", "MASTER_STOREFRONT");
        values.remove("Warehouse");
        for (var invalid : List.of(warehouse.id(), rival.id())) {
            values.putString("Counter", invalid.toString());
            command.putUUID("Request", UUID.randomUUID());
            assertDenied(test, () -> MasterCityCenter.execute(op, command), "master_counter_invalid");
        }
        values.putString("Counter", outlet.id().toString());
        command.putUUID("Request", UUID.randomUUID());
        assertDenied(test, () -> MasterCityCenter.execute(buyer, command), "master_operator_required");
        assertDenied(test, () -> MasterCityCenter.snapshot(buyer, config), "master_operator_required");
        test.assertTrue(book.storefront() == null, "Rejected changes leave the city address intact");
        MasterCityCenter.execute(op, command);
        var policy = new MasterCityTradeBook.Policy(UUID.randomUUID(), "Iron",
                (CompoundTag) Items.IRON_INGOT.getDefaultInstance().save(server.registryAccess()),
                MasterCityTradeBook.Direction.EXPORT, 64, 128, 16, 64, 10, 25, 5, false, "City", 0, 3_600_000, 20);
        command.putString("Action","MASTER_POLICY");
        command.putUUID("Request",UUID.randomUUID());
        var draft=MasterExchangeView.editor(policy);
        draft.remove("Id");
        draft.remove("Revision");
        draft.putString("Editing","false");
        command.put("Values",draft);
        MasterCityCenter.execute(op,command);
        policy=book.policy(command.getUUID("Selected")).orElseThrow();
        book.configureBudget(1000, op.getUUID());
        book.enabled(true, op.getUUID());
        try {
            assertDenied(test, () -> registry.detachReceiver(owner, warehouse.id()), "setup_warehouse_master");
            // The first step adds reserve policies. The sweep starts at a different policy each minute.
            MasterCityTradeService.run(server, op.getUUID());
            int steps = book.policies().size();
            for (int i = 1; i < steps && !book.hasOpen(policy.id()); i++) {
                MasterCityTradeService.run(server, op.getUUID());
            }
            test.assertTrue(book.hasOpen(policy.id()), "One price sweep must open the iron contract");
            var board = new CompoundTag();
            board.putString("Section", "trade_contracts");
            board.putString("Focus", "MARKET_BOARD");
            board.putUUID("Selected", policy.id());
            var publicView = MasterCityCenter.snapshot(buyer, board);
            var instrument = publicView.getCompound("Instrument");
            test.assertTrue(publicView.getString("Counter").equals(outlet.id().toString())
                            && publicView.getCompound("Address").getLong("Pos") == counter.asLong()
                            && publicView.getString("Shop").equals("CITY/" + city.getId())
                            && !publicView.contains("Budget") && !instrument.contains("Stock")
                            && instrument.getLong("ContractPrice") == 12 && instrument.getInt("Remaining") == 16
                            && instrument.getList("History", Tag.TAG_LONG_ARRAY).size() == 1,
                    "Public board contains a real city pickup and the actual new bid without private stock or budget");
            var admin=board.copy();
            admin.putString("Section","master_city");
            var before=MasterCityCenter.snapshot(op,admin);
            var edit=before.getCompound("SelectedRow").copy();
            edit.putString("Editing","true");
            edit.putString("Price","14");
            command.put("Values",edit);
            command.putUUID("Request",UUID.randomUUID());
            MasterCityCenter.execute(op,command);
            test.assertTrue(book.policy(policy.id()).orElseThrow().buyPrice()==14
                    && MasterCityCenter.snapshot(buyer,board).getCompound("Instrument").getLong("ContractPrice")==12,
                    "An operator can edit the next bid without changing an agreed price");
            command.putUUID("Request",UUID.randomUUID());
            assertDenied(test,()->MasterCityCenter.execute(op,command),"master_policy_changed");
            admin.putString("Focus","ARCHIVE");
            var archive = MasterCityCenter.snapshot(op, admin);
            var rows = archive.getList("Rows", Tag.TAG_COMPOUND);
            test.assertTrue(archive.getInt("Total") == 1 + book.contracts().size() + book.imports().size()
                            && rows.stream().map(CompoundTag.class::cast).anyMatch(r -> r.getString("Kind").equals("master_settings"))
                            && rows.stream().map(CompoundTag.class::cast).anyMatch(r -> r.getString("Kind").equals("trade_contract")
                                    && r.getUUID("Id").equals(instrument.getUUID("Contract"))
                                    && r.getString("Status").equals("QUEUED")
                                    && r.getLong("Price") == 12 && r.getInt("Remaining") == 16),
                    "Journal shows settings and the agreed open iron contract alongside reserve contracts");
            registry.setPickupOpen(owner, outlet.id(), false);
            test.assertTrue(!MasterCityCenter.snapshot(buyer, board).contains("Address"),
                    "Unpublishing the physical pickup immediately hides the public city address");
        } finally {
            book.enabled(false, op.getUUID());
        }
    }

    private static void assertDenied(GameTestHelper test, Runnable request, String reason) {
        try {
            request.run();
        } catch (IllegalArgumentException denied) {
            test.assertTrue(reason.equals(denied.getMessage()), "Expected " + reason + ", got " + denied.getMessage());
            return;
        }
        test.assertTrue(false, "Request should fail with " + reason);
    }

    private static void physicalPurchase(GameTestHelper test, boolean rail, boolean pickup) {
        var level = test.getLevel();
        var server = level.getServer();
        var buyer = player(level, "CargoBuyer");
        var buyerOwner = OwnerRef.player(buyer.getUUID());
        var firstActor = player(level, "FirstMerchant");
        var secondActor = player(level, "SecondMerchant");
        var carrier = rail ? player(level, "CharterOperator") : buyer;
        var point = CargoPointRegistry.create(server, carrier.getUUID(), "Market test receiving point");
        var fixtureOrigin = test.absolutePos(new BlockPos(24, 1, 24));
        boolean restart = !rail && "write".equals(System.getProperty("ccec.cargo.qa.phase"));
        var base = rail ? new BlockPos(fixtureOrigin.getX() & ~15, level.getMaxBuildHeight() - 26, fixtureOrigin.getZ() & ~15)
                : restart ? new BlockPos(48000,220,48000) : test.absolutePos(new BlockPos(1, 2, 1));
        if (restart) level.setChunkForced(base.getX() >> 4,base.getZ() >> 4,true);
        var source = rail ? CargoPointRegistry.create(server, carrier.getUUID(), "Market test loading point") : point;
        var railFixture = rail ? new MarketRail(test, carrier, base, source.id(), point.id()) : null;
        var routerPos = rail ? base.offset(11, 0, 8) : base.offset(1, 0, 1);
        place(level, carrier, routerPos, CargoBlocks.ROUTER.get().defaultBlockState());
        var router = (CargoRouterBlockEntity) level.getBlockEntity(routerPos);
        test.assertTrue(CargoPointRegistry.bindRouter(carrier, point.id(), level, routerPos), "Bind buyer router");
        var receiverPos = rail ? base.offset(13, 0, 8) : base.offset(5, 0, 1);
        var receiver = packager(level, receiverPos);
        if (pickup) level.setBlockAndUpdate(receiverPos.west(), CargoBlocks.PICKUP.get().defaultBlockState());
        var destination = warehouse(rail ? carrier : buyer, point.id(), rail ? base.offset(15, 0, 8) : base.offset(7, 0, 1), receiverPos);
        var first = seller(firstActor, source.id(), base.offset(2, 0, rail ? 11 : 3));
        var second = seller(secondActor, source.id(), base.offset(2, 0, rail ? 14 : 6));
        var warehouses = CargoWarehouseRegistry.get(server).save(new CompoundTag(), server.registryAccess());
        for (var record : List.of(destination, first.warehouse(), second.warehouse())) {
            var entry = new CompoundTag();
            entry.putUUID("Id", record.id());
            entry.putUUID("Creator", record.creator());
            entry.putUUID("Point", record.point());
            entry.putString("Name", record.name());
            entry.put("Ticker", record.ticker().save());
            entry.putUUID("Instance", record.tickerInstance());
            entry.putUUID("Network", record.network());
            if (record.receiver() != null && (!pickup || !record.id().equals(destination.id()))) entry.put("Receiver", record.receiver().save());
            if (!rail && record.id().equals(second.warehouse().id()))
                entry.put("Receiver",new CargoInfrastructure.Location(level.dimension().location(),second.packager().getBlockPos()).save());
            warehouses.getList("Entries", Tag.TAG_COMPOUND).add(entry);
        }
        UUID unloadedPickup = UUID.randomUUID();
        if (pickup) {
            var entries = warehouses.getList("Entries", Tag.TAG_COMPOUND);
            var remote = entries.getCompound(entries.size() - 3).copy();
            var position = new CargoInfrastructure.Location(level.dimension().location(), new BlockPos(29000000, 80, 29000000));
            test.assertTrue(!level.hasChunkAt(position.pos()), "Offline counter fixture is unloaded");
            remote.putUUID("Id", unloadedPickup);
            remote.putUUID("Network", UUID.randomUUID());
            remote.putString("Name", "Unloaded counter");
            remote.put("Receiver", position.save());
            remote.put("PickupLocation", position.save());
            remote.putBoolean("PickupPublished", true);
            entries.add(remote);
        }
        server.overworld().getDataStorage().set("ccec_cargo_warehouses", CargoWarehouseRegistry.load(warehouses, server.registryAccess()));
        if (pickup) {
            var registry = CargoWarehouseRegistry.get(server);
            test.assertTrue(!registry.publishedPickup(destination.id())
                    && !registry.attachReceiverAt(buyer, destination.id(), destination.receiver())
                    && registry.attachReceiverAt(carrier, destination.id(), destination.receiver())
                    && registry.publishedPickup(destination.id()), "Only the counter owner can publish through receiver setup");
        }
        if (rail && !pickup) {
            var market = CargoMarket.view(buyer,new CompoundTag()).getList("Warehouses", Tag.TAG_COMPOUND);
            test.assertTrue(market.stream().noneMatch(tag -> ((CompoundTag)tag).getString("Value").equals(destination.id().toString())),
                    "Private warehouse is not visible to a guest");
            var access = new CargoOwners.Access(OwnerRef.player(carrier.getUUID()), AccessMode.RESTRICTED,
                    java.util.Set.of(buyer.getUUID()),java.util.Set.of());
            test.assertTrue(CargoOwners.get(server).change(server,carrier.getUUID(),"warehouse/"+destination.id(),
                    destination.creator(),AccessMode.PRIVATE,access),"Owner grants receiving access");
            test.assertTrue(CargoMarket.view(buyer,new CompoundTag()).getList("Warehouses", Tag.TAG_COMPOUND).stream()
                    .anyMatch(tag -> ((CompoundTag)tag).getString("Value").equals(destination.id().toString())),
                    "Guest sees and can order to shared warehouse");
        }
        var economy = EconomyManager.get(level);
        var accounts = economy.accounts();
        accounts.credit(buyerOwner, 100);
        var firstOwner = OwnerRef.player(firstActor.getUUID());
        var secondOwner = OwnerRef.player(secondActor.getUUID());
        var item = Items.GOLD_INGOT.getDefaultInstance();
        UUID cheap = UUID.randomUUID(), expensive = UUID.randomUUID(), request = UUID.randomUUID();
        UUID shipmentId = UUID.nameUUIDFromBytes((buyer.getUUID() + "/" + request).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var values = new CompoundTag();
        values.putString("Destination", destination.id().toString());
        if (pickup) values.putString("Pickup", "true");
        values.putString("Quantity", "4");
        values.putString("Owner", "PLAYER/" + buyer.getUUID());
        long freight = rail ? 5 : 0;
        var rivalValues = values.copy();
        rivalValues.putString("Destination",second.warehouse().id().toString());
        rivalValues.putString("Owner","PLAYER/"+secondActor.getUUID());
        var rivalRequest = new CompoundTag();
        rivalRequest.putUUID("Selected",cheap);
        rivalRequest.putUUID("Request",UUID.randomUUID());
        UUID rivalId = UUID.nameUUIDFromBytes((secondActor.getUUID()+"/"+rivalRequest.getUUID("Request")).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var sequence = test.startSequence();
        if (railFixture != null) railFixture.prepare(sequence, routerPos);
        sequence.thenWaitUntil(() -> {
                    test.assertTrue(CargoFulfillment.available(server, first.warehouse(), item) == 12, "First Create network sees actual stock");
                    test.assertTrue(CargoFulfillment.available(server, second.warehouse(), item) == 12, "Second Create network sees actual stock");
                })
                .thenExecute(() -> {
                    publish(first, item, cheap, 3);
                    publish(second, item, expensive, 5);
                    var compare = new CompoundTag();
                    compare.putString("Product", CargoFulfillment.stockKey(server, item));
                    compare.put("Values", values);
                    if (pickup) test.assertTrue(CargoMarket.view(buyer, compare).getList("PickupPoints", Tag.TAG_COMPOUND).stream()
                            .anyMatch(tag -> ((CompoundTag) tag).getString("Value").equals(destination.id().toString())), "Public counter appears in the marketplace map directory");
                    if (pickup) test.assertTrue(CargoMarket.view(buyer,compare).getList("PickupPoints",Tag.TAG_COMPOUND).stream()
                            .map(CompoundTag.class::cast).anyMatch(row -> row.getString("Value").equals(unloadedPickup.toString())
                                    && row.getBoolean("Unavailable") && row.getCompound("Location").getLong("Pos") == new BlockPos(29000000,80,29000000).asLong()),
                            "Unloaded points stay marked as unavailable on the map");
                    var prices = new HashMap<UUID, Long>();
                    var same = values.copy();
                    same.putString("Destination", first.warehouse().id().toString());
                    var refused = CargoFulfillment.quote(buyer, cheap, true, same);
                    test.assertTrue(!refused.hasUUID("Token") && accounts.balance(buyerOwner) == 100
                                    && refused.getList("Checks",Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                                    .anyMatch(check -> "delivery_same_warehouse".equals(check.getString("Detail"))),
                            "Quote explains a same-warehouse destination before reserving funds");
                    CompoundTag page;
                    var cursors = new HashSet<UUID>();
                    do {
                        page = CargoMarket.view(buyer, compare);
                        for (var raw : page.getList("Rows", Tag.TAG_COMPOUND)) {
                            var row = (CompoundTag) raw;
                            if (row.contains("Total")) prices.put(row.getUUID("Id"), row.getLong("Total"));
                        }
                        if (page.getBoolean("More")) {
                            test.assertTrue(page.hasUUID("After") && cursors.add(page.getUUID("After"))
                                    && cursors.size()<=economy.cargo().offers().size(),"Market page cursor advances within the catalog");
                            compare.putUUID("After", page.getUUID("After"));
                        }
                    } while (page.getBoolean("More"));
                    test.assertTrue(Long.valueOf(12 + freight).equals(prices.get(cheap)) && Long.valueOf(20 + freight).equals(prices.get(expensive)),
                            "Comparison calculates both totals including freight: " + prices);
                    var quote = CargoFulfillment.quote(buyer, cheap, true, values);
                    test.assertTrue(quote.hasUUID("Token") && quote.getLong("Total") == 12 + freight, "Chosen marketplace quote");
                    var order = new CompoundTag();
                    order.putUUID("Request", request);
                    order.putUUID("Selected", cheap);
                    order.putUUID("QuoteToken", quote.getUUID("Token"));
                    order.put("Values", values);
                    if (!rail) {
                        accounts.credit(secondOwner,24);
                        // The sellers' published stock is unreserved. An offer can outlive the stock behind it.
                        UUID large = UUID.randomUUID();
                        var listing = new CompoundTag();
                        listing.putString("Stock",CargoFulfillment.stockKey(server,item));
                        listing.putString("Quantity","13");
                        listing.putString("Price","3");
                        listing.putString("Access","PUBLIC");
                        CargoFulfillment.publish(firstActor,first.warehouse().id(),listing,large);
                        var tooMany = values.copy();
                        tooMany.putString("Quantity","13");
                        var shortStock = CargoFulfillment.quote(buyer,large,true,tooMany);
                        test.assertTrue(!shortStock.hasUUID("Token") && shortStock.getList("Checks",Tag.TAG_COMPOUND).stream()
                                .map(CompoundTag.class::cast).anyMatch(c -> "delivery_stock_unavailable".equals(c.getString("Detail")))
                                && accounts.balance(buyerOwner)==100,"Thirteen offered units and twelve in stock cannot create a paid order");
                        economy.cargo().close(large);
                        var fresh = CargoFulfillment.quote(buyer,cheap,true,values);
                        order.putUUID("QuoteToken",fresh.getUUID("Token"));
                        rivalValues.putString("Quantity","8");
                        var competing = CargoFulfillment.quote(secondActor,cheap,true,rivalValues);
                        test.assertTrue(competing.hasUUID("Token"),"Second buyer has a valid competing quote before first confirmation");
                        rivalRequest.putUUID("QuoteToken",competing.getUUID("Token"));
                        rivalRequest.put("Values",rivalValues.copy());
                    }
                    CargoFulfillment.confirm(buyer, order, true);
                    if (!rail) {
                        CargoFulfillment.confirm(buyer,order,true);
                        try {
                            CargoFulfillment.confirm(secondActor,rivalRequest,true);
                            throw new AssertionError("Stale competing quote was accepted");
                        } catch (IllegalArgumentException refusal) {
                            test.assertTrue("delivery_offer_changed".equals(refusal.getMessage())
                                    && accounts.balance(secondOwner)==24 && economy.cargo().order(rivalId).isEmpty()
                                    && economy.cargo().offer(cheap).orElseThrow().remaining()==4,"Only first confirmation consumes four units");
                        }
                    }
                    if (pickup) {
                        test.assertTrue(com.example.examplemod.cargo.CargoPickupProtection.locked(level,receiverPos.west()), "Counter is protected during transit");
                        CargoWarehouseRegistry.get(server).setPickupOpen(carrier, destination.id(), false);
                        test.assertTrue(CargoMarket.view(buyer, compare).getList("PickupPoints", Tag.TAG_COMPOUND).stream()
                                .noneMatch(tag -> ((CompoundTag) tag).getString("Value").equals(destination.id().toString())),
                                "Closing for new sales hides the marker without cancelling the charter");
                    }
                    test.assertTrue(accounts.balance(buyerOwner) == 88 - freight && accounts.balance(firstOwner) == 0,
                            "Buyer funds reserved before any seller payment");
                })
                .thenWaitUntil(() -> test.assertTrue(!first.packager().inventory.extractItem(0, 1, true).isEmpty(),
                        "Create packs the paid order from the seller inventory"))
                .thenExecute(() -> {
                    var parcel = first.packager().inventory.extractItem(0, 1, false);
                    test.assertTrue(com.simibubi.create.content.logistics.box.PackageItem.isPackage(parcel)
                            && (railFixture == null ? router : railFixture.sourceRouter).inputHandler().insertItem(0, parcel, false).isEmpty(), "Move actual Create parcel into bound router");
                    test.assertTrue(first.stock().getItem(0).getCount() == 8 && second.stock().getItem(0).getCount() == 12,
                            "Only the selected seller dispatched four ingots");
                })
                .thenWaitUntil(() -> test.assertTrue(CargoShipmentRegistry.get(server).find(shipmentId).orElseThrow().packaged() == 4,
                        "Router observed the physical parcel"))
                .thenExecute(() -> {
                    if (rail) return;
                    level.removeBlock(receiverPos.west(),false);
                    var waiting = router.packageInSlot(0);
                    test.assertTrue(!waiting.isEmpty() && ItemStack.matches(receiver.inventory.insertItem(0,waiting.copy(),false),waiting)
                                    && CargoWarehouseRegistry.receivingInventory(server,destination)==null,
                            "Removed receiving barrel prevents intake of the paid order");
                })
                .thenIdle(rail ? 1 : 40)
                .thenExecute(() -> {
                    if (railFixture != null) return;
                    test.assertTrue(accounts.balance(firstOwner)==0 && !router.packageInSlot(0).isEmpty()
                            && CargoShipmentRegistry.get(server).find(shipmentId).orElseThrow().delivered()==0,
                            "Loaded server retains the parcel and escrow while the receiving inventory is absent");
                    level.setBlockAndUpdate(receiverPos.west(),Blocks.BARREL.defaultBlockState());
                    var parcel = router.inputHandler().extractItem(0, 1, false);
                    var replay = parcel.copy();
                    var barrel = (BarrelBlockEntity)level.getBlockEntity(receiverPos.west());
                    for (int slot=0;slot<barrel.getContainerSize();slot++) barrel.setItem(slot,new ItemStack(Items.COBBLESTONE,64));
                    test.assertTrue(ItemStack.matches(receiver.inventory.insertItem(0,parcel.copy(),true),parcel)
                            && ItemStack.matches(receiver.inventory.insertItem(0,parcel.copy(),false),parcel)
                            && CargoShipmentRegistry.get(server).find(shipmentId).orElseThrow().delivered()==0
                            && accounts.balance(firstOwner)==0,"Full receiving barrel refuses both simulated and actual delivery");
                    for (int slot=0;slot<barrel.getContainerSize();slot++)
                        test.assertTrue(barrel.getItem(slot).is(Items.COBBLESTONE) && barrel.getItem(slot).getCount()==64,
                                "Refusal preserves the previous inventory");
                    barrel.clearContent();
                    test.assertTrue(!first.packager().unwrapBox(replay.copy(), true)
                            && !first.packager().unwrapBox(replay.copy(), false), "Wrong Packager refuses the order before insertion");
                    test.assertTrue(!parcel.isEmpty() && receiver.unwrapBox(parcel, false), "Native Packager unpacks into buyer barrel");
                    test.assertTrue(!receiver.unwrapBox(replay.copy(), true) && !receiver.unwrapBox(replay, false),
                            "A matching receipt prevents another physical insertion");
                })
                ;
        if (railFixture != null) {
            sequence.thenWaitUntil(() -> test.assertTrue(!router.inputHandler().extractItem(0, 1, true).isEmpty(),
                    "Cargo arrives through actual train and both station Postboxes: " + CargoShipmentRegistry.get(server).find(shipmentId).orElseThrow().history()))
                    .thenExecute(() -> {
                        var shipment = CargoShipmentRegistry.get(server).find(shipmentId).orElseThrow();
                        test.assertTrue(shipment.history().stream().anyMatch(event -> event.startsWith("IN_TRANSIT"))
                                && shipment.history().stream().anyMatch(event -> event.startsWith("UNLOADED")),
                                "Native mail hooks recorded boarding and alighting");
                        test.assertTrue(accounts.balance(firstOwner) == 0, "No payment before final unpack");
                        test.assertTrue(receiver.unwrapBox(router.inputHandler().extractItem(0, 1, false), false), "Unpack train parcel");
                    });
        }
        sequence.thenWaitUntil(() -> {
                    var shipment = CargoShipmentRegistry.get(server).find(shipmentId).orElseThrow();
                    if (!pickup) {
                        var barrel = (BarrelBlockEntity) level.getBlockEntity(receiverPos.west());
                        test.assertTrue(barrel.getItem(0).is(Items.GOLD_INGOT) && barrel.getItem(0).getCount() == 4,
                                "Four actual ingots reached buyer inventory");
                    }
                    test.assertTrue(shipment.delivered() == 4 && shipment.stage() == CargoShipmentRegistry.Stage.COMPLETED,
                            "Verified physical receipt completed the order");
                    test.assertTrue(accounts.balance(firstOwner) == 12 && accounts.balance(secondOwner) == (rail ? 0 : 24) && accounts.balance(buyerOwner) == 88 - freight,
                            "Only the chosen seller receives exactly 12 CR");
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    test.assertTrue(accounts.balance(firstOwner) == 12, "Later ticks do not pay twice");
                    if (pickup) {
                        var counter = receiverPos.west();
                        buyer.setPos(counter.getX() + .5, counter.getY(), counter.getZ() + 1.5);
                        carrier.setPos(counter.getX() + .5, counter.getY(), counter.getZ() + 1.5);
                        var receipts = com.example.examplemod.cargo.CargoDeliveryReceipts.get(server);
                        test.assertTrue(com.example.examplemod.cargo.CargoPickupProtection.locked(level,counter),
                                "Closed counter is protected while a parcel waits");
                        try {
                            CargoWarehouseRegistry.get(server).detachReceiver(carrier,destination.id());
                            throw new AssertionError("Uncollected parcel must prevent disconnection");
                        } catch (IllegalArgumentException blocked) {
                            test.assertTrue("pickup_waiting_orders".equals(blocked.getMessage()), "Owner sees why their counter cannot move");
                        }
                        var rows = com.example.examplemod.cargo.CargoDeliveryReceipts.pickupView(buyer, counter, false)
                                .getList("Rows", Tag.TAG_COMPOUND);
                        test.assertTrue(rows.size() == 1, "Buyer sees the received parcel at the physical counter");
                        var parcel = rows.getCompound(0).getUUID("Parcel");
                        test.assertTrue(com.example.examplemod.cargo.CargoDeliveryReceipts.pickupView(carrier, counter, false)
                                .getList("Rows", Tag.TAG_COMPOUND).isEmpty() && !receipts.claim(carrier, counter, parcel),
                                "Counter owner cannot see or claim a customer's parcel");
                        var saved = receipts.save(new CompoundTag(), server.registryAccess());
                        var restored = com.example.examplemod.cargo.CargoDeliveryReceipts.load(saved, server.registryAccess());
                        server.overworld().getDataStorage().set(com.example.examplemod.cargo.CargoDeliveryReceipts.DATA_NAME, restored);
                        for (int slot = 0; slot < 36; slot++) buyer.getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
                        buyer.getInventory().setItem(0, new ItemStack(Items.GOLD_INGOT, 63));
                        test.assertTrue(restored.claim(buyer, counter, parcel)
                                && buyer.getInventory().getItem(0).getCount() == 64
                                && !restored.claim(buyer, counter, parcel), "A full backpack preserves the unclaimed remainder after reload");
                        buyer.getInventory().clearContent();
                        var resumed = com.example.examplemod.cargo.CargoDeliveryReceipts.load(
                                restored.save(new CompoundTag(),server.registryAccess()),server.registryAccess());
                        server.overworld().getDataStorage().set(com.example.examplemod.cargo.CargoDeliveryReceipts.DATA_NAME, resumed);
                        test.assertTrue(resumed.claim(buyer, counter, parcel) && !resumed.claim(buyer, counter, parcel)
                                && buyer.getInventory().getItem(0).is(Items.GOLD_INGOT)
                                && buyer.getInventory().getItem(0).getCount() == 3,
                                "Only the remaining three ingots can be claimed after reloading the partial collection");
                        test.assertTrue(!com.example.examplemod.cargo.CargoPickupProtection.locked(level,counter)
                                && CargoWarehouseRegistry.get(server).detachReceiver(carrier,destination.id()), "Counter can be moved once all orders are collected");
                    }
                    if (rail) test.assertTrue(accounts.balance(OwnerRef.player(carrier.getUUID())) == freight,
                            "Charter operator receives the separate service fee");
                    if (!rail) {
                        UUID orphan = UUID.randomUUID();
                        economy.cargo().reserve(orphan, buyerOwner, firstOwner, orphan, null, 1, 2, List.of());
                        var query = new CompoundTag();
                        query.putString("Section", "shipments");
                        query.putUUID("Selected", orphan);
                        var snapshot = CenterView.snapshot(buyer, query);
                        var row = snapshot.getCompound("SelectedRow");
                        test.assertTrue("order_review".equals(row.getString("Kind")) && row.getLong("TotalCr") == 2
                                && row.getUUID("Id").equals(orphan) && snapshot.getList("Forms", Tag.TAG_COMPOUND).isEmpty(),
                                "Payer can inspect the reserved amount and reference without repeating the operation");
                        test.assertTrue(CenterView.snapshot(firstActor, query).contains("SelectedRow")
                                && !CenterView.snapshot(secondActor, query).contains("SelectedRow"),
                                "Seller can inspect the order and unrelated merchants cannot");
                        var operators = server.getPlayerList().getOps();
                        operators.add(new net.minecraft.server.players.ServerOpListEntry(secondActor.getGameProfile(), 2, false));
                        try {
                            test.assertTrue(CenterView.snapshot(secondActor, query).contains("SelectedRow"),
                                    "Operator can reconcile a financial order without a shipment");
                        } finally {
                            operators.remove(secondActor.getGameProfile());
                        }
                        UUID split = UUID.randomUUID();
                        economy.cargo().reserve(split,buyerOwner,firstOwner,split,null,10,30,List.of());
                        economy.cargo().markAttempted(split);
                        economy.cargo().requestCancellation(split);
                        long heldBalance = accounts.balance(buyerOwner);
                        test.assertTrue(economy.cargo().payPartial(split,4,3,
                                () -> CargoCheckpoint.backupBeforePartialPayout(server,economy))
                                && accounts.balance(buyerOwner) == heldBalance + 9,"Verified migration unlocks partial refunds");
                        var directory = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data");
                        try (var files = java.nio.file.Files.list(directory)) {
                            var copy = files.filter(p -> p.getFileName().toString().startsWith("createcityexpansioncore_economy.pre-cargo-v4-"))
                                    .findFirst().orElseThrow();
                            var original = NbtIo.readCompressed(copy,NbtAccounter.unlimitedHeap()).getCompound("data").getCompound("CargoCommerce");
                            test.assertTrue(original.getInt("Version")==3 && original.getList("Orders",Tag.TAG_COMPOUND).stream()
                                    .anyMatch(t -> ((CompoundTag)t).getUUID("Id").equals(split)),
                                    "Backup contains the original reserved order before any partial credit");
                            CargoCheckpoint.write(server,EconomyManager.DATA_NAME,economy);
                            var saved = NbtIo.readCompressed(directory.resolve(EconomyManager.DATA_NAME + ".dat"),NbtAccounter.unlimitedHeap());
                            var ledger = new CargoCommerceBook(accounts);
                            ledger.load(saved.getCompound("data").getCompound("CargoCommerce"));
                            test.assertTrue(ledger.refunded(split)==9 && ledger.partialSellerPayment(split)==12
                                    && !ledger.payPartial(split,4,3,() -> {throw new AssertionError("Repeated migration");}),
                                    "Version four reloads paid shares from the game's actual world file");
                        } catch (java.io.IOException e) { throw new AssertionError("Cannot read migrated world",e); }
                    }
                });
        if (!rail) {
            sequence.thenExecute(() -> {
                rivalValues.putString("Quantity","4");
                var fresh = CargoFulfillment.quote(secondActor,cheap,true,rivalValues);
                test.assertTrue(fresh.hasUUID("Token"),"Second customer can buy the remaining four after refreshing");
                rivalRequest.put("Values",rivalValues.copy());
                rivalRequest.putUUID("QuoteToken",fresh.getUUID("Token"));
                CargoFulfillment.confirm(secondActor,rivalRequest,true);
                CargoFulfillment.confirm(secondActor,rivalRequest,true);
            }).thenWaitUntil(() -> test.assertTrue(!first.packager().inventory.extractItem(0,1,true).isEmpty(),"Second customer's package"))
            .thenExecute(() -> test.assertTrue(router.inputHandler().insertItem(0,first.packager().inventory.extractItem(0,1,false),false).isEmpty(),
                    "Second parcel enters the shared router"))
            .thenWaitUntil(() -> test.assertTrue(!router.inputHandler().extractItem(0,1,true).isEmpty(),"Second parcel reaches its destination"))
            .thenExecute(() -> {
                var box = router.inputHandler().extractItem(0,1,false);
                test.assertTrue(!receiver.unwrapBox(box.copy(),false) && second.packager().unwrapBox(box,false),
                        "Only the second customer's receiving packager accepts the second order");
            }).thenWaitUntil(() -> test.assertTrue(economy.cargo().order(rivalId).orElseThrow().state()==CargoCommerceBook.State.SETTLED,
                    "Second customer's order settles")).thenIdle(25).thenExecute(() -> {
                var customerStock=(BarrelBlockEntity)level.getBlockEntity(receiverPos.west());
                test.assertTrue(first.stock().getItem(0).getCount()==4 && customerStock.getItem(0).getCount()==4
                        && second.stock().getItem(0).getCount()==16 && accounts.balance(secondOwner)==12
                        && economy.cargo().offer(cheap).orElseThrow().remaining()==0,"24 physical ingots conserved in three barrels after two purchases");
                com.mojang.logging.LogUtils.getLogger().info("PASS cargo customers: same-tick contention, two settled destinations, 24 ingots, full barrel retry");
            });
        }
        if (restart) {
            var pendingRequest = new CompoundTag();
            UUID pendingOffer = UUID.randomUUID(), pendingNonce = UUID.randomUUID();
            UUID pendingId = UUID.nameUUIDFromBytes((buyer.getUUID()+"/"+pendingNonce).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            sequence.thenExecute(() -> {
                publish(first,item,pendingOffer,3);
                var quote = CargoFulfillment.quote(buyer,pendingOffer,true,values);
                test.assertTrue(quote.hasUUID("Token"),"Fresh paid order for the process boundary");
                pendingRequest.putUUID("Request",pendingNonce);
                pendingRequest.putUUID("Selected",pendingOffer);
                pendingRequest.putUUID("QuoteToken",quote.getUUID("Token"));
                pendingRequest.put("Values",values);
                CargoFulfillment.confirm(buyer,pendingRequest,true);
            }).thenWaitUntil(() -> test.assertTrue(!first.packager().inventory.extractItem(0,1,true).isEmpty(),"Pack the pending order"))
            .thenExecute(() -> test.assertTrue(router.inputHandler().insertItem(0,first.packager().inventory.extractItem(0,1,false),false).isEmpty(),
                    "Router holds a real paid parcel across server stop"))
            .thenWaitUntil(() -> test.assertTrue(!router.inputHandler().extractItem(0,1,true).isEmpty(),"Physical parcel ready for collection"))
            .thenExecute(() -> {
                var parcel = router.packageInSlot(0);
                var marker = new CompoundTag();
                marker.putLong("Pid",ProcessHandle.current().pid());
                marker.putUUID("Order",pendingId);
                marker.putUUID("Parcel",CargoParcelIdentity.id(parcel).orElseThrow());
                marker.putUUID("Buyer",buyer.getUUID());
                marker.putUUID("Seller",firstActor.getUUID());
                marker.putLong("SellerBalance",accounts.balance(firstOwner));
                marker.putLong("BuyerBalance",accounts.balance(buyerOwner));
                marker.putLong("Router",routerPos.asLong());
                marker.putLong("Receiver",receiverPos.asLong());
                marker.putLong("SourceBarrel",first.stock().getBlockPos().asLong());
                test.assertTrue(first.stock().isEmpty() && CargoShipmentRegistry.get(server).find(pendingId).orElseThrow().delivered()==0
                        && economy.cargo().order(pendingId).orElseThrow().state()==CargoCommerceBook.State.ATTEMPTED,
                        "Source debited physically, money held, goods not yet unpacked");
                server.saveEverything(true,true,true);
                try { NbtIo.writeCompressed(marker,java.nio.file.Path.of("pending-order.nbt")); }
                catch (java.io.IOException e) { throw new AssertionError(e); }
                com.mojang.logging.LogUtils.getLogger().info("PASS cargo restart write pid={} order={} parcel={}",ProcessHandle.current().pid(),pendingId,marker.getUUID("Parcel"));
            });
        }
        sequence.thenSucceed();
    }

    private static ServerPlayer player(ServerLevel level, String name) {
        return CargoSetupGameTest.player(level, name);
    }

    private static void place(ServerLevel level, ServerPlayer actor, BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos, state);
        state.getBlock().setPlacedBy(level, pos, state, actor, new ItemStack(state.getBlock()));
    }

    private static PackagerBlockEntity packager(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos.west(), Blocks.BARREL.defaultBlockState());
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", "packager"));
        level.setBlockAndUpdate(pos, block.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        return (PackagerBlockEntity) level.getBlockEntity(pos);
    }

    private static CargoWarehouseRegistry.Warehouse warehouse(ServerPlayer actor, UUID point, BlockPos pos, BlockPos receiver) {
        var level = actor.serverLevel();
        place(level, actor, pos, CargoBlocks.TICKER.get().defaultBlockState());
        var ticker = (CargoTickerBlockEntity) level.getBlockEntity(pos);
        var dimension = level.dimension().location();
        return new CargoWarehouseRegistry.Warehouse(UUID.randomUUID(), actor.getUUID(), actor.getName().getString(), point,
                new CargoInfrastructure.Location(dimension, pos), ticker.instanceId(), ticker.behaviour.freqId,
                receiver == null ? null : new CargoInfrastructure.Location(dimension, receiver));
    }

    private static Seller seller(ServerPlayer actor, UUID point, BlockPos pos) {
        var level = actor.serverLevel();
        var packager = packager(level, pos);
        var stock = (BarrelBlockEntity) level.getBlockEntity(pos.west());
        stock.setItem(0, new ItemStack(Items.GOLD_INGOT, 12));
        var warehouse = warehouse(actor, point, pos.east(3), null);
        var link = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", "stock_link"));
        level.setBlockAndUpdate(pos.above(), link.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR));
        var entity = (PackagerLinkBlockEntity) level.getBlockEntity(pos.above());
        LogisticallyLinkedBehaviour.remove(entity.behaviour);
        entity.behaviour.freqId = warehouse.network();
        LogisticallyLinkedBehaviour.keepAlive(entity.behaviour);
        return new Seller(actor, warehouse, packager, stock);
    }

    private static void publish(Seller seller, ItemStack item, UUID id, long price) {
        var values = new CompoundTag();
        values.putString("Stock", CargoFulfillment.stockKey(seller.actor().getServer(), item));
        values.putString("Quantity", "8");
        values.putString("Price", Long.toString(price));
        values.putString("Access", "PUBLIC");
        CargoFulfillment.publish(seller.actor(), seller.warehouse().id(), values, id);
    }

    private static final class MarketRail {
        private final GameTestHelper test;
        private final ServerLevel level;
        private final ServerPlayer owner;
        private final UUID source, destination;
        private final StationBlockEntity from, to;
        private final CargoRouterBlockEntity sourceRouter;

        MarketRail(GameTestHelper test, ServerPlayer owner, BlockPos base, UUID source, UUID destination) {
            this.test = test;
            this.level = test.getLevel();
            this.owner = owner;
            this.source = source;
            this.destination = destination;
            for (int x = 0; x < 16; x++) {
                var pos = base.offset(x, 0, 2);
                level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(pos, create("track").setValue(TrackBlock.SHAPE, TrackShape.XO));
            }
            from = station(base.offset(4, 0, 6), true);
            to = station(base.offset(11, 0, 6), false);
            var sourcePos = base.offset(4, 0, 8);
            place(level, owner, sourcePos, CargoBlocks.ROUTER.get().defaultBlockState());
            sourceRouter = (CargoRouterBlockEntity) level.getBlockEntity(sourcePos);
            test.assertTrue(CargoPointRegistry.bindRouter(owner, source, level, sourcePos), "Bind loading station router");
        }

        void prepare(GameTestSequence sequence, BlockPos destinationRouter) {
            sequence.thenWaitUntil(() -> test.assertTrue(from.getStation() != null && to.getStation() != null,
                    "Create registers both physical cargo stations"))
                    .thenExecute(() -> {
                        from.updateName("Market West");
                        to.updateName("Market East");
                        connect(from, sourceRouter.getBlockPos().above(), source);
                        connect(to, destinationRouter.above(), destination);

                        assemble();
                    })
                    .thenWaitUntil(() -> {
                        var train = from.getStation().getPresentTrain();
                        test.assertTrue(train != null && train.hasForwardConductor() && train.hasBackwardConductor(),
                                "Native cargo train has both active conductors");
                    })
                    .thenExecute(() -> {
                        var server = level.getServer();
                        var train = from.getStation().getPresentTrain();
                        var lines = CargoLineRegistry.get(server);
                        test.assertTrue(CargoTrainRegistry.register(server, owner.getUUID(), train.id, AccessMode.PRIVATE), "Register native train");
                        var cargoOwner = OwnerRef.player(owner.getUUID());
                        lines.create(owner, "Saved regular route", cargoOwner,
                                List.of(new CargoLineRegistry.Stop(source, from.getStation().id),
                                        new CargoLineRegistry.Stop(destination, to.getStation().id)),
                                Set.of(train.id), CargoLineRegistry.Mode.REGULAR, 5, "Market acceptance");
                        PublicFleetRegistry.get(server).publish(owner, train.id, cargoOwner, from.getStation().id, 0, 5);
                        test.assertTrue(CargoRoutePlanner.plan(server, cargoOwner, source, destination,
                                CargoRoutePlanner.Preference.CHEAPEST, "REGULAR").isEmpty(),
                                "A saved regular route is unavailable to new orders");
                    });
        }

        private StationBlockEntity station(BlockPos pos, boolean positive) {
            level.setBlockAndUpdate(pos, create("track_station"));
            var station = (StationBlockEntity) level.getBlockEntity(pos);
            var settings = new CompoundTag();
            settings.putUUID("Id", UUID.randomUUID());
            settings.put("TargetTrack", NbtUtils.writeBlockPos(new BlockPos(0, 0, -4)));
            settings.putBoolean("TargetDirection", positive);
            settings.putBoolean("Ortho", true);
            station.edgePoint.read(settings, level.registryAccess(), false);
            return station;
        }

        private void connect(StationBlockEntity station, BlockPos pos, UUID point) {
            level.setBlockAndUpdate(pos, create("white_postbox"));
            var box = (PostboxBlockEntity) level.getBlockEntity(pos);
            box.addressFilter = CargoAddress.postboxFilter(point);
            box.target = new TrainStationFrogportTarget(station.getBlockPos().subtract(pos));
            box.target.register(box, level, pos);
            var center = CargoLineRegistry.get(level.getServer());
            var stationPos = station.getBlockPos();
            owner.moveTo(stationPos.getX() + .5, stationPos.getY() + 1, stationPos.getZ() + .5, 0, 90);
            test.assertTrue(center.attachStation(owner, point), "Attach physical Postbox and station to Cargo terminal");
        }

        private void assemble() {
            test.assertTrue(from.enterAssemblyMode(owner), "Enter Create cargo assembly");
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
            from.assemble(owner.getUUID());
            from.exitAssemblyMode();
        }

        private static BlockState create(String block) {
            return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", block)).defaultBlockState();
        }
    }
}
