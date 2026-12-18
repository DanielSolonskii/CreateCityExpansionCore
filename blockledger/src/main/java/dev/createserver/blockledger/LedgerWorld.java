package dev.createserver.blockledger;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Resolve serialized states only on the server thread, against the current world's registry. */
final class LedgerWorld {
    private final ServerLevel level;
    private final Map<String, BlockState> states = new HashMap<>();

    LedgerWorld(ServerLevel level) {
        this.level = level;
    }

    private BlockState parse(String text) {
        try {
            var state = BlockStateParser.parseForBlock(level.holderLookup(Registries.BLOCK), text, false).blockState();
            // A removed mod or a changed state definition must not turn into a default block.
            return BlockStateParser.serialize(state).equals(text) ? state : null;
        } catch (CommandSyntaxException ex) {
            return null;
        }
    }

    private static boolean supported(BlockState state) {
        return state != null && !state.hasBlockEntity()
                && !state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && !state.hasProperty(BlockStateProperties.BED_PART)
                && !state.is(Blocks.PISTON_HEAD)
                && !state.getOptionalValue(BlockStateProperties.EXTENDED).orElse(false);
    }

    record Change(BlockPos pos, BlockState expected, BlockState target) {
        boolean applicable(ServerLevel level) {
            return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                    && level.isLoaded(pos) && level.getBlockState(pos) == expected
                    && level.getBlockEntity(pos) == null;
        }

        boolean apply(ServerLevel level) {
            // Avoid automatic drops and recursive shape changes outside the confirmed selection.
            return applicable(level) && level.setBlock(pos, target,
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        }
    }

    Change resolve(RollbackPlan.Edit edit) {
        var before = states.computeIfAbsent(edit.expected(), this::parse);
        var after = states.computeIfAbsent(edit.target(), this::parse);
        if (!supported(before) || !supported(after)) return null;
        var pos = edit.pos();
        var change = new Change(new BlockPos(pos.x(), pos.y(), pos.z()), before, after);
        return change.applicable(level) ? change : null;
    }
}
