package com.example.examplemod.city;

import com.example.examplemod.cargo.center.CargoShipmentRegistry;
import com.example.examplemod.cargo.center.OwnerRef;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.world.SnapshotSavedData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.neoforged.neoforge.common.IOUtilities;

/** Real compressed saves, including edits made while the NeoForge IO queue is blocked. */
public final class SnapshotPersistenceCheck {
    private SnapshotPersistenceCheck() {}

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void checkFile(Path path, CompoundTag expected) throws IOException {
        var envelope = NbtUtils.addCurrentDataVersion(new CompoundTag());
        envelope.put("data", expected);
        var actual = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
        require(actual.equals(envelope), "disk NBT differs from public snapshot: " + path.getFileName());
    }

    private static void checkMapStorage(Path directory, HolderLookup.Provider lookup, CompoundTag original)
            throws IOException {
        Path file = directory.resolve("createcityexpansioncore_city_map.dat");
        var storage = new DimensionDataStorage(directory.toFile(), null, lookup);
        var fresh = CityMapSavedData.fromStorage(storage, () -> file);
        require(fresh.isDirty(), "new dimension must persist its identity");
        storage.save();
        IOUtilities.waitUntilIOWorkerComplete();
        checkFile(file, fresh.save(new CompoundTag(), lookup));

        var envelope = NbtUtils.addCurrentDataVersion(new CompoundTag());
        var legacy = original.copy();
        legacy.remove("WorldId");
        legacy.remove("TerrainVersion");
        var entry = legacy.getList("Tiles", 10).getCompound(0);
        entry.remove("Contours");
        entry.remove("Heights");
        entry.getIntArray("Colors")[0] = 123;
        envelope.put("data", legacy);
        IOUtilities.writeNbtCompressed(envelope, file);
        storage = new DimensionDataStorage(directory.toFile(), null, lookup);
        var loaded = CityMapSavedData.fromStorage(storage, () -> file);
        var terrain = loaded.terrain(new TerrainPyramid.Key(0, -3, 5));
        require(loaded.isDirty() && terrain.colors()[0] == 0 && terrain.colors()[16] == 0xff012345
                && terrain.heights()[16] == TerrainPyramid.NO_HEIGHT, "legacy map and masked colors");
        storage.save();
        IOUtilities.waitUntilIOWorkerComplete();
        checkFile(file, loaded.save(new CompoundTag(), lookup));
        var reopened = CityMapSavedData.fromStorage(new DimensionDataStorage(directory.toFile(), null, lookup), () -> file);
        require(!reopened.isDirty() && reopened.save(new CompoundTag(), lookup).equals(loaded.save(new CompoundTag(), lookup)),
                "reopen current map with the same identity and samples");
        IOUtilities.waitUntilIOWorkerComplete();

        for (int fault = 0; fault < 3; fault++) {
            var damaged = original.copy();
            if (fault == 0) damaged.putInt("TerrainVersion", 1000);
            if (fault == 1) damaged.getList("Tiles", 10).getCompound(0).putIntArray("Colors", new int[1]);
            envelope.put("data", damaged);
            if (fault == 2) Files.write(file, new byte[]{31, -117, 8});
            else IOUtilities.writeNbtCompressed(envelope, file);
            var before = Files.readAllBytes(file);
            storage = new DimensionDataStorage(directory.toFile(), null, lookup);
            var fallback = CityMapSavedData.fromStorage(storage, () -> file);
            fallback.setDirty();
            storage.save();
            IOUtilities.waitUntilIOWorkerComplete();
            require(!fallback.isDirty() && Arrays.equals(before, Files.readAllBytes(file)),
                    "preserve unsupported or unreadable map " + fault);
        }
        Files.delete(file);
    }

