package com.example.examplemod.territory;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Synchronous edits which bypass NeoForge placement and break events. Scopes nest, e.g. a tool
 * triggering an explosion must not confer the player's building rights on the explosion.
 */
public final class LandEditScope implements AutoCloseable {
    private static final ResourceKey<Block> EXPERIENCE = ResourceKey.create(Registries.BLOCK,
            ResourceLocation.parse("create:experience_block"));
    private static final ResourceKey<Block> SUPER_EXPERIENCE = ResourceKey.create(Registries.BLOCK,
            ResourceLocation.parse("create_enchantment_industry:super_experience_block"));
    private static final ThreadLocal<LandEditScope> CURRENT = new ThreadLocal<>();
    private final LandEditScope parent;
    private final ServerPlayer player;
    private final BlockPos lightningSource;

    private LandEditScope(ServerPlayer player) {
        this(player, null);
    }

    private LandEditScope(ServerPlayer player, BlockPos lightningSource) {
        this.parent = CURRENT.get();
        this.player = player;
        this.lightningSource = lightningSource;
        CURRENT.set(this);
    }

    public static LandEditScope destruction() {
        return new LandEditScope(null);
    }

    public static LandEditScope lightning(BlockPos strike) {
        return new LandEditScope(null, strike.immutable());
    }

    public static LandEditScope tool(ServerPlayer player) {
        return new LandEditScope(player);
    }

    public static boolean permitsWrite(ServerLevel level, BlockPos pos, BlockState state) {
        if (permits(level, pos)) return true;
        // CEI charges nearby experience blocks during LightningBolt.tick. Allow only that
        // conversion in the struck claim, never fire, nested explosions or cross-border writes.
        var scope = CURRENT.get();
        return scope != null && scope.lightningSource != null && scope.parent == null
                && !CreateAction.active() && state.is(SUPER_EXPERIENCE) && level.hasChunkAt(pos)
                && level.getBlockState(pos).is(EXPERIENCE)
                && LandGuard.sameDomain(level, scope.lightningSource, pos);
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
