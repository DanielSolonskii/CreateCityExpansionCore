package com.example.examplemod.personnel;

import com.example.examplemod.city.CityProtectionManager;
import com.example.examplemod.machine.PanelPainterItem;
import com.example.examplemod.network.PaintSprayFeedback;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;

final class SampleCabinet extends DoublePlantBlock implements EntityBlock {
    private static final MapCodec<SampleCabinet> CODEC = simpleCodec(SampleCabinet::new);
    static final EnumProperty<DyeColor> ENAMEL = EnumProperty.create("enamel",DyeColor.class);
    static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    enum Assignment implements net.minecraft.util.StringRepresentable {
        FREE("free"), ENGINEER("engineer"), BOTANIST("botanist"), CUSTOM("custom");
        private final String id;
        Assignment(String id) { this.id = id; }
        @Override public String getSerializedName() { return id; }
        static Assignment forJob(String job) {
            return switch (job) {
                case "Инженер" -> ENGINEER;
                case "Ботаник" -> BOTANIST;
                case "Животновод", "Повар", "Оружейник" -> CUSTOM;
                default -> FREE;
            };
        }
    }
    static final EnumProperty<Assignment> ASSIGNMENT = EnumProperty.create("assignment", Assignment.class);

    SampleCabinet(Properties properties) {
        super(properties.lightLevel(state -> state.getValue(HALF) == DoubleBlockHalf.UPPER && state.getValue(ASSIGNMENT) != Assignment.FREE ? 7 : 0));
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH).setValue(ENAMEL,DyeColor.GREEN).setValue(ASSIGNMENT,Assignment.FREE));
    }
    @Override public MapCodec<SampleCabinet> codec(){return CODEC;}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){
        super.createBlockStateDefinition(builder);
        builder.add(FACING,ENAMEL,ASSIGNMENT);
    }
    @Override protected boolean mayPlaceOn(BlockState floor,BlockGetter level,BlockPos pos){
        return floor.isFaceSturdy(level,pos,Direction.UP);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){
        var state=super.getStateForPlacement(context);
        if(state==null || !context.getLevel().isUnobstructed(state,context.getClickedPos().above(),CollisionContext.empty()))return null;
        return state.setValue(FACING,context.getHorizontalDirection().getOpposite());
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack){
        if (!level.isClientSide) level.scheduleTick(pos,this,1);
        level.setBlock(pos.above(),state.setValue(HALF,DoubleBlockHalf.UPPER),Block.UPDATE_ALL);
    }
    @Override protected BlockState updateShape(BlockState state,Direction side,BlockState other,LevelAccessor world,BlockPos pos,BlockPos neighbor){
        if(side==Direction.DOWN && state.getValue(HALF)==DoubleBlockHalf.UPPER && other.is(this) && other.getValue(HALF)==DoubleBlockHalf.LOWER)
            return other.setValue(HALF,DoubleBlockHalf.UPPER);
        return super.updateShape(state,side,other,world,pos,neighbor);
    }
    @Override protected BlockState rotate(BlockState state,Rotation rotation){return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));}
    @Override protected BlockState mirror(BlockState state,Mirror mirror){return state.rotate(mirror.getRotation(state.getValue(FACING)));}
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){return box(0,0,0,16,16,16);}
    @Override public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos,BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? new CabinetPlate(pos,state) : null;
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.getOffhandItem().getItem() instanceof DyeItem || player.getOffhandItem().getItem() instanceof PanelPainterItem)
            return InteractionResult.PASS;
        if (state.getValue(ASSIGNMENT) != Assignment.FREE && hitsPlate(state,pos,player.getEyePosition(),hit)) {
            if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
            if (player instanceof ServerPlayer sp) CabinetPlate.open(sp,pos);
        } else if (!level.isClientSide) {
            var storage = getMenuProvider(state,level,pos);
            if (storage == null) return InteractionResult.PASS;
            player.openMenu(storage);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected MenuProvider getMenuProvider(BlockState state, Level level, BlockPos pos) {
        var base=lower(pos,state);
        return complete(level,base) && level.getBlockEntity(base) instanceof CabinetPlate cabinet ? cabinet : null;
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!level.isClientSide && state.getValue(HALF)==DoubleBlockHalf.LOWER)
            Containers.dropContentsOnDestroy(state,next,level,pos);
        if(level instanceof net.minecraft.server.level.ServerLevel world && state.getValue(HALF)==DoubleBlockHalf.LOWER && !state.is(next.getBlock())){
            var data=CityResearch.get(world);
            if(data.cabinets.remove(CityResearch.key(world,pos))!=null)data.setDirty();
        }
        super.onRemove(state,level,pos,next,moved);
    }

    static boolean hitsPlate(BlockState state, BlockPos pos, Vec3 eye, BlockHitResult hit) {
        Direction front=state.getValue(FACING);
        if (state.getValue(HALF)!=DoubleBlockHalf.LOWER || hit.getDirection()!=front) return false;
        // The selection box ends at the block face. Project the click onto the inset plaque.
        Vec3 ray=hit.getLocation().subtract(eye);
        double inward=-ray.dot(Vec3.atLowerCornerOf(front.getNormal()));
        if (inward<=0) return false;
        Vec3 local=hit.getLocation().add(ray.scale(.32/16/inward)).subtract(Vec3.atLowerCornerOf(pos));
        double x=switch(front){
            case NORTH -> local.x;
            case EAST -> local.z;
            case SOUTH -> 1-local.x;
            case WEST -> 1-local.z;
            default -> throw new IllegalStateException("Vertical cabinet facing");
        };
        return x>=8.94/16 && x<=14.48/16 && local.y>=6.1/16 && local.y<=7.65/16;
    }

    @Override public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(Level level,BlockState state,net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        return level.isClientSide && type==StaffBench.PLATE_TYPE.get() ? (world,pos,s,entity)->((CabinetPlate)entity).doors.tickLid() : null;
    }
    @Override protected void tick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (state.getValue(HALF) == DoubleBlockHalf.LOWER) {
            StaffComputers.get(level).refreshCabinet(level,pos);
            if (level.getBlockEntity(pos) instanceof CabinetPlate cabinet) cabinet.recheckViewers();
        }
    }
    static void display(net.minecraft.server.level.ServerLevel level, BlockPos base, Assignment assignment) {
        var state = level.getBlockState(base);
        if (complete(level,base) && state.getValue(ASSIGNMENT) != assignment)
            level.setBlock(base,state.setValue(ASSIGNMENT,assignment),Block.UPDATE_ALL);
    }

    static BlockPos lower(BlockPos pos,BlockState state){return state.getValue(HALF)==DoubleBlockHalf.UPPER?pos.below():pos;}
    static boolean complete(Level level,BlockPos lower){
        var base=level.getBlockState(lower);var top=level.getBlockState(lower.above());
        return base.is(StaffWorkBlocks.CABINET.get()) && base.getValue(HALF)==DoubleBlockHalf.LOWER
                && top.is(base.getBlock()) && top.getValue(HALF)==DoubleBlockHalf.UPPER;
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack,BlockState state,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit){
        boolean spray=stack.getItem() instanceof PanelPainterItem;
        DyeColor color;
        if(spray)color=PanelPainterItem.color(stack);
        else if(stack.getItem() instanceof DyeItem dye)color=dye.getDyeColor();
        else return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        var base=lower(pos,state);
        if(!player.mayBuild() || !complete(level,base))return ItemInteractionResult.FAIL;
        if(player instanceof ServerPlayer sp && (!CityProtectionManager.canModify(sp.serverLevel(),sp,base)
                || !CityProtectionManager.canModify(sp.serverLevel(),sp,base.above()))){
            player.displayClientMessage(Component.translatable("message.createcityexpansioncore.panel_painter.denied"),true);
            return ItemInteractionResult.FAIL;
        }
        if(!level.isClientSide && state.getValue(ENAMEL)!=color){
            if(!level.setBlock(base,level.getBlockState(base).setValue(ENAMEL,color),Block.UPDATE_ALL))return ItemInteractionResult.FAIL;
            if(!spray)stack.consume(1,player);
            else if(player instanceof ServerPlayer sp)PaintSprayFeedback.send(sp,hand,hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(.025)),color);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
}
