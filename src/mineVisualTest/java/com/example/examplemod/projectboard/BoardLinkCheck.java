package com.example.examplemod.projectboard;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.loading.LoadingModList;

/** Rebuild the public map directory from saved markers without loading chunks. */
public final class BoardLinkCheck {
    public static void main(String[] args) {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var rows = new ListTag();
        var server = board(rows, 1, BoardScope.SERVER);
        var city = board(rows, 2, BoardScope.CITY);
        var hidden = board(rows, 3, BoardScope.PRIVATE);
        var replaced = board(rows, 4, BoardScope.SERVER);
        rows.getCompound(3).getCompound("Plan").putUUID("Id", UUID.randomUUID());
        var conflict = board(rows, 5, BoardScope.SERVER);
        rows.getCompound(4).remove("ProjectId");
        var root = new CompoundTag();
        root.put("Boards", rows);
        var index = BoardMapIndex.load(root, null);
        var dim = "minecraft:overworld";
        var link = index.publicProject(dim, server);
        if (link == null || !link.title().equals("Site 1") || link.pos() != 1 || !link.dimension().equals(dim)
                || index.publicProject(dim, city) == null || index.publicProject(dim, hidden) != null
                || index.publicProject(dim, replaced) != null || index.publicProject(dim, conflict) != null) {
            throw new AssertionError("Incorrect public board projection");
        }
        index.remove(BlockPos.of(1));
        if (index.publicProject(dim, server) != null) throw new AssertionError("Removed marker is still public");
        System.out.println("PASS: public map links exclude private, replaced, conflicted and removed boards");
    }

    private static UUID board(ListTag rows, long pos, BoardScope scope) {
        var row = new CompoundTag();
        UUID id = UUID.randomUUID();
        row.putLong("Pos", pos);
        row.putString("Title", "Site " + pos);
        row.putString("Scope", scope.name());
        row.putUUID("ProjectId", id);
        var plan = new CompoundTag();
        plan.putUUID("Id", id);
        row.put("Plan", plan);
        rows.add(row);
        return id;
    }
}