    private static void checkRecovery(Path directory, HolderLookup.Provider lookup, CityMapSavedData map)
            throws IOException {
        var file = directory.resolve("limited.dat");
        var following = directory.resolve("following.dat");
        var limited = new SnapshotSavedData() {
            boolean first = true;
            @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
                return tag;
            }
            @Override protected Supplier<CompoundTag> diskSnapshot(HolderLookup.Provider registries) {
                if (!first) return CompoundTag::new;
                first = false;
                return () -> { throw new OutOfMemoryError("synthetic snapshot allocation failure"); };
            }
        };
        var previous = new CompoundTag();
        previous.putInt("Previous", 1);
        IOUtilities.writeNbtCompressed(previous, file);
        limited.setDirty();
        limited.save(file.toFile(), lookup);
        map.setDirty();
        map.save(following.toFile(), lookup);
        IOUtilities.waitUntilIOWorkerComplete();
        require(limited.isDirty() && NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).equals(previous),
                "failed snapshot preserves previous file");
        checkFile(following, map.save(new CompoundTag(), lookup));
        limited.save(file.toFile(), lookup);
        IOUtilities.waitUntilIOWorkerComplete();
        require(!limited.isDirty(), "failed snapshot retried");
        checkFile(file, new CompoundTag());
        Files.delete(file);
        Files.delete(following);
    }

    public static void run(HolderLookup.Provider lookup, CompoundTag shipment) throws Exception {
        var config = com.example.examplemod.economy.BankCheck.class.getDeclaredMethod("config");
        config.setAccessible(true);
        config.invoke(null);
        var directory = Files.createTempDirectory("ccec-save-");
        var atlasFile = directory.resolve("map.dat");
        var economyFile = directory.resolve("economy.dat");
        var shipmentFile = directory.resolve("shipments.dat");
        var map = new CityMapSavedData();
        long key = ChunkPos.asLong(-3, 5);
        var colors = new int[256];
        var heights = new int[256];
        Arrays.fill(colors, 0xff012345);
        Arrays.fill(heights, -47);
        BitSet contours = new BitSet();
        contours.set(0);
        map.applySamples(key, 16, 0, 16, heights, colors, contours);
        var originalMap = map.save(new CompoundTag(), lookup);
        var tile = originalMap.getList("Tiles", 10).getCompound(0);
        require(tile.getInt("X") == -3 && tile.getInt("Z") == 5 && tile.getIntArray("Heights")[16] == -47
                && tile.getIntArray("Heights")[0] == TerrainPyramid.NO_HEIGHT, "signed and unknown terrain heights");
        var external = map.save(new CompoundTag(), lookup);
        external.getList("Tiles", 10).getCompound(0).getIntArray("Colors")[16] = 123;
        require(map.save(new CompoundTag(), lookup).equals(originalMap), "public color array is isolated");

        var economy = new EconomyManager();
        UUID payer = UUID.randomUUID(), trip = UUID.randomUUID(), parcelId = UUID.randomUUID();
        var plan = new CompoundTag();
        plan.putIntArray("Path", new int[]{5,6,7});
        require(economy.adminSetWallet(payer, 800), "fund wallet");
        economy.roadTolls().reserveTrip(trip, OwnerRef.player(payer), 150, plan);
        var originalEconomy = economy.save(new CompoundTag(), lookup);

        var input = new CompoundTag();
        input.putInt("Version", 3);
        var parcel = new CompoundTag();
        parcel.putUUID("Id", parcelId);
        parcel.putBoolean("UnpackUnconfirmed", true);
        var parcels = new ListTag();
        parcels.add(parcel);
        shipment.put("Parcels", parcels);
        shipment.put("Trip", plan);
        var entries = new ListTag();
        entries.add(shipment);
        input.put("Entries", entries);
        var cargo = CargoShipmentRegistry.load(input, lookup);
        plan.getIntArray("Path")[0] = 0;
        var editable = cargo.save(new CompoundTag(), lookup);
        editable.getList("Entries", 10).getCompound(0).getCompound("Trip").getIntArray("Path")[0] = 1;
        var originalCargo = cargo.save(new CompoundTag(), lookup);
        require(originalCargo.getList("Entries", 10).getCompound(0).getCompound("Trip").getIntArray("Path")[0] == 5,
                "neither input nor public shipment tag can change the stored trip");
        cargo.setDirty();

        var release = new CountDownLatch(1);
        IOUtilities.withIOWorker(() -> {
            try {
                if (!release.await(30, TimeUnit.SECONDS)) throw new AssertionError("snapshot test timed out");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        });
        try {
            map.save(atlasFile.toFile(), lookup);
            economy.save(economyFile.toFile(), lookup);
            cargo.save(shipmentFile.toFile(), lookup);
            require(!map.isDirty() && !economy.isDirty() && !cargo.isDirty(), "captured generations queued");
            map.applySamples(key, 16, 0, 16, heights, colors, contours);
            require(!map.isDirty(), "unchanged samples stay clean");
            contours.clear();
            map.applySamples(key, 16, 0, 16, heights, colors, contours);
            require(map.isDirty(), "contour-only change counts");
            heights[255] = 300;
            colors[0] = 0xffabcdef;
            map.applySamples(key, 16, 0, 16, heights, colors, contours);
            map.applySamples(key, 0, 16, 16, heights, colors, contours);
            map.applySamples(ChunkPos.asLong(0, -4), 0, 0, 16, heights, colors, contours);
            require(economy.roadTolls().finishTrip(trip) && economy.wallet(payer) == 800, "refund after capture");
            cargo.unpackResolved(cargo.find(shipment.getUUID("Id")).orElseThrow(), parcelId);
        } finally {
            release.countDown();
            IOUtilities.waitUntilIOWorkerComplete();
        }
        checkFile(atlasFile, originalMap);
        checkFile(economyFile, originalEconomy);
        checkFile(shipmentFile, originalCargo);
        require(map.isDirty() && economy.isDirty() && cargo.isDirty(), "later edits survived IO completion");

        map.save(atlasFile.toFile(), lookup);
        economy.save(economyFile.toFile(), lookup);
        cargo.writeCheckpoint(shipmentFile, lookup);
        require(cargo.isDirty(), "checkpoint must preserve dirty state");
        checkFile(atlasFile, map.save(new CompoundTag(), lookup));
        checkFile(economyFile, economy.save(new CompoundTag(), lookup));
        checkFile(shipmentFile, cargo.save(new CompoundTag(), lookup));

        // A regular file cannot act as a directory. Failure must not break the shared queue.
        var invalid = directory.resolve("not-a-directory");
        Files.createFile(invalid);
        var blocked = invalid.resolve("shipments.dat");
        cargo.save(blocked.toFile(), lookup);
        IOUtilities.waitUntilIOWorkerComplete();
        require(cargo.isDirty(), "a failed asynchronous save must be retried");
        cargo.save(shipmentFile.toFile(), lookup);
        IOUtilities.waitUntilIOWorkerComplete();
        require(!cargo.isDirty(), "successful retry acknowledges the save");
        checkFile(shipmentFile, cargo.save(new CompoundTag(), lookup));
        try {
            cargo.writeCheckpoint(blocked, lookup);
            throw new AssertionError("checkpoint failure must propagate");
        } catch (IOException expected) {
            require(!cargo.isDirty(), "failed checkpoint does not silently change dirty state");
        }
        checkMapStorage(directory, lookup, originalMap);
        checkRecovery(directory, lookup, map);
        Files.delete(invalid);
        Files.delete(shipmentFile);
        Files.delete(economyFile);
        Files.delete(atlasFile);
        Files.delete(directory);
        System.out.println("PASS: delayed IO snapshots, independent editable NBT, checkpoint and retry");
    }
}
