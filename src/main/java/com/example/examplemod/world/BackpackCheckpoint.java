package com.example.examplemod.world;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;
import org.slf4j.Logger;

/** Recovery only. A missing item can be a legitimate transfer, death or placement. */
public final class BackpackCheckpoint {
    private static final Logger LOG = LogUtils.getLogger();
    private static final long LIMIT = 32L << 20;
    private BackpackCheckpoint() {}

    public static void player(ServerPlayer player, CompoundTag saved) {
        try {
            var items = new ListTag();
            collect(saved, "", items, BackpackCheckpoint::isPack, 0);
            if (items.isEmpty()) return;
            var copy = new CompoundTag();
            copy.putUUID("Player", player.getUUID());
            copy.put("Items", items);
            enqueue(player.server, "players", player.getStringUUID(), copy);
        } catch (RuntimeException e) {
            LOG.warn("Cannot checkpoint backpacks for {}", player.getUUID(), e);
        }
    }

    private static boolean isPack(String name) {
        var key = ResourceLocation.tryParse(name);
        if (key == null) return false;
        Class<?> type = BuiltInRegistries.ITEM.get(key).getClass();
        while (type != null) {
            if (type.getName().equals("com.tiviacz.travelersbackpack.items.TravelersBackpackItem")) return true;
            type = type.getSuperclass();
        }
        return false;
    }

    // Include Curios/NeoForge attachments, inventory and nested containers.
    static void collect(Tag tag, String path, ListTag items, Predicate<String> isPack, int depth) {
        if (depth > 48) return;
        if (tag instanceof CompoundTag data) {
            String id = data.getString("id");
            if (id.startsWith("travelersbackpack:") && isPack.test(id)) {
                var item = new CompoundTag();
                item.putString("Path", path);
                item.put("Stack", data.copy());
                items.add(item);
                return;
            }
            for (String key : data.getAllKeys()) {
                var child = data.get(key);
                if (child instanceof CompoundTag || child instanceof ListTag)
                    collect(child, path + "/" + key, items, isPack, depth + 1);
            }
        } else if (tag instanceof ListTag list) {
            for (int i = 0; i < list.size(); i++)
                collect(list.get(i), path + "[" + i + "]", items, isPack, depth + 1);
        }
    }

    public static void placed(ServerLevel level, BlockEntity block, CompoundTag saved) {
        try {
            var stack = saved.getCompound("Backpack");
            if (!isPack(stack.getString("id"))) return;
            var copy = new CompoundTag();
            String dimension = level.dimension().location().toString();
            long pos = block.getBlockPos().asLong();
            copy.putString("Dimension", dimension);
            copy.putLong("Pos", pos);
            copy.put("Backpack", stack.copy());
            copy.putBoolean("SleepingBag", saved.getBoolean("SleepingBag"));
            enqueue(level.getServer(), "placed", dimension.replace(':', '_').replace('/', '_') + "_" + pos, copy);
        } catch (RuntimeException e) {
            LOG.warn("Cannot checkpoint placed backpack at {}", block.getBlockPos(), e);
        }
    }

    private static void enqueue(MinecraftServer server, String kind, String key, CompoundTag copy) {
        Path dir = server.getWorldPath(LevelResource.ROOT).resolve("ccec-recovery/backpacks").resolve(kind);
        IOUtilities.withIOWorker(() -> {
            try {
                write(dir, key, copy);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                // Don't fail the shared NeoForge save chain.
                try { LOG.warn("Backpack checkpoint failed for {}", key, e); }
                catch (OutOfMemoryError ignored) {}
            }
        });
    }

    static void write(Path dir, String key, CompoundTag copy) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve(key + ".dat");
        Path old = dir.resolve(key + ".previous.dat");
        boolean valid = false;
        if (Files.exists(file)) {
            try {
                if (copy.equals(NbtIo.readCompressed(file, NbtAccounter.create(LIMIT)))) return;
                valid = true;
            } catch (IOException | RuntimeException failure) {
                LOG.warn("Damaged checkpoint {}, keeping previous generation", file, failure);
            }
        }
        if (Files.getFileStore(dir).getUsableSpace() < (256L << 20))
            throw new IOException("low disk space");
        Path temp = Files.createTempFile(dir, "pack-", ".tmp");
        try {
            NbtIo.writeCompressed(copy, temp);
            if (!copy.equals(NbtIo.readCompressed(temp, NbtAccounter.create(LIMIT))))
                throw new IOException("backpack checkpoint mismatch");
            if (valid) Files.move(file, old, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
