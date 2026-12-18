package com.example.examplemod.territory;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityPlot;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.UUID;

/**
 * Bound to the synchronous server operation, including secondary writes (tree cutting,
 * roller fills, deployer items). Nested actions cannot shed their caller's restrictions.
 */
public final class CreateAction implements AutoCloseable {
    private static final ThreadLocal<CreateAction> CURRENT = new ThreadLocal<>();
    private final CreateAction parent;
    private final Level level;
    private final BlockPos source;
    private final UUID operator;

    private CreateAction(Level level, BlockPos source, UUID operator) {
        this.level = level;
        this.source = source;
        this.operator = operator;
        parent = CURRENT.get();
        CURRENT.set(this);
    }

    public static CreateAction machine(Level level, BlockPos source) {
        return level instanceof ServerLevel ? new CreateAction(level, source, null) : null;
    }

    public static CreateAction operator(Level level, UUID operator) {
        return level instanceof ServerLevel ? new CreateAction(level, null, operator) : null;
    }

    public static boolean active() {
        return CURRENT.get() != null;
    }

    public static UUID operatorId() {
        return active() ? CURRENT.get().operator : null;
    }

    public static boolean permits(Level level, BlockPos target) {
        if (!(level instanceof ServerLevel server)) return true;
        for (CreateAction action = CURRENT.get(); action != null; action = action.parent) {
            if (action.level != server) return false;
            if (action.operator != null) {
                var cities = CityManager.get(server.getServer().overworld());
                var land = cities.territoryAt(server.dimension().location(), target);
                if (!land.allows(cities, action.operator, true)
                        || LandGuard.administrativeBlock(server, target, land)) return false;
            } else if (action.source == null ? LandGuard.protectedAt(level, target)
                    : !LandGuard.canTransfer(level, action.source, target)) return false;
        }
        return true;
    }

    @Override
    public void close() {
        if (parent == null) CURRENT.remove();
        else CURRENT.set(parent);
    }

    /** The assembly controller, never the moving entity's current coordinates. */
    public interface Anchored {
        void ccec$controller(Level level, BlockPos pos);
        BlockPos ccec$origin(Level level);
    }

    public static UUID domain(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server) || pos == null) return null;
        var land = CityManager.landAt(server, pos);
        if (land.estate() != null) return land.estate().id();
        return land.city() == null ? null : land.city().getId();
    }

    public static BlockPos origin(Level level, Contraption contraption) {
        return contraption instanceof Anchored anchored ? anchored.ccec$origin(level) : null;
    }

    public static boolean fits(Level level, Contraption contraption, StructureTransform transform) {
        for (var block : contraption.getBlocks().values()) {
            if (level instanceof ServerLevel server && !LandEditScope.permits(server, transform.apply(block.pos()))) return false;
        }
        return true;
    }

    /** Glue covers a box, not just its selected diagonal. Test one position per intersected plot. */
    public static boolean mayGlue(ServerPlayer player, AABB box) {
        int left = CityPlot.plotXOf((int) Math.floor(box.minX));
        int right = CityPlot.plotXOf((int) Math.floor(Math.nextDown(box.maxX)));
        int north = CityPlot.plotZOf((int) Math.floor(box.minZ));
        int south = CityPlot.plotZOf((int) Math.floor(Math.nextDown(box.maxZ)));
        for (int x = left; x <= right; x++) {
            for (int z = north; z <= south; z++) {
                var pos = new BlockPos(x * CityPlot.PLOT_SIZE, 0, z * CityPlot.PLOT_SIZE);
                if (!LandGuard.canEdit(player.serverLevel(), player, pos)) return false;
            }
        }
        return true;
    }
}
