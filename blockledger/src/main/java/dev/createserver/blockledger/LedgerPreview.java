package dev.createserver.blockledger;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Only the server thread touches a preview, including its set of intervening edits. */
final class LedgerPreview {
    private static final long TIMEOUT = TimeUnit.SECONDS.toNanos(60);
    final CommandSourceStack source;
    final ServerLevel level;
    final String dimension;
    final Action action;
    final String token = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    final String originalBatch;
    final ArrayDeque<LedgerWorld.Change> changes = new ArrayDeque<>();
    // During the query remember concurrent edits. Once prepared, retain only the
    // confirmed positions and remove them on any intervening block change.
    private final Set<BlockPos> positions = new HashSet<>();
    private boolean overflow;
    private long expires = System.nanoTime() + TIMEOUT;
    private boolean ready;
    int skipped;
    int applied;

    LedgerPreview(CommandSourceStack source, String originalBatch) {
        this.source = source;
        this.level = source.getLevel();
        this.dimension = level.dimension().location().toString();
        this.originalBatch = originalBatch;
        this.action = originalBatch.isEmpty() ? Action.ROLLBACK : Action.RESTORE;
    }

    void invalidate(Entry entry) {
        if (!dimension.equals(entry.dimension()) || token.equals(entry.batch())) return;
        var pos = new BlockPos(entry.x(), entry.y(), entry.z());
        if (ready) positions.remove(pos);
        else if (positions.size() >= RollbackPlan.MAX_ROWS) overflow = true;
        else positions.add(pos);
    }

    boolean expired() {
        return System.nanoTime() - expires >= 0;
    }

    boolean ready() {
        return ready;
    }

    void prepare(RollbackPlan plan) {
        if (overflow) throw new IllegalArgumentException("Мир изменился во время поиска. Повторите запрос.");
        skipped = plan.conflicts();
        var world = new LedgerWorld(level);
        for (var edit : plan.edits()) {
            var change = world.resolve(edit);
            if (change == null || positions.contains(change.pos())) skipped++;
            else changes.add(change);
        }
        positions.clear();
        for (var change : changes) positions.add(change.pos());
        ready = true;
        expires = System.nanoTime() + TIMEOUT;
    }

    /** Re-check each coordinate, even after confirmation and even if the state now looks identical. */
    void step(LedgerSession session) {
        var player = source.getPlayer();
        String uuid = player == null ? "" : player.getStringUUID();
        for (int i = 0; i < 64 && !changes.isEmpty() && session.store.canEdit(); i++) {
            var change = changes.removeFirst();
            if (!positions.remove(change.pos()) || !change.apply(level)) {
                skipped++;
                continue;
            }
            BlockPos pos = change.pos();
            var actual = level.getBlockState(pos);
            if (actual == change.expected()) {
                skipped++;
                continue;
            }
            applied++;
            session.record(Entry.at(level, pos, source.getTextName(), uuid, action, change.expected(), actual,
                    originalBatch.isEmpty() ? "" : "возврат #" + originalBatch, token));
        }
    }
}
