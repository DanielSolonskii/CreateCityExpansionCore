package com.example.examplemod.cargo;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;

/** Writes the normal overworld SavedData envelope before an irreversible handoff. */
public final class CargoCheckpoint {
    private CargoCheckpoint() {}

    public static java.nio.file.Path dataFile(MinecraftServer server, String name) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(name + ".dat");
    }

    public static void requireNewFile(Path path) {
        if (!java.nio.file.Files.notExists(path))
            throw new IllegalStateException("Existing world data could not be read: " + path);
    }

    public static void write(MinecraftServer server, String name, SavedData data) throws IOException {
        if (!server.isSameThread()) throw new IllegalStateException("Cargo checkpoint requires the server thread");
        if (data instanceof com.example.examplemod.world.SnapshotSavedData snapshot) {
            snapshot.writeCheckpoint(dataFile(server, name), server.registryAccess());
            return;
        }
        // Older asynchronous vanilla saves must not replace this snapshot after we return.
        IOUtilities.waitUntilIOWorkerComplete();
        var envelope = new CompoundTag();
        envelope.put("data", data.save(new CompoundTag(), server.registryAccess()));
        NbtUtils.addCurrentDataVersion(envelope);
        Path file = dataFile(server,name);
        IOUtilities.writeNbtCompressed(envelope, file);
    }

    public static CompoundTag playerProofs(ServerPlayer player) {
        var persistent = player.getPersistentData();
        if (!persistent.contains(Player.PERSISTED_NBT_TAG, 10)) persistent.put(Player.PERSISTED_NBT_TAG, new CompoundTag());
        var scope = persistent.getCompound(Player.PERSISTED_NBT_TAG);
        if (!scope.contains("CCECCargoTransfers", 10)) scope.put("CCECCargoTransfers", new CompoundTag());
        return scope.getCompound("CCECCargoTransfers");
    }

    public static void backupBeforePartialPayout(MinecraftServer server, com.example.examplemod.economy.EconomyManager economy) {
        var snapshot = economy.save(new CompoundTag(),server.registryAccess());
        if (snapshot.getCompound("CargoCommerce").getInt("Version") != 3)
            throw new IllegalStateException("Expected pre-migration cargo ledger");
        String name = "createcityexpansioncore_economy.pre-cargo-v4-" + UUID.randomUUID();
        try {
            write(server,name,economy);
            var path = dataFile(server,name);
            var disk = NbtIo.readCompressed(path,NbtAccounter.unlimitedHeap()).getCompound("data");
            if (!snapshot.equals(disk)) throw new IOException("Pre-migration backup does not match balances and orders");
            com.mojang.logging.LogUtils.getLogger().info("Verified pre-migration economy backup at {}", path);
        } catch (IOException failed) {
            throw new java.io.UncheckedIOException(failed);
        }
    }

    public static void savePlayerProof(ServerPlayer player, UUID token) throws IOException {
        if (!playerProofs(player).getBoolean(token.toString())) throw new IOException("Cargo transfer needs reconciliation");
        var server = player.getServer();
        ((com.example.examplemod.mixin.PlayerListSaveInvoker) server.getPlayerList()).ccec$savePlayer(player);
        Path file = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat");
        verifyProof(NbtIo.readCompressed(file, NbtAccounter.create(32L << 20)), token);
        if (server.isSingleplayerOwner(player.getGameProfile())) {
            // An integrated host may reload its inventory from level.dat instead of playerdata.
            if (!server.saveEverything(true, true, false)) throw new IOException("Host save incomplete");
            var world = NbtIo.readCompressed(server.getWorldPath(LevelResource.LEVEL_DATA_FILE), NbtAccounter.create(64L << 20));
            verifyProof(world.getCompound("Data").getCompound("Player"), token);
        }
    }

    private static void verifyProof(CompoundTag saved, UUID token) throws IOException {
        if (!saved.getCompound("NeoForgeData").getCompound(Player.PERSISTED_NBT_TAG)
                .getCompound("CCECCargoTransfers").getBoolean(token.toString()))
            throw new IOException("Cargo transfer missing from player save");
    }
}
