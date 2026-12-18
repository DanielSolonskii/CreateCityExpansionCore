package com.example.examplemod.territory;

import com.example.examplemod.block.CityPylonBlock;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityProtectionManager;
import com.example.examplemod.estate.EstateOfficeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.List;

/** Server-side checks for effects without a trustworthy player. Never force-load a chunk. */
public final class LandGuard {
    private LandGuard() {}

    private static TerritoryContext at(Level level, BlockPos pos) {
        return level instanceof ServerLevel server ? CityManager.landAt(server, pos) : TerritoryContext.WILDERNESS;
    }

    public static boolean protectedAt(Level level, BlockPos pos) {
        return !at(level, pos).isWilderness();
    }

    /** A deployer may present its owner's UUID. Its machine must still have access at the target. */
    public static boolean canEdit(ServerLevel level, ServerPlayer player, BlockPos pos) {
        if (player instanceof FakePlayer) {
            return CreateAction.active() ? CreateAction.permits(level, pos) : !protectedAt(level, pos);
        }
        if (!CityProtectionManager.canModify(level, player, pos)) return false;
        var land = at(level, pos);
        if (land.quarantined()) return false;
        return !administrativeBlock(level, pos, land) || land.city().isAdmin(player.getUUID());
    }

    // A builder may use the surrounding plot, but cannot move the registered desk or pylon
    // with an area tool or a local machine. A vacant address must still allow rebuilding.
    static boolean administrativeBlock(Level level, BlockPos pos, TerritoryContext land) {
        if (land.city() == null) return false;
        if (land.estate() != null) {
            return pos.equals(land.estate().office()) && (!level.hasChunkAt(pos)
                    || level.getBlockState(pos).getBlock() instanceof EstateOfficeBlock);
        }
        return pos.equals(land.city().getPylonPos()) && (!level.hasChunkAt(pos)
                || level.getBlockState(pos).getBlock() instanceof CityPylonBlock);
    }

    /** One city's core and each of its estates have different sets of local builders. */
    public static boolean sameDomain(Level level, BlockPos source, BlockPos target) {
        var to = at(level, target);
        return !to.quarantined() && to.equals(at(level, source));
    }

    /** For writes only. Removing or extracting something from the source also needs a source check. */
    public static boolean canTransfer(Level level, BlockPos source, BlockPos target) {
        var to = at(level, target);
        return to.isWilderness() || !to.quarantined() && to.equals(at(level, source))
                && !administrativeBlock(level, target, to);
    }

    /** Keep the original list, including its order, for vanilla, modded explosions and client sync. */
    public static void filterExplosion(Level level, List<BlockPos> blocks) {
        if (!(level instanceof ServerLevel server) || blocks.isEmpty()) return;
        blocks.removeIf(pos -> protectedAt(server, pos));
    }
}
