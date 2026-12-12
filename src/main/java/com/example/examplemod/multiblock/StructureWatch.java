package com.example.examplemod.multiblock;

import java.util.HashSet;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;

/** Main-thread cache for block geometry only. Inventories, power and ownership remain live. */
public final class StructureWatch {
    public interface Section { Object ccec$revision(); }
    private Object layout;
    private Direction facing;
    private BlockPos origin;
    private SectionPos[] sections;
    private Object[] tokens;
    private long deadline;

    private Object token(Level level, SectionPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.x(), pos.z());
        int index = level.getSectionIndexFromSectionY(pos.y());
        if (chunk == null || index < 0 || index >= chunk.getSectionsCount()) return null;
        return chunk.getSection(index) instanceof Section s ? s.ccec$revision() : null;
    }

    public boolean fresh(Level level, Object key, BlockPos pos, Direction face) {
        if (layout != key || face != facing || !pos.equals(origin) || level.getGameTime() >= deadline) return false;
        for (int i = 0; i < sections.length; i++) {
            if (tokens[i] == null || tokens[i] != token(level, sections[i])) return false;
        }
        return true;
    }

    public void remember(Level level, BlueprintCatalog.Plan plan, BlockPos pos, Direction face) {
        remember(level, plan, pos, face, add -> {
            for (var part : plan.parts()) add.accept(plan.worldPosition(part.position(), pos, face));
        });
    }

    public void remember(Level level, Object key, BlockPos pos, Direction face,
                         Consumer<Consumer<BlockPos>> enumerate) {
        if (layout != key || facing != face || !pos.equals(origin)) {
            var unique = new HashSet<SectionPos>();
            enumerate.accept(p -> unique.add(SectionPos.of(p)));
            sections = unique.toArray(SectionPos[]::new);
            tokens = new Object[sections.length];
            layout = key;
            facing = face;
            origin = pos.immutable();
        }
        for (int i = 0; i < sections.length; i++) tokens[i] = token(level, sections[i]);
        long now = level.getGameTime();
        deadline = now + 61 + Math.floorMod(pos.hashCode() - now, 40);
    }
}
