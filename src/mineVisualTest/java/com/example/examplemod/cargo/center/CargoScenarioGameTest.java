package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.example.examplemod.economy.EconomyManager;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.box.PackageEntity;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Path;
import java.util.*;

/** Two different Minecraft processes, one disposable world. All expected parcel IDs are recorded before unload. */
@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class CargoScenarioGameTest {
    private static final int NODES = 128, BOXES = 4, UNITS = 3;
    private static final BlockPos ORIGIN = new BlockPos(64000,220,64000);

    @GameTest(template="auger_empty",timeoutTicks=1800,batch="cargo_chunk_cycle")
    public static void physicalCustodyAcrossChunksAndProcess(GameTestHelper test) throws Exception {
        var phase = System.getProperty("ccec.cargo.qa.phase","");
        if (!Set.of("write","read","fault").contains(phase)) throw new IllegalStateException("Cargo scenario phase required");
        var root = Path.of(System.getProperty("ccec.cargo.qa.root")).toRealPath();
        var world = test.getLevel().getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toRealPath();
        test.assertTrue(root.getParent().endsWith("cargo-scenarios") && root.resolve("world").equals(world)
                && root.equals(Path.of("").toRealPath()),"Only run in the isolated Cargo scenario world");
        if ("fault".equals(phase)) {
            checkpointFailure(test);
            return;
        }
        if ("read".equals(phase)) {
            recover(test);
            return;
        }
        var level = test.getLevel();
        var server = level.getServer();
        var actor = new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"CustodyOperator"),ClientInformation.createDefault());
        var expected = new CompoundTag();
        var ids = new HashSet<UUID>();
        ticket(level,true);
        for (int i=0;i<NODES;i++) {
            BlockPos pos = position(i);
            var point = CargoPointRegistry.create(server,actor.getUUID(),"Custody "+i);
            var state = CargoBlocks.ROUTER.get().defaultBlockState();
            level.setBlockAndUpdate(pos,state);
            state.getBlock().setPlacedBy(level,pos,state,actor,new ItemStack(state.getBlock()));
            test.assertTrue(CargoPointRegistry.bindRouter(actor,point.id(),level,pos),"Bind physical cargo endpoint "+i);
            var router = (CargoRouterBlockEntity)level.getBlockEntity(pos);
            var node = new CompoundTag();
            node.putUUID("Point",point.id());
            node.putUUID("Instance",router.reference().instanceId());
            for (int slot=0;slot<BOXES;slot++) {
                var parcel = PackageItem.containing(List.of(new ItemStack(Items.IRON_INGOT,UNITS)));
                PackageItem.addAddress(parcel,new CargoAddress(point.id(),point.id()).toString());
                test.assertTrue(router.inputHandler().insertItem(slot,parcel,false).isEmpty(),"Insert parcel");
                UUID id = CargoParcelIdentity.id(router.packageInSlot(slot)).orElseThrow();
                test.assertTrue(ids.add(id),"Unique physical parcel ID");
                node.putUUID("Slot"+slot,id);
            }
            test.assertTrue(router.configureAutomaticRouting(actor,true) && router.configureAutomaticRouting(actor,false),
                    "Owner changes live configuration with boxes in custody");
            expected.put(Integer.toString(i),node);
        }
        long start = System.nanoTime(), tick = level.getGameTime();
        test.startSequence().thenIdle(100).thenExecute(() -> {
            inventory(test,expected,false);
            LogUtils.getLogger().info("PASS cargo load nodes={} packages={} ingots={} ticks={} elapsedMs={}",NODES,NODES*BOXES,
                    NODES*BOXES*UNITS,level.getGameTime()-tick,(System.nanoTime()-start)/1_000_000);
            level.getChunkSource().save(true);
            ticket(level,false);
        }).thenWaitUntil(() -> {
            for (int i=0;i<NODES;i+=16) test.assertTrue(!level.hasChunkAt(position(i)),"Waiting for actual release of chunk "+i/16);
        }).thenExecute(() -> {
            for (int i=0;i<NODES;i+=16) {
                var pos = position(i);
                test.assertTrue(new CargoInfrastructure.Location(level.dimension().location(),pos).loaded(server)==null
                        && !level.hasChunkAt(pos),"Resolving unavailable equipment must leave the chunk unloaded");
            }
            ticket(level,true);
            inventory(test,expected,false);
            try { NbtIo.writeCompressed(expected,Path.of("router-custody.nbt")); }
            catch (java.io.IOException e) { throw new AssertionError(e); }
            server.saveEverything(true,true,true);
            LogUtils.getLogger().info("PASS cargo chunks: 8 unloaded and reloaded, 512 original parcel identities and 1536 ingots");
        }).thenSucceed();
    }

    private static BlockPos position(int i) {
        // Each group of 16 occupies one chunk with its own removable ticking ticket.
        return ORIGIN.offset((i/16)*48+i%4,0,(i%16)/4);
    }

    private static void ticket(ServerLevel level, boolean force) {
        for (int i=0;i<NODES;i+=16) {
            var pos = position(i);
            level.setChunkForced(pos.getX()>>4,pos.getZ()>>4,force);
            if (force) level.getChunkAt(pos);
        }
    }

    private static void inventory(GameTestHelper test, CompoundTag expected, boolean collect) {
        var level = test.getLevel();
        var seen = new HashSet<UUID>();
        for (int i=0;i<NODES;i++) {
            var node = expected.getCompound(Integer.toString(i));
            var router = (CargoRouterBlockEntity)level.getBlockEntity(position(i));
            test.assertTrue(router != null && router.reference().instanceId().equals(node.getUUID("Instance"))
                    && router.pointId().orElseThrow().equals(node.getUUID("Point")),"Restored endpoint identity "+i);
            int slots = router.inputHandler().getSlots();
            for (int slot=0;slot<slots;slot++) {
                if (slot>=BOXES) {
                    test.assertTrue(router.packageInSlot(slot).isEmpty(),"No unexpected boxes in spare slots");
                    continue;
                }
                var box = router.inputHandler().extractItem(slot,1,!collect);
                UUID id = CargoParcelIdentity.id(box).orElseThrow();
                var contents = PackageItem.getContents(box);
                test.assertTrue(id.equals(node.getUUID("Slot"+slot)) && seen.add(id) && box.getCount()==1
                        && contents.getStackInSlot(0).is(Items.IRON_INGOT) && contents.getStackInSlot(0).getCount()==UNITS,
                        "Extractable original parcel and item count at node "+i);
                for (int j=1;j<contents.getSlots();j++) test.assertTrue(contents.getStackInSlot(j).isEmpty(),"No extra contents");
                if (collect) test.assertTrue(router.inputHandler().extractItem(slot,1,false).isEmpty(),"Second extraction is empty");
            }
        }
        test.assertTrue(seen.size()==NODES*BOXES,"All parcel identities accounted for");
    }

    private static void recover(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var server = level.getServer();
        var expected = NbtIo.readCompressed(Path.of("router-custody.nbt"),NbtAccounter.unlimitedHeap());
        var m = NbtIo.readCompressed(Path.of("pending-order.nbt"),NbtAccounter.unlimitedHeap());
        test.assertTrue(ProcessHandle.current().pid()!=m.getLong("Pid"),"New server JVM");
        ticket(level,true);
        inventory(test,expected,true);
        var hub = (CargoRouterBlockEntity)level.getBlockEntity(BlockPos.of(m.getLong("Router")));
        var packager = (PackagerBlockEntity)level.getBlockEntity(BlockPos.of(m.getLong("Receiver")));
        var source = (BarrelBlockEntity)level.getBlockEntity(BlockPos.of(m.getLong("SourceBarrel")));
        var dest = (BarrelBlockEntity)level.getBlockEntity(packager.getBlockPos().west());
        var economy = EconomyManager.get(level);
        var payer = OwnerRef.player(m.getUUID("Buyer"));
        var seller = OwnerRef.player(m.getUUID("Seller"));
        UUID id=m.getUUID("Order");
        var shipment = CargoShipmentRegistry.get(server).find(id).orElseThrow();
        var parcel = hub.inputHandler().extractItem(0,1,true);
        test.assertTrue(CargoParcelIdentity.id(parcel).orElseThrow().equals(m.getUUID("Parcel")) && source.isEmpty()
                && dest.getItem(0).getCount()==4 && shipment.delivered()==0 && economy.cargo().order(id).orElseThrow().state()==CargoCommerceBook.State.ATTEMPTED
                && economy.accounts().balance(payer)==m.getLong("BuyerBalance") && economy.accounts().balance(seller)==m.getLong("SellerBalance"),
                "Restored paid order, actual parcel, physical stocks and unchanged escrow");
        test.assertTrue(packager.inventory.insertItem(0,parcel.copy(),true).isEmpty(),"Native intake available after restart");
        test.assertTrue(packager.inventory.insertItem(0,hub.inputHandler().extractItem(0,1,false),false).isEmpty(),"Accept persisted parcel");
        UUID[] brokenParcel = new UUID[1];
        test.startSequence().thenWaitUntil(() -> test.assertTrue(economy.cargo().order(id).orElseThrow().state()==CargoCommerceBook.State.SETTLED,
                "Wait for normal financial tick")).thenIdle(40).thenExecute(() -> {
            test.assertTrue(!packager.inventory.insertItem(0,parcel.copy(),false).isEmpty() && shipment.delivered()==4
                    && shipment.stage()==CargoShipmentRegistry.Stage.COMPLETED && dest.getItem(0).is(Items.GOLD_INGOT) && dest.getItem(0).getCount()==8
                    && source.isEmpty() && hub.packageInSlot(0).isEmpty() && economy.accounts().balance(payer)==m.getLong("BuyerBalance")
                    && economy.accounts().balance(seller)==m.getLong("SellerBalance")+12,"One delivery and one payment after restart and replay");
            brokenParcel[0] = breakRouter(test);
        }).thenIdle(3).thenExecute(() -> {
            checkDrop(test,brokenParcel[0]);
            LogUtils.getLogger().info("PASS cargo restart read pid={} prior={} order={} recoveredBoxes=512 ingots=1536 routerDrop=1 goods=4 paid=12",
                    ProcessHandle.current().pid(),m.getLong("Pid"),id);
        }).thenSucceed();
    }

    private static UUID breakRouter(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        // A break of a nonempty router drops exactly the parcel that remains in its custody.
        var pos = position(0);
        var router = (CargoRouterBlockEntity)level.getBlockEntity(pos);
        var box = PackageItem.containing(List.of(new ItemStack(Items.COPPER_INGOT,7)));
        var point = router.pointId().orElseThrow();
        PackageItem.addAddress(box,new CargoAddress(point,point).toString());
        test.assertTrue(router.inputHandler().insertItem(0,box,false).isEmpty(),"Insert box before breaking the router");
        var broken = CargoParcelIdentity.id(router.packageInSlot(0)).orElseThrow();
        level.setBlockAndUpdate(pos.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        test.assertTrue(level.destroyBlock(pos,true),"Block destroyed in loaded receiving chunk");
        test.assertTrue(CargoPointRegistry.find(server,point).orElseThrow().routers().isEmpty(),"Destroyed router is unbound");
        return broken;
    }

    private static void checkDrop(GameTestHelper test, UUID broken) {
        // NeoForge queues the custom PackageEntity on its server work queue when the item is dropped.
        var level = test.getLevel();
        var area = new AABB(position(0)).inflate(3);
        var drops = new ArrayList<ItemStack>();
        level.getEntitiesOfClass(PackageEntity.class,area).forEach(e -> drops.add(e.getBox()));
        level.getEntitiesOfClass(ItemEntity.class,area).forEach(e -> drops.add(e.getItem()));
        drops.removeIf(stack -> !PackageItem.isPackage(stack));
        test.assertTrue(drops.size()==1,"Expected one physical parcel drop, observed "+drops.size());
        var dropped = drops.getFirst();
        var stack = PackageItem.getContents(dropped).getStackInSlot(0);
        test.assertTrue(CargoParcelIdentity.id(dropped).orElseThrow().equals(broken) && dropped.getCount()==1
                && stack.is(Items.COPPER_INGOT) && stack.getCount()==7,"Original package and all seven copper ingots");
    }

    /** Optional destructive-to-fixture probe. Use a separate copy of the saved write-phase world. */
    private static void checkpointFailure(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var server = level.getServer();
        var m = NbtIo.readCompressed(Path.of("pending-order.nbt"),NbtAccounter.unlimitedHeap());
        var hub = (CargoRouterBlockEntity)level.getBlockEntity(BlockPos.of(m.getLong("Router")));
        var receiver = (PackagerBlockEntity)level.getBlockEntity(BlockPos.of(m.getLong("Receiver")));
        var dest = (BarrelBlockEntity)level.getBlockEntity(receiver.getBlockPos().west());
        var registry = CargoShipmentRegistry.get(server);
        var shipment = registry.find(m.getUUID("Order")).orElseThrow();
        var parcel = hub.inputHandler().extractItem(0,1,true);
        test.assertTrue(CargoParcelIdentity.id(parcel).orElseThrow().equals(m.getUUID("Parcel"))
                && receiver.inventory.insertItem(0,parcel.copy(),true).isEmpty(),"Parcel available and preflight accepted");
        int before = dest.getItem(0).getCount();
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        var file = CargoCheckpoint.dataFile(server,CargoShipmentRegistry.DATA_NAME);
        var original = file.resolveSibling("pre-fault-shipments.dat");
        java.nio.file.Files.move(file,original);
        ItemStack remainder;
        try {
            java.nio.file.Files.createDirectory(file);
            try {
                var moving = hub.inputHandler().extractItem(0,1,false);
                remainder = receiver.inventory.insertItem(0,moving,false);
            } finally { java.nio.file.Files.delete(file); }
        } finally { java.nio.file.Files.move(original,file); }
        int delivered = dest.getItem(0).getCount()-before;
        test.assertTrue(CargoParcelIdentity.id(remainder).orElseThrow().equals(m.getUUID("Parcel")), "Original parcel returned");
        int returned = remainder.isEmpty() ? 0 : PackageItem.getContents(remainder).getStackInSlot(0).getCount();
        LogUtils.getLogger().info("CARGO FAULT order={} unitsBefore=4 returned={} barrelDelta={} receiptUnits={} stage={} reason={}",
                shipment.id(),returned,delivered,shipment.delivered(),shipment.stage(),shipment.problem());
        test.assertTrue(returned==4 && delivered==0 && shipment.delivered()==0,
                "Storage failure must return the four ingots in the original box; returned="+returned+" barrelDelta="+delivered);
        test.assertTrue(receiver.inventory.insertItem(0,remainder,false).isEmpty(),"Original parcel accepted after repair");
        var economy = EconomyManager.get(level);
        var seller = OwnerRef.player(m.getUUID("Seller"));
        test.startSequence().thenWaitUntil(() -> test.assertTrue(shipment.stage()==CargoShipmentRegistry.Stage.COMPLETED,"Await settlement"))
                .thenIdle(40).thenExecute(() -> {
                    test.assertTrue(!receiver.inventory.insertItem(0,parcel.copy(),false).isEmpty(),"Reject replay");
                    test.assertTrue(dest.getItem(0).getCount()==before+4 && shipment.delivered()==4
                            && economy.accounts().balance(seller)==m.getLong("SellerBalance")+12,"Exactly one delivery and payment");
                }).thenSucceed();
    }
}
