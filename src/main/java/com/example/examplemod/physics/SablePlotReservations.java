package com.example.examplemod.physics;

import com.mojang.logging.LogUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

/**
 * The occupancy SavedData and Sable's region files can come from different
 * saves after a crash. Treat each stored plot as reserved for this session.
 * Never clear occupancy, relocate blocks, select a winning UUID or rewrite a region.
 */
public final class SablePlotReservations {
    public interface Holder { void ccec$reservePlots(BitSet slots); }
    private static final Logger LOG = LogUtils.getLogger();
    private static final int SECTOR = 4096;
    private static final long MAX_NBT = 64L << 20;
    private record Entry(Path path, int index, int span, UUID id) {}

    private SablePlotReservations() {}

    public static BitSet scan(Path folder, int logSide) {
        var reserved = new BitSet();
        if (!Files.isDirectory(folder)) return reserved;
        var first = new HashMap<Integer, Entry>();
        try (var files = Files.newDirectoryStream(folder, "*.slvls")) {
            for (Path file : files) {
                try (var in = new RandomAccessFile(file.toFile(), "r")) {
                    byte[] header = new byte[SECTOR];
                    in.readFully(header);
                    var spans = java.nio.ByteBuffer.wrap(header);
                    for (int i = 0; i < SECTOR / 4; i++) {
                        int span = spans.getInt();
                        if (span == 0) continue;
                        try {
                            var tag = read(in, file, i, span);
                            var plot = tag.getCompound("plot");
                            int x = plot.getInt("plot_x"), z = plot.getInt("plot_z");
                            if (!plot.contains("plot_x", Tag.TAG_INT) || !plot.contains("plot_z", Tag.TAG_INT)
                                    || x < 0 || z < 0 || x >= 1 << logSide || z >= 1 << logSide)
                                throw new IOException("invalid plot coordinates");
                            int slot = x + (z << logSide);
                            reserved.set(slot);
                            var current = new Entry(file, i, span, tag.getUUID("uuid"));
                            var previous = first.putIfAbsent(slot, current);
                            if (previous != null) {
                                LOG.warn("Conflicting Sable plot [{}, {}]: {} and {}", x, z, previous, current);
                                archive(current, tag);
                                try (var old = new RandomAccessFile(previous.path.toFile(), "r")) {
                                    archive(previous, read(old, previous.path, previous.index, previous.span));
                                }
                            }
                        } catch (IOException | RuntimeException e) {
                            LOG.error("Cannot inspect or archive Sable record {} at index {}", file, i, e);
                        }
                    }
                } catch (IOException e) {
                    LOG.error("Cannot inspect Sable storage {}", file, e);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.error("Incomplete Sable plot scan in {}", folder, e);
        }
        LOG.info("Reserved {} stored Sable plots in {}", reserved.cardinality(), folder);
        return reserved;
    }

    // Sable 2.0.5/6. Read only the header's live sectors, never stale free space.
    private static CompoundTag read(RandomAccessFile in, Path path, int index, int span) throws IOException {
        int start = span >>> 8, count = span & 255;
        if (start == 0 || count == 0) throw new IOException("invalid sector span");
        in.seek((long)start * SECTOR);
        int size = in.readInt();
        int flags = in.readUnsignedByte();
        var limit = NbtAccounter.create(MAX_NBT);
        if (flags == 16 && size == 1) {
            String name = path.getFileName().toString();
            String stem = name.substring(0, name.length() - ".slvls".length());
            // 2.0.5 passes getExternalPath(region), even for a numbered .slvls file.
            String region = stem.split("\\.").length == 4 ? stem.substring(0, stem.lastIndexOf('.')) : stem;
            Path external = path.resolveSibling(region + ".r").resolve(index + ".slvl");
            if (!Files.exists(external))
                external = path.resolveSibling(stem + ".s").resolve(index + ".slvl");
            return NbtIo.readCompressed(external, limit);
        }
        if (flags != 0 || size <= 1 || size > count * SECTOR - 4)
            throw new IOException("invalid Sable data length or flags");
        byte[] bytes = new byte[size - 1];
        in.readFully(bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes), limit);
    }

    private static void archive(Entry entry, CompoundTag tag) throws IOException {
        Path dir = entry.path.getParent().resolveSibling("ccec-recovery").resolve("sable");
        String name = entry.id + "-" + entry.path.getFileName() + "-" + entry.index + ".dat";
        if (Files.exists(dir.resolve(name))) return;
        Files.createDirectories(dir);
        Path temp = Files.createTempFile(dir, "plot-", ".tmp");
        try {
            NbtIo.writeCompressed(tag, temp);
            if (!tag.equals(NbtIo.readCompressed(temp, NbtAccounter.create(MAX_NBT))))
                throw new IOException("Sable recovery copy mismatch");
            Files.move(temp, dir.resolve(name));
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
