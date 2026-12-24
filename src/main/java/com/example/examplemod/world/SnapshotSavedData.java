package com.example.examplemod.world;

import com.mojang.logging.LogUtils;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.IOUtilities;

/** SavedData whose disk snapshot already owns all mutable state needed by the IO worker. */
public abstract class SnapshotSavedData extends SavedData {
    // Only the ordered IO queue updates this flag. A completion must never clear a later game edit.
    private volatile boolean writeFailed;

    /**
     * Called on the server thread. The returned supplier may run after any number of further
     * edits. Capture detached tags or immutable values here, never a world, registry or live map.
     * The public save(CompoundTag, ...) API still returns a caller-owned, editable snapshot.
     */
    protected abstract Supplier<CompoundTag> diskSnapshot(HolderLookup.Provider registries);

    @Override public final boolean isDirty() {
        return super.isDirty() || writeFailed;
    }

    @Override public final void save(File file, HolderLookup.Provider registries) {
        if (!isDirty()) return;
        var snapshot = diskSnapshot(registries);
        var header = NbtUtils.addCurrentDataVersion(new CompoundTag());
        IOUtilities.withIOWorker(() -> {
            try {
                writeSnapshot(file.toPath(), header, snapshot);
                writeFailed = false;
            } catch (IOException | RuntimeException | OutOfMemoryError failure) {
                // NeoForge chains all saved data with thenRunAsync. An exceptional completion
                // here would skip even unrelated saves queued behind a large terrain snapshot.
                writeFailed = true;
                try {
                    LogUtils.getLogger().error("Could not save {}. Will retry on the next save.", file, failure);
                } catch (OutOfMemoryError exhausted) {
                    // Best effort only. Preserve the retry flag even if the logger cannot allocate.
                }
            }
        });
        setDirty(false);
    }

    /** A financial handoff needs a synchronous write even when clean. Preserve its dirty flag. */
    public final void writeCheckpoint(Path target, HolderLookup.Provider registries) throws IOException {
        IOUtilities.waitUntilIOWorkerComplete();
        writeSnapshot(target, NbtUtils.addCurrentDataVersion(new CompoundTag()), diskSnapshot(registries));
    }

    private static void writeSnapshot(Path target, CompoundTag header, Supplier<CompoundTag> snapshot)
            throws IOException {
        header.put("data", snapshot.get());
        IOUtilities.writeNbtCompressed(header, target);
    }
}
