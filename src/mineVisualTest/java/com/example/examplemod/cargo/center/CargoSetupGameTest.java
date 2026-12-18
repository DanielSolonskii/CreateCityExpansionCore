package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.CargoAddress;
import com.example.examplemod.cargo.CargoBlocks;
import com.example.examplemod.cargo.CargoPointRegistry;
import com.example.examplemod.cargo.CargoTickerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBlockItem;
import net.minecraft.world.item.context.UseOnContext;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.logistics.packagePort.PackagePortTarget.TrainStationFrogportTarget;
import com.simibubi.create.content.logistics.packagePort.postbox.PostboxBlockEntity;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/** Exercises the same actions as the player UI against actual Create blocks. */
@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class CargoSetupGameTest {
    @GameTest(template = "atlas_interchange", timeoutTicks = 300)
    public static void terminalWarehouseAndReceiverSetup(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        var server = level.getServer();
        var owner = player(level, "EquipmentOwner");
        assertRecipe(test, level, "create:brass_tunnel", "minecraft:barrel", CargoBlocks.ROUTER_ITEM.get());
        assertRecipe(test, level, "create:stock_ticker", "minecraft:copper_ingot", CargoBlocks.TICKER_ITEM.get());
        var guest = player(level, "EquipmentGuest");
        BlockPos base = test.absolutePos(new BlockPos(4, 2, 4));
        BlockPos router = base.offset(4, 0, 8), postbox = router.above();
        BlockPos ticker = base.offset(8, 0, 8);
        BlockPos receiver = base.offset(10, 0, 8), invalidReceiver = base.offset(10, 0, 11);
        BlockPos stationPos = base.offset(4, 0, 5);

        for (int x = 0; x < 14; x++) {
            BlockPos track = base.offset(x, 0, 2);
            level.setBlockAndUpdate(track.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(track, create("track").setValue(TrackBlock.SHAPE, TrackShape.XO));
        }
        level.setBlockAndUpdate(stationPos, create("track_station"));
        var station = (StationBlockEntity) level.getBlockEntity(stationPos);
        var stationSettings = new CompoundTag();
        stationSettings.putUUID("Id", UUID.randomUUID());
        stationSettings.put("TargetTrack", NbtUtils.writeBlockPos(new BlockPos(0, 0, -3)));
        stationSettings.putBoolean("TargetDirection", true);
        stationSettings.putBoolean("Ortho", true);
        station.edgePoint.read(stationSettings, level.registryAccess(), false);
        place(level, owner, router, CargoBlocks.ROUTER.get().defaultBlockState());
        level.setBlockAndUpdate(postbox, create("white_postbox"));
        level.setBlockAndUpdate(receiver.west(), Blocks.BARREL.defaultBlockState());
        var packager = create("packager").setValue(BlockStateProperties.FACING, Direction.EAST);
        level.setBlockAndUpdate(receiver, packager);
        BlockPos sourcePackager = base.offset(7,0,12);
        level.setBlockAndUpdate(sourcePackager.west(), Blocks.BARREL.defaultBlockState());
        var sourceStock = (net.minecraft.world.level.block.entity.BarrelBlockEntity) level.getBlockEntity(sourcePackager.west());
        sourceStock.setItem(0, new ItemStack(net.minecraft.world.item.Items.COPPER_INGOT, 11));
        level.setBlockAndUpdate(sourcePackager, packager);
        level.setBlockAndUpdate(sourcePackager.above(), create("stock_link").setValue(BlockStateProperties.ATTACH_FACE,
                net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
        var link = (PackagerLinkBlockEntity) level.getBlockEntity(sourcePackager.above());
        // Use the real Create item path. A direct frequency assignment would hide broken
        // tuning, loss of block entity data on placement or an incorrectly assigned owner.
        var counter = new ItemStack(CargoBlocks.TICKER_ITEM.get());
        owner.setItemInHand(InteractionHand.MAIN_HAND, counter);
        aim(owner, sourcePackager.above());
        var tune = new BlockHitResult(Vec3.atCenterOf(sourcePackager.above()), Direction.UP, sourcePackager.above(), false);
        test.assertTrue(counter.useOn(new UseOnContext(owner, InteractionHand.MAIN_HAND, tune)).consumesAction()
                        && link.behaviour.freqId.equals(LogisticallyLinkedBlockItem.networkFromStack(counter)),
                "Right-clicking Stock Link tunes the Cargo Ticker in hand");
        level.setBlockAndUpdate(ticker.below(), Blocks.STONE.defaultBlockState());
        aim(owner, ticker);
        var placeTicker = new BlockHitResult(Vec3.atCenterOf(ticker.below()), Direction.UP, ticker.below(), false);
        test.assertTrue(counter.useOn(new UseOnContext(owner, InteractionHand.MAIN_HAND, placeTicker)).consumesAction()
                        && level.getBlockEntity(ticker) instanceof CargoTickerBlockEntity placed
                        && owner.getUUID().equals(placed.ownerId()) && link.behaviour.freqId.equals(placed.behaviour.freqId),
                "Placing the tuned item keeps the native network and player owner");
        owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.setBlockAndUpdate(invalidReceiver.west(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(invalidReceiver, packager);

        var values = values("Name", "Setup GameTest terminal", "Owner", "PLAYER/" + owner.getUUID(), "Access", "PRIVATE");
        act(owner, "POINT_CREATE", "point", null, values);
        UUID terminal = CargoPointRegistry.get(server).points().stream()
                .filter(point -> point.owner().equals(owner.getUUID())).findFirst().orElseThrow().id();
        aimAtRouter(guest, router);
        denied(test, () -> act(guest, "POINT_BIND", "point", terminal, new CompoundTag()), "A guest cannot bind the owner's router");
        aimAtRouter(owner, router);
        var hit = new BlockHitResult(Vec3.atCenterOf(router), Direction.UP, router, false);
        var inspect = new PlayerInteractEvent.RightClickBlock(owner, InteractionHand.MAIN_HAND, router, hit);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(inspect);
        test.assertTrue(inspect.isCanceled() && inspect.getCancellationResult().consumesAction(),
                "An empty-hand click inspects the placed router before registration");
        var protectedClick = new PlayerInteractEvent.RightClickBlock(owner, InteractionHand.MAIN_HAND, router, hit);
        protectedClick.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
        CargoEquipmentFeedback.inspect(protectedClick);
        test.assertTrue(!protectedClick.isCanceled(), "Inspection respects a denied block interaction");
        act(owner, "POINT_BIND", "point", terminal, new CompoundTag());
        act(owner, "POINT_BIND", "point", terminal, new CompoundTag());
        test.assertTrue(CargoPointRegistry.find(server, terminal).orElseThrow().routers().size() == 1, "Exactly one placed Router is bound");
        assertStatus(test, owner, "points", terminal, "LOCAL_READY", "A router suffices for local deliveries without rail");
        var terminalQuery = values("Section", "points");
        terminalQuery.putUUID("Selected", terminal);
        var card = CenterView.snapshot(owner, terminalQuery);
        var terminals = card.getCompound("Choices").getList("ManagedPoints", 10);
        test.assertTrue(terminals.size() == 1 && terminal.toString().equals(terminals.getCompound(0).getString("Value"))
                        && card.getList("Forms", 10).stream().map(CompoundTag.class::cast)
                                .anyMatch(form -> "WAREHOUSE_REGISTER".equals(form.getString("Action"))),
                "The local terminal offers direct registration with only this terminal selected");
        test.assertTrue(CenterView.snapshot(guest, terminalQuery).getList("Forms", 10).stream().map(CompoundTag.class::cast)
                        .noneMatch(form -> "WAREHOUSE_REGISTER".equals(form.getString("Action"))),
                "No warehouse shortcut for guests");

        aim(owner, ticker);
        var warehouseFields = values("Point", terminals.getCompound(0).getString("Value"), "Name", "Setup GameTest warehouse",
                "Owner", "PLAYER/" + owner.getUUID());
        act(owner, "WAREHOUSE_REGISTER", "warehouse", null, warehouseFields);
        var warehouse = CargoWarehouseRegistry.get(server).all().stream()
                .filter(row -> row.creator().equals(owner.getUUID())).findFirst().orElseThrow();
        if (!com.simibubi.create.Create.LOGISTICS.logisticsNetworks.containsKey(warehouse.network()))
            assertStatus(test, owner, "warehouses", warehouse.id(), "NETWORK_PENDING", "No access error while Create starts the network");
        denied(test, () -> act(owner, "WAREHOUSE_REGISTER", "warehouse", null, warehouseFields),
                "A linked network can only be registered once");
        denied(test, () -> act(guest, "PICK_RECEIVER", "warehouse", warehouse.id(), new CompoundTag()),
                "A guest cannot start the warehouse wizard");

        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(CargoFulfillment.available(server, warehouse,
                        net.minecraft.world.item.Items.COPPER_INGOT.getDefaultInstance()) == 11,
                        "The native Stock Link reports all eleven ingots before station setup"))
                .thenExecute(() -> assertStatus(test, owner, "warehouses", warehouse.id(), "DISPATCH_ONLY",
                        "A connected source can dispatch without a station or receiving Packager"))
                .thenWaitUntil(() -> test.assertTrue(station.getStation() != null, "Create registers the physical station"))
                .thenExecute(() -> {
                    aim(owner, stationPos);
                    denied(test, () -> act(owner, "POINT_STATION", "point", terminal, new CompoundTag()),
                            "An unlinked Postbox cannot register a station");
                    var box = (PostboxBlockEntity) level.getBlockEntity(postbox);
                    box.target = new TrainStationFrogportTarget(stationPos.subtract(postbox));
                    box.target.register(box, level, postbox);
                    act(owner, "POINT_STATION", "point", terminal, new CompoundTag());
                    act(owner, "POINT_POSTBOX", "point", terminal, new CompoundTag());
                    act(owner, "POINT_POSTBOX", "point", terminal, new CompoundTag());
                    test.assertTrue(terminal.equals(CargoLineRegistry.get(server).stations().get(station.getStation().id))
                            && CargoAddress.postboxFilter(terminal).equals(box.getFilterString())
                            && CargoRoutePlanner.equipment(server, terminal, station.getStation().id),
                            "A linked and configured Postbox makes the terminal eligible for a charter");
                    denied(test, () -> act(owner, "REMOVE", "point", terminal, new CompoundTag()),
                            "A station binding must be removed before deleting its terminal");
                    assertStatus(test, owner, "points", terminal, "CONFIGURED", "Terminal detail reports working equipment");
                    box.target = null;
                    test.assertTrue(!CargoRoutePlanner.equipment(server, terminal, station.getStation().id),
                            "A stale station record cannot substitute for a disconnected Postbox");
                    assertStatus(test, owner, "points", terminal, "SETUP_REQUIRED", "Terminal status distinguishes setup from train readiness");
                    box.target = new TrainStationFrogportTarget(stationPos.subtract(postbox));
                    box.target.register(box, level, postbox);

                    // Other scenarios in this batch reload saved data during the wait for Create.
                    var book = CargoWarehouseRegistry.get(server);
                    act(owner, "PICK_RECEIVER", "warehouse", warehouse.id(), new CompoundTag());
                    UUID invalidToken = CenterEquipmentSelection.session(owner);
                    test.assertTrue(invalidToken != null, "The server starts the owner picker session");
                    click(owner, invalidReceiver);
                    denied(test, () -> act(owner, "WAREHOUSE_RECEIVER", "warehouse", warehouse.id(),
                            values("EquipmentToken", invalidToken.toString())), "A Packager against stone is rejected");
                    test.assertTrue(book.find(warehouse.id()).orElseThrow().receiver() == null,
                            "Choosing invalid equipment does not save a receiver");

                    act(owner, "CANCEL_RECEIVER_PICK", "warehouse", warehouse.id(), new CompoundTag());
                    act(owner, "PICK_RECEIVER", "warehouse", warehouse.id(), new CompoundTag());
                    UUID token = CenterEquipmentSelection.session(owner);
                    click(owner, receiver);
                    denied(test, () -> act(owner, "WAREHOUSE_RECEIVER", "warehouse", warehouse.id(),
                            values("EquipmentToken", UUID.randomUUID().toString())), "A different session cannot save the receiver");
                    level.setBlockAndUpdate(receiver, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(receiver, packager);
                    denied(test, () -> act(owner, "WAREHOUSE_RECEIVER", "warehouse", warehouse.id(),
                            values("EquipmentToken", token.toString())), "Replacing the selected Packager invalidates confirmation");
                    act(owner, "PICK_RECEIVER", "warehouse", warehouse.id(), new CompoundTag());
                    UUID replacementToken = CenterEquipmentSelection.session(owner);
                    click(owner, receiver);
                    act(owner, "WAREHOUSE_RECEIVER", "warehouse", warehouse.id(), values("EquipmentToken", replacementToken.toString()));
                    var ready = book.find(warehouse.id()).orElseThrow();
                    assertStatus(test, owner, "warehouses", ready.id(), "CONNECTED", "Warehouse reports a working receiving Packager");
                    test.assertTrue(CenterEquipmentSelection.session(owner) == null
                            && ready.receiver() != null && ready.receiver().pos().equals(receiver)
                            && CargoWarehouseRegistry.receivingInventory(server, ready).pos().equals(receiver.west()),
                            "The picker confirms the actual Packager and receiving barrel");
                    act(owner, "WAREHOUSE_RECEIVER_REMOVE", "warehouse", warehouse.id(), new CompoundTag());
                    assertStatus(test, owner, "warehouses", ready.id(), "DISPATCH_ONLY", "Receiver removal updates the warehouse card");
                    test.assertTrue(book.find(warehouse.id()).orElseThrow().receiver() == null
                            && level.getBlockState(receiver.west()).is(Blocks.BARREL),
                            "Detaching removes only the binding");
                    // A local terminal does not need a railway. The preview must still bind the exact inventory kind.
                    level.setBlockAndUpdate(postbox, Blocks.AIR.defaultBlockState());
                    act(owner, "PICK_RECEIVER", "warehouse", warehouse.id(), new CompoundTag());
                    click(owner, receiver);
                    var local = CenterEquipmentSelection.session(owner);
                    test.assertTrue(book.find(warehouse.id()).orElseThrow().receiver() == null,
                            "A local preview does not attach a receiver");
                    level.setBlockAndUpdate(receiver.west(), CargoBlocks.PICKUP.get().defaultBlockState());
                    denied(test, () -> act(owner, "WAREHOUSE_RECEIVER", "warehouse", warehouse.id(),
                            values("EquipmentToken", local.toString())), "Opening a public pickup requires a fresh review");
                    test.assertTrue(!book.publishedPickup(warehouse.id()), "No public address without confirmation");
                    act(owner, "PICK_RECEIVER", "warehouse", warehouse.id(), new CompoundTag());
                    click(owner, receiver);
                    var freshLocal = CenterEquipmentSelection.session(owner);
                    act(owner, "WAREHOUSE_RECEIVER", "warehouse", warehouse.id(), values("EquipmentToken",freshLocal.toString()));
                    test.assertTrue(book.publishedPickup(warehouse.id()) && level.isEmptyBlock(postbox)
                            && CenterEquipmentSelection.session(owner) == null, "One Packager click plus confirmation registers local pickup");
                    act(owner, "WAREHOUSE_RECEIVER_REMOVE", "warehouse", warehouse.id(), new CompoundTag());
                })
                .thenSucceed();
    }

    private static void assertRecipe(GameTestHelper test, ServerLevel level, String a, String b, net.minecraft.world.item.Item result) {
        var input = net.minecraft.world.item.crafting.CraftingInput.of(2, 1, java.util.List.of(
                new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(a))),
                new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(b)))));
        var recipe = level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level).orElseThrow();
        test.assertTrue(recipe.value().assemble(input, level.registryAccess()).is(result), "Survival recipe crafts " + result);
    }

    private static void assertStatus(GameTestHelper test, ServerPlayer actor, String section, UUID id, String status, String message) {
        var query = new CompoundTag();
        query.putString("Section", section);
        query.putUUID("Selected", id);
        var selected = CenterView.snapshot(actor, query).getCompound("SelectedRow");
        test.assertTrue(status.equals(selected.getString("Status")), message + ": " + selected.getString("Status"));
    }

    private static CompoundTag values(String... entries) {
        var tag = new CompoundTag();
        for (int i = 0; i < entries.length; i += 2) tag.putString(entries[i], entries[i + 1]);
        return tag;
    }

    private static void act(ServerPlayer actor, String action, String kind, UUID selected, CompoundTag values) {
        var request = new CompoundTag();
        request.putUUID("Request", UUID.randomUUID());
        request.putString("Action", action);
        request.putString("Kind", kind);
        if (selected != null) request.putUUID("Selected", selected);
        request.putBoolean("Confirmed", true);
        request.put("Values", values);
        CenterOperations.execute(actor, request);
    }

    private static void denied(GameTestHelper test, Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        test.assertTrue(false, message);
    }

    private static void click(ServerPlayer actor, BlockPos pos) {
        aim(actor, pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        CenterEquipmentSelection.click(new PlayerInteractEvent.RightClickBlock(actor, InteractionHand.MAIN_HAND, pos, hit));
    }

    private static void aimAtRouter(ServerPlayer actor, BlockPos pos) {
        actor.moveTo(pos.getX() - 2, pos.getY(), pos.getZ() + .5, -90, 24);
    }

    private static void aim(ServerPlayer actor, BlockPos pos) {
        actor.moveTo(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 90);
    }

    static ServerPlayer player(ServerLevel level, String name) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                player, CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) {}
        };
        return player;
    }

    private static void place(ServerLevel level, ServerPlayer actor, BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos, state);
        state.getBlock().setPlacedBy(level, pos, state, actor, new ItemStack(state.getBlock()));
    }

    private static BlockState create(String name) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", name)).defaultBlockState();
    }
}
