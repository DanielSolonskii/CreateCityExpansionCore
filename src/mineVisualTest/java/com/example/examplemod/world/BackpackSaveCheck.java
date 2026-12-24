package com.example.examplemod.world;

import java.nio.file.Files;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

public final class BackpackSaveCheck {
    public static void main(String[] args) throws Exception {
        var dir = Files.createTempDirectory("backpack-test");
        var pack = new CompoundTag();
        pack.putString("id", "travelersbackpack:standard");
        pack.putInt("count", 1);
        var contents = new CompoundTag();
        contents.putInt("Sentinel", 346);
        pack.put("components", contents);
        var player = new CompoundTag();
        var inventory = new ListTag();
        inventory.add(pack);
        var hose = new CompoundTag();
        hose.putString("id", "travelersbackpack:hose");
        inventory.add(hose);
        player.put("Inventory", inventory);
        var attachment = new CompoundTag();
        attachment.put("curios:inventory", pack.copy());
        player.put("neoforge:attachments", attachment);
        var items = new ListTag();
        BackpackCheckpoint.collect(player, "", items, "travelersbackpack:standard"::equals, 0);
        contents.putInt("Sentinel", 0);
        if (items.size() != 2 || items.getCompound(0).getCompound("Stack")
                .getCompound("components").getInt("Sentinel") != 346) throw new AssertionError();
        var snapshot = new CompoundTag();
        snapshot.put("Items", items);
        BackpackCheckpoint.write(dir, "test", snapshot);
        BackpackCheckpoint.write(dir, "test", snapshot);
        var old = dir.resolve("test.previous.dat");
        if (Files.exists(old)) throw new AssertionError();
        var other = snapshot.copy();
        other.putInt("Version", 2);
        BackpackCheckpoint.write(dir, "test", other);
        if (!snapshot.equals(NbtIo.readCompressed(old, NbtAccounter.unlimitedHeap()))) throw new AssertionError();
        var empty = new ListTag();
        BackpackCheckpoint.collect(new CompoundTag(), "", empty, s -> true, 0);
        if (!empty.isEmpty()) throw new AssertionError();
        Files.delete(old);
        Files.delete(dir.resolve("test.dat"));
        Files.delete(dir);
        System.out.println("PASS player, Curios, copy isolation, deduplication and rotation");
    }
}
