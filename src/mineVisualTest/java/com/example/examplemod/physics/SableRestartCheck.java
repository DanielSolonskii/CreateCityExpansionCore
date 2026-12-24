package com.example.examplemod.physics;

import java.io.ByteArrayOutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

public final class SableRestartCheck {
    public static void main(String[] args) throws Exception {
        var world = Files.createTempDirectory("sable-check");
        var dir = Files.createDirectory(world.resolve("sublevels"));
        var file = dir.resolve("r.2.6.0.slvls");
        var id = UUID.randomUUID();
        try (var out = new RandomAccessFile(file.toFile(), "rw")) {
            out.setLength(6 * 4096);
            for (int i = 0; i < 5; i++) {
                out.seek(i * 4);
                out.writeInt(((i + 1) << 8) | 1);
                var plot = new CompoundTag();
                plot.putInt("plot_x", i == 4 ? 1 : 0);
                plot.putInt("plot_z", i < 2 ? 37 : 38);
                var tag = new CompoundTag();
                tag.put("plot", plot);
                tag.putUUID("uuid", i < 2 ? UUID.randomUUID() : id);
                tag.putInt("sample", i);
                var bytes = new ByteArrayOutputStream();
                NbtIo.writeCompressed(tag, bytes);
                out.seek((i + 1) * 4096);
                if (i == 4) {
                    out.writeInt(1);
                    out.writeByte(16);
                    Files.write(Files.createDirectory(dir.resolve("r.2.6.r")).resolve("4.slvl"), bytes.toByteArray());
                } else {
                    out.writeInt(1 + bytes.size());
                    out.writeByte(0);
                    out.write(bytes.toByteArray());
                }
            }
        }
        byte[] before = Files.readAllBytes(file);
        for (int pass = 0; pass < 2; pass++) {
            var slots = SablePlotReservations.scan(dir, 8);
            if (slots.cardinality() != 3 || !slots.get(37 << 8) || !slots.get(38 << 8)
                    || !slots.get(1 + (38 << 8)) || !Arrays.equals(before, Files.readAllBytes(file)))
                throw new AssertionError();
            try (var copies = Files.list(world.resolve("ccec-recovery/sable"))) {
                if (copies.count() != 4) throw new AssertionError();
            }
        }
        try (var paths = Files.walk(world)) {
            for (var entry : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(entry);
        }
        System.out.println("PASS duplicate UUIDs, conflicting plots, external record, read-only scan, archive");
    }
}
