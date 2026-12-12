package com.example.examplemod.devtools;

import com.example.examplemod.multiblock.BlueprintMaterials;
import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.multiblock.BlueprintCatalog.Part;
import com.example.examplemod.multiblock.BlueprintCatalog.Plan;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.example.examplemod.multiblock.MineBlueprints;
import com.example.examplemod.multiblock.MineMultiblock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class BlueprintEditorWorld {
    public static final int REACH = 32;
    private static final int BLOCK_UPDATE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private BlueprintEditorWorld() {}

    public record Capture(BlockPos min, BlockPos max, Map<BlockPos, BlockState> blocks) {
        public Capture {
            blocks = Map.copyOf(blocks);
        }

        public boolean sawmill(){return blocks.values().stream().anyMatch(state->state.is(com.example.examplemod.sawmill.Sawmill.CONTROLLER.get()));}
        public Structure structure(){
            if(sawmill())return Structure.SAWMILL;
            var anchor=blocks.get(BlockPos.ZERO);
            if(anchor!=null && anchor.is(com.example.examplemod.crystal.Crystallizer.CONTROLLER.get())) return Structure.CRYSTALLIZER;
            if(anchor!=null && anchor.is(com.example.examplemod.livestock.Fishery.BARN.get()))return Structure.BARN;
            if(anchor!=null && (anchor.is(com.example.examplemod.livestock.Fishery.CONTROLLER.get()) || anchor.is(com.example.examplemod.livestock.Fishery.COOP.get()))) return anchor.is(com.example.examplemod.livestock.Fishery.COOP.get())?Structure.POULTRY:Structure.FISHERY;
            if(anchor!=null && anchor.is(com.example.examplemod.agro.Agro.CONTROLLER.get())) return Structure.AGROLAB;
            if(anchor!=null && anchor.is(com.example.examplemod.quarry.Quarry.CONTROLLER.get())) return Structure.QUARRY;
            if(anchor!=null && anchor.is(com.example.examplemod.defense.DefenseBattery.CONTROLLER.get())) return Structure.DEFENSE;
            return anchor!=null && anchor.is(com.example.examplemod.climate.ClimateStation.CONTROLLER.get()) ? Structure.CLIMATE : Structure.MINE;
        }
        public Plan preview(Tier tier) {
            List<Part> parts = blocks.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey()).map(entry -> new Part(entry.getKey(), entry.getValue(), Tier.I))
                    .toList();
            if(structure()!=Structure.MINE)return new Plan(structure(), tier,BlockPos.ZERO,parts);
            return new Plan(Structure.MINE, tier, MineBlueprints.anchorOf(blocks), parts);
        }
    }

    public record Placement(Plan plan, int anchorAboveBase) {
        public Placement(Plan plan) {
            this(plan, plan.anchor().getY() - plan.parts().stream()
                    .filter(part -> !part.state().isAir())
                    .mapToInt(part -> part.position().getY()).min().orElse(plan.anchor().getY()));
        }

        public BlockPos target(BlockHitResult hit) {
            var adjacent = hit.getBlockPos().relative(hit.getDirection());
            return hit.getDirection() == Direction.UP ? adjacent.above(anchorAboveBase) : adjacent;
        }
    }

    public static BlockHitResult aimHit(ServerPlayer player) {
        if (player.pick(REACH, 1.0F, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            return hit;
        }
        throw new IllegalArgumentException("Aim at a block within 32 blocks.");
    }

    public static BlockPos aim(ServerPlayer player, boolean adjacent) {
        var hit = aimHit(player);
        return adjacent ? hit.getBlockPos().relative(hit.getDirection()) : hit.getBlockPos();
    }

    public static Capture capture(ServerLevel level, BlockPos first, BlockPos second) {
        BlockPos min = new BlockPos(Math.min(first.getX(), second.getX()), Math.min(first.getY(), second.getY()),
                Math.min(first.getZ(), second.getZ()));
        BlockPos max = new BlockPos(Math.max(first.getX(), second.getX()), Math.max(first.getY(), second.getY()),
                Math.max(first.getZ(), second.getZ()));
        if (level.isOutsideBuildHeight(min) || level.isOutsideBuildHeight(max)
                || !level.getWorldBorder().isWithinBounds(min) || !level.getWorldBorder().isWithinBounds(max)) {
            throw new IllegalArgumentException("Selection must be within the build height and world border.");
        }
        Map<BlockPos, BlockState> selected = new HashMap<>();
        BlockPos controller = null;
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) {
                    throw new IllegalArgumentException("Part of the selection is in an unloaded chunk.");
                }
                for (int y = min.getY() >> 4; y <= max.getY() >> 4; y++) {
                    var section = chunk.getSection(chunk.getSectionIndex(y << 4));
                    if (section.hasOnlyAir()) continue;
                    for (BlockPos pos : BlockPos.betweenClosed(
                            Math.max(min.getX(), x << 4), Math.max(min.getY(), y << 4), Math.max(min.getZ(), z << 4),
                            Math.min(max.getX(), (x << 4) + 15), Math.min(max.getY(), (y << 4) + 15), Math.min(max.getZ(), (z << 4) + 15))) {
                        BlockState state = section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
                        if (state.isAir()) continue;
                        BlockPos cell = pos.immutable();
                        if (state.is(com.example.examplemod.livestock.Fishery.BARN.get()) || state.is(com.example.examplemod.livestock.Fishery.COOP.get()) || state.is(com.example.examplemod.livestock.Fishery.CONTROLLER.get()) || state.is(com.example.examplemod.agro.Agro.CONTROLLER.get()) || state.is(com.example.examplemod.crystal.Crystallizer.CONTROLLER.get()) || state.is(com.example.examplemod.quarry.Quarry.CONTROLLER.get()) && !state.getValue(com.example.examplemod.quarry.QuarryController.WING) || state.is(com.example.examplemod.defense.DefenseBattery.CONTROLLER.get()) || state.is(com.example.examplemod.climate.ClimateStation.CONTROLLER.get()) || state.is(CreateCityExpansionCore.MINE_CONTROLLER.get()) || state.is(com.example.examplemod.sawmill.Sawmill.CONTROLLER.get())) {
                            if (controller != null) {
                                throw new IllegalArgumentException("The selection must contain exactly one structure controller.");
                            }
                            controller = cell;
                        }
                        // A captured blade always previews and places at rest.
                        if (state.getBlock() instanceof com.example.examplemod.sawmill.CircularSaw)
                            state=state.setValue(com.example.examplemod.sawmill.CircularSaw.MOVING,false);
                        selected.put(cell, state);
                    }
                }
            }
        }
        if (controller == null) {
            throw new IllegalArgumentException("The selection must contain a mine, biodome or climate station controller.");
        }
        boolean climate=level.getBlockState(controller).is(com.example.examplemod.climate.ClimateStation.CONTROLLER.get());
        Direction facing = climate ? selected.values().stream().filter(s->s.is(CreateCityExpansionCore.TECHNICAL_SCREEN.get()))
                .map(s->s.getValue(BlockStateProperties.HORIZONTAL_FACING)).findFirst().orElse(Direction.NORTH)
                : level.getBlockState(controller).getValue(BlockStateProperties.HORIZONTAL_FACING);
        Direction right = facing.getClockWise();
        Direction back = facing.getOpposite();
        boolean sawmill=level.getBlockState(controller).is(com.example.examplemod.sawmill.Sawmill.CONTROLLER.get());
        boolean crystal=level.getBlockState(controller).is(com.example.examplemod.crystal.Crystallizer.CONTROLLER.get());
        boolean agro=level.getBlockState(controller).is(com.example.examplemod.livestock.Fishery.BARN.get()) || level.getBlockState(controller).is(com.example.examplemod.livestock.Fishery.COOP.get()) || level.getBlockState(controller).is(com.example.examplemod.livestock.Fishery.CONTROLLER.get()) || level.getBlockState(controller).is(com.example.examplemod.agro.Agro.CONTROLLER.get());
        boolean quarry=level.getBlockState(controller).is(com.example.examplemod.quarry.Quarry.CONTROLLER.get());
        boolean defense=level.getBlockState(controller).is(com.example.examplemod.defense.DefenseBattery.CONTROLLER.get());
        BlockPos origin = agro || crystal || quarry || defense || sawmill || climate ? controller : MineMultiblock.getOrigin(controller, facing);
        Rotation inverse = switch (facing) {
            case EAST -> Rotation.COUNTERCLOCKWISE_90;
            case WEST -> Rotation.CLOCKWISE_90;
            default -> MineBlueprints.rotation(facing);
        };
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (var entry : selected.entrySet()) {
            BlockPos delta = entry.getKey().subtract(origin);
            BlockPos local = new BlockPos(delta.getX() * right.getStepX() + delta.getZ() * right.getStepZ(),
                    delta.getY(), delta.getX() * back.getStepX() + delta.getZ() * back.getStepZ());
            var state = entry.getValue();
            if (crystal && state.is(com.example.examplemod.crystal.Crystallizer.HOLDER.get()))
                state = state.getBlock().defaultBlockState();
            blocks.put(local, MineBlueprints.rotate(state, inverse));
        }
        if(agro || crystal || quarry || defense || sawmill || climate)return new Capture(min,max,blocks);
        // Preserve explicitly empty cells of existing blueprints when they are in the selection.
        for (var entry : MineBlueprints.current().blocks(Tier.I).entrySet()) {
            if (!entry.getValue().isAir() || blocks.containsKey(entry.getKey())) continue;
            BlockPos local = entry.getKey();
            BlockPos pos = MineMultiblock.getWorldPosition(origin, facing, local.getX(), local.getY(), local.getZ());
            if (pos.getX() >= min.getX() && pos.getX() <= max.getX()
                    && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                    && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ()) {
                blocks.put(local, entry.getValue());
            }
        }
        return new Capture(min, max, blocks);
    }

    public static MineBlueprints.Layout merge(MineBlueprints.Layout layout, Tier tier, Capture capture) {
        Map<BlockPos, BlockState> additions = new HashMap<>(capture.blocks());
        if (tier != Tier.I) {
            for (Tier lower : Tier.values()) {
                if (lower == tier) {
                    break;
                }
                for (var entry : layout.blocks(lower).entrySet()) {
                    BlockState captured = additions.remove(entry.getKey());
                    if (captured == null || !BlueprintMaterials.matchesState(entry.getValue(), captured)) {
                        throw new IllegalArgumentException("Lower tier " + lower + " differs at "
                                + entry.getKey().toShortString());
                    }
                }
            }
        }
        return layout.replacing(tier, additions);
    }

    public static boolean canPlace(BlockState requested, BlockState actual) {
        return requested.isAir() ? actual.isAir()
                : actual.canBeReplaced() && actual.getFluidState().isEmpty() && !actual.hasBlockEntity();
    }

    private record Change(BlockPos pos, BlockState previous, BlockState next) {}

    public static void place(ServerLevel level, Plan plan, BlockPos target, Direction facing) {
        Rotation rotation = MineBlueprints.rotation(facing);
        List<Change> changes = new ArrayList<>();
        for (Part part : plan.parts()) {
            BlockPos pos = plan.worldPosition(part.position(), target, facing);
            if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos)) {
                throw new IllegalArgumentException("Cannot place outside the loaded build area: " + pos.toShortString());
            }
            BlockState old = level.getBlockState(pos);
            if (!canPlace(part.state(), old)) {
                throw new IllegalArgumentException("Placement blocked at " + pos.toShortString());
            }
            if (!part.state().isAir()) {
                changes.add(new Change(pos, old, MineBlueprints.rotate(part.state(), rotation)));
            }
        }
        int written = 0;
        try {
            for (Change change : changes) {
                written++;
                if (!change.previous().equals(change.next()) && !level.setBlock(change.pos(), change.next(), BLOCK_UPDATE_FLAGS)) {
                    throw new IllegalStateException("Could not set " + change.pos().toShortString());
                }
            }
            if(plan.structure()==Structure.MINE){
                var validation=MineMultiblock.validate(level,plan.worldPosition(MineBlueprints.CONTROLLER,target,facing));
                if(!validation.assembled())throw new IllegalStateException(validation.message());
            }else{
                for (Change change : changes) {
                    var actual = level.getBlockState(change.pos());
                    // Create recomputes tank caps immediately when a column joins.
                    if ((plan.structure() == Structure.AGROLAB || plan.structure()==Structure.FISHERY || plan.structure()==Structure.POULTRY || plan.structure()==Structure.BARN) && actual.is(change.next().getBlock())) continue;
                    if ((plan.structure() == Structure.CRYSTALLIZER || plan.structure() == Structure.SAWMILL)
                            && change.next().getBlock() instanceof com.simibubi.create.content.fluids.tank.FluidTankBlock
                            && actual.is(change.next().getBlock())) continue;
                    if (actual != change.next())
                        throw new IllegalStateException("Неполная установка: "+change.pos().toShortString()
                                + " " + actual + " / " + change.next());
                }
            }
            if(plan.structure()==Structure.QUARRY)
                com.example.examplemod.quarry.QuarryBelt.install(level,plan,target,facing);
        } catch (RuntimeException exception) {
            for (int index = written - 1; index >= 0; index--) {
                Change change = changes.get(index);
                try {
                    level.setBlock(change.pos(), change.previous(), BLOCK_UPDATE_FLAGS);
                } catch (RuntimeException rollbackFailure) {
                    exception.addSuppressed(rollbackFailure);
                }
            }
            throw exception;
        }
        for (Change change : changes) {
            level.blockUpdated(change.pos(), change.next().getBlock());
        }
    }
}
