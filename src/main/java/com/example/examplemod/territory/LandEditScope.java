package com.example.examplemod.territory;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Synchronous edits which bypass NeoForge placement and break events. Scopes nest, e.g. a tool
 * triggering an explosion must not confer the player's building rights on the explosion.
 */
public final class LandEditScope implements AutoCloseable {
    private static final ThreadLocal<LandEditScope> CURRENT = new ThreadLocal<>();
    private final LandEditScope parent;
    private final ServerPlayer player;

    private LandEditScope(ServerPlayer player) {
        this.parent = CURRENT.get();
        this.player = player;
        CURRENT.set(this);
    }

    public static LandEditScope destruction() {
        return new LandEditScope(null);
    }

    public static LandEditScope tool(ServerPlayer player) {
        return new LandEditScope(player);
    }

    public static boolean permits(ServerLevel level, BlockPos pos) {
        if (level.restoringBlockSnapshots) return true;
        if (!CreateAction.permits(level, pos)) return false;
        for (var scope = CURRENT.get(); scope != null; scope = scope.parent) {
            if (scope.player == null) return !LandGuard.protectedAt(level, pos);
            if (!LandGuard.canEdit(level, scope.player, pos)) return false;
        }
        return true;
    }

    @Override
    public void close() {
        if (parent == null) CURRENT.remove();
        else CURRENT.set(parent);
    }
}
