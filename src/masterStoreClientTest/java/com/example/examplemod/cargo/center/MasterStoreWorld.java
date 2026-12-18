package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.economy.EconomyManager;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Set;
import java.util.UUID;

/** Creates infrastructure only in the isolated client test. The customer uses the real connection. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class MasterStoreWorld {
    public static volatile UUID customer;
    public static volatile BlockPos counter;
    public static volatile Throwable failure;
    public static volatile boolean ready, delivered, collected;
    public static volatile long initial, paid;
    private static int phase;
    private static ServerPlayer mayor, merchant, carrier;
    private static GameTestHelper test;
    private static MorzhegradRailGameTest.Terminal town, shop;
    private static UUID city;

    @SubscribeEvent public static void onStoreServerTick(ServerTickEvent.Post event) {
        if (customer == null || failure != null || collected || System.getProperty("ccec.qa.store") == null) return;
        var server = event.getServer();
        var buyer = server.getPlayerList().getPlayer(customer);
        if (buyer == null) return;
        var level = server.overworld();
        var accounts = EconomyManager.get(level).accounts();
        var book = MasterCityTradeService.book(server);
        var registry = CargoWarehouseRegistry.get(server);
        try {
            switch (phase) {
                case 0 -> {
                    var fn = new TestFunction("store", "store", "store", 2400, 0, true, h -> {});
                    test = new GameTestHelper(new GameTestInfo(fn, Rotation.NONE, level, RetryOptions.noRetries()));
                    mayor = CargoSetupGameTest.player(level,"PortMayor");
                    merchant = CargoSetupGameTest.player(level,"ShopOwner");
                    carrier = CargoSetupGameTest.player(level,"HarbourRail");
                    city = CityManager.get(level).createCity("Morzhegrad", mayor.getUUID(),
                            level.dimension().location(), new BlockPos(69001,70,69001)).getId();
                    var base = new BlockPos(buyer.getBlockX() & ~15, level.getMaxBuildHeight()-26, buyer.getBlockZ() & ~15);
                    var track = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"))
                            .defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
                    for (int x=0; x<16; x++) {
                        var pos = base.offset(x,0,2);
                        level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
                        level.setBlockAndUpdate(pos,track);
                    }
                    town = MorzhegradRailGameTest.terminalAtMorzhegrad(test,mayor,base.offset(4,0,8),true);
                    shop = MorzhegradRailGameTest.terminalAtMorzhegrad(test,merchant,base.offset(11,0,8),false);
                    var access = new CargoOwners.Access(new OwnerRef(OwnerRef.Kind.CITY,city),
                            CargoTrainRegistry.AccessMode.PUBLIC,Set.of(),Set.of());
                    test.assertTrue(CargoOwners.get(server).change(server,mayor.getUUID(),"warehouse/"+town.warehouse().id(),
                            mayor.getUUID(),CargoTrainRegistry.AccessMode.PRIVATE,access),"City warehouse");
                    counter = shop.sink();
                    test.assertTrue(registry.detachReceiver(merchant,shop.warehouse().id()),"Detach barrel");
                    level.setBlockAndUpdate(counter, CargoBlocks.PICKUP.get().defaultBlockState());
                    test.assertTrue(registry.attachReceiverAt(merchant,shop.warehouse().id(),shop.warehouse().receiver()),"Public pickup");
                    var feet = counter.west(2);
                    for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++)
                        level.setBlockAndUpdate(feet.offset(x,-1,z),Blocks.STONE.defaultBlockState());
                    buyer.connection.teleport(feet.getX()+.5, feet.getY(), feet.getZ()+.5,-90,30);
                    accounts.credit(OwnerRef.player(customer),75_000);
                    initial = accounts.balance(OwnerRef.player(customer));
                    phase++;
                }
                case 1 -> {
                    if (town.station().getStation()==null || shop.station().getStation()==null
                            || !CargoWarehouseRegistry.nativeAuthorized(server,town.warehouse())) return;
                    town.link(test,mayor);
                    shop.link(test,merchant);
                    var op = new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"PortOperator"),
                            ClientInformation.createDefault()) {
                        @Override public boolean hasPermissions(int permission) { return permission<=2; }
                    };
                    var from = town.source();
                    op.moveTo(from.getX()+.5,from.getY()+1,from.getZ()+.5,0,90);
                    MasterCityTradeService.bind(op,city,town.warehouse().id());
                    book.configureBudget(10_000,op.getUUID());
                    book.enabled(true,op.getUUID());
                    MasterCityTradeService.run(server,op.getUUID());
                    MorzhegradRailGameTest.loadMorzhegradTrain(test,carrier,town.station());
                    phase++;
                }
                case 2 -> {
                    var home = town.station().getStation();
                    var train = home.getPresentTrain();
                    if (train==null || !train.hasForwardConductor() || !train.hasBackwardConductor()) return;
                    PublicFleetRegistry.get(server).publish(carrier,train.id,OwnerRef.player(carrier.getUUID()),home.id,0,5);
                    ready = true;
                    phase++;
                }
                case 3 -> {
                    if (book.store.orders.isEmpty() || !book.store.active.isEmpty() ||
                            CargoDeliveryReceipts.pickupView(buyer,counter,false).getList("Rows",10).isEmpty()) return;
                    test.assertTrue(book.store.orders.size()==1,"Single order");
                    var leg = MasterStoreBook.legs(book.store.orders.values().iterator().next()).getCompound(0);
                    var shipment = CargoShipmentRegistry.get(server).find(leg.getUUID("Shipment")).orElseThrow();
                    test.assertTrue(shipment.fleet() && shipment.physicalComplete() && shipment.delivered()==64,
                            "One physical train shipment");
                    paid = initial - accounts.balance(OwnerRef.player(customer));
                    delivered = true;
                    phase++;
                }
                case 4 -> {
                    if (buyer.getInventory().countItem(Items.WHITE_CONCRETE)!=64) return;
                    test.assertTrue(CargoDeliveryReceipts.pickupView(buyer,counter,false).getList("Rows",10).isEmpty(),
                            "Counter emptied after claim");
                    collected = true;
                }
            }
        } catch (Throwable t) { failure = t; t.printStackTrace(); }
    }
}
