package com.example.examplemod.sawmill;
import com.example.examplemod.machine.MachinePanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;

final class BiotechBlock extends Block implements EntityBlock {
    static final IntegerProperty GROWTH = IntegerProperty.create("growth", 0, 2);
    static final IntegerProperty PLANTING = IntegerProperty.create("planting", 0, 2);

    BiotechBlock(Properties properties) {
        super(properties.noOcclusion());
        var initial = defaultBlockState().setValue(MachinePanels.COLOR, DyeColor.CYAN).setValue(GROWTH, 0);
        for (BooleanProperty connection : PipeBlock.PROPERTY_BY_DIRECTION.values()) initial = initial.setValue(connection, false);
        registerDefaultState(initial);
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(MachinePanels.COLOR, GROWTH, PLANTING);
        PipeBlock.PROPERTY_BY_DIRECTION.values().forEach(property -> builder.add(property));
    }

    private BlockState connected(Level level, BlockPos pos, BlockState state) {
        return connected(state, pos, other -> level.hasChunkAt(other) ? level.getBlockState(other) : null);
    }

    BlockState connected(BlockState state, BlockPos pos, java.util.function.Function<BlockPos,BlockState> lookup) {
        // Face-adjacent columns differ; height and placement order do not affect the planting.
        state = state.setValue(PLANTING, Math.floorMod(pos.getX() - pos.getZ(), 3));
        for (Direction direction : Direction.values()) {
            var neighbor = lookup.apply(pos.relative(direction));
            boolean joins = neighbor != null && neighbor.is(this);
            state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(direction), joins);
            if (direction == Direction.DOWN) state = state.setValue(GROWTH, joins ? (neighbor.getValue(GROWTH) + 1) % 3 : 0);
        }
        return state;
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return connected(context.getLevel(), context.getClickedPos(), defaultBlockState());
    }

    // A deferred pass also handles blueprint placements that suppress shape updates.
    void queueJunction(ServerLevel level, BlockPos pos) {
        level.scheduleTick(pos, this, 1);
        for (Direction direction : Direction.values()) {
            var other = pos.relative(direction);
            if (level.hasChunkAt(other) && level.getBlockState(other).is(this)) level.scheduleTick(other, this, 1);
        }
    }

    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moving) {
        super.onPlace(state, level, pos, previous, moving);
        if (!previous.is(this) && level instanceof ServerLevel server) queueJunction(server, pos);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        // An inserted or removed lower section can change the phase all the way to the roof.
        while (state.is(this)) {
            var updated = connected(level, pos, state);
            if (level.getBlockEntity(pos) instanceof VineNode node) {
                if (level.getBlockEntity(pos.below()) instanceof VineNode below && below.planting() != node.planting())
                    reconcilePlanting(level, pos);
                if (node.planting() >= 0) updated = updated.setValue(PLANTING, node.planting());
            }
            if (state != updated) level.setBlock(pos, updated, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            if (state.getValue(GROWTH).equals(updated.getValue(GROWTH))
                    && state.getValue(PLANTING).equals(updated.getValue(PLANTING))) break;
            pos = pos.above();
            state = level.getBlockState(pos);
        }
    }

    // Joining columns preserves the lowest explicit choice, including when new soil is added underneath.
    private void reconcilePlanting(ServerLevel level, BlockPos pos) {
        var base = pos;
        while (level.getBlockState(base.below()).is(this)) base = base.below();
        int selected = -1;
        var nodes = new java.util.ArrayList<VineNode>();
        for (var cursor = base; level.getBlockEntity(cursor) instanceof VineNode node; cursor = cursor.above()) {
            nodes.add(node);
            if (selected < 0) selected = node.planting();
        }
        for (var node : nodes) {
            if (node.planting() == selected) continue;
            node.setPlanting(selected);
            level.scheduleTick(node.getBlockPos(), this, 1);
        }
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        var result = state;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            result = result.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(rotation.rotate(side)),
                    state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side)));
        }
        return result;
    }

    @Override public boolean propagatesSkylightDown(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override protected int getLightBlock(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return 0;
    }
    public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new VineNode(pos,state);}
    @Override protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,net.minecraft.world.level.BlockGetter view,BlockPos pos,net.minecraft.world.phys.shapes.CollisionContext context){
        var shape=net.minecraft.world.phys.shapes.Shapes.block();
        if(!context.isHoldingItem(Sawmill.TOOL.get()) || !(view.getBlockEntity(pos) instanceof VineNode node))return shape;
        var links=view instanceof ServerLevel server?VineGarden.get(server).links(pos):node.visible;
        for(var link:links)shape=net.minecraft.world.phys.shapes.Shapes.or(shape,net.minecraft.world.phys.shapes.Shapes.create(VineLink.fitting(link.socket())));
        return shape;
    }
    @Override protected net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state,net.minecraft.world.level.BlockGetter view,BlockPos pos,net.minecraft.world.phys.shapes.CollisionContext context){
        return net.minecraft.world.phys.shapes.Shapes.block();
    }
    protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved){
        if(!next.is(this) && level instanceof ServerLevel server){
            VineGarden.get(server).clearSource(server,pos);
            queueJunction(server,pos);
        }
        super.onRemove(state,level,pos,next,moved);
    }
}
