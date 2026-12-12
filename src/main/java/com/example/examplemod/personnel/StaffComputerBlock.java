package com.example.examplemod.personnel;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

final class StaffComputerBlock extends StaffWorkBlocks implements net.minecraft.world.level.block.EntityBlock {
    static final BooleanProperty OCCUPIED = BooleanProperty.create("occupied");
    enum Activity implements net.minecraft.util.StringRepresentable {
        IDLE, RESEARCH_IDLE, WORKING, WAITING;
        @Override public String getSerializedName(){return name().toLowerCase(java.util.Locale.ROOT);}
    }
    static final net.minecraft.world.level.block.state.properties.EnumProperty<Activity> ACTIVITY=
            net.minecraft.world.level.block.state.properties.EnumProperty.create("activity",Activity.class);
    enum DisplayPower implements net.minecraft.util.StringRepresentable {
        AUTO, ON, OFF;
        @Override public String getSerializedName(){return name().toLowerCase(java.util.Locale.ROOT);}
    }
    static final net.minecraft.world.level.block.state.properties.EnumProperty<DisplayPower> DISPLAY=
            net.minecraft.world.level.block.state.properties.EnumProperty.create("display",DisplayPower.class);
    static boolean screenOn(BlockState state){
        return switch(state.getValue(DISPLAY)){
            case AUTO -> state.getValue(OCCUPIED);
            case ON -> true;
            case OFF -> false;
        };
    }
    private static final MapCodec<StaffComputerBlock> CODEC = simpleCodec(StaffComputerBlock::new);

    StaffComputerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(OCCUPIED,false).setValue(DISPLAY,DisplayPower.AUTO).setValue(ACTIVITY,Activity.IDLE));
    }

    @Override protected MapCodec<StaffComputerBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(OCCUPIED,DISPLAY,ACTIVITY);
    }

    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moved) {
        if (!level.isClientSide && !previous.is(this)) level.scheduleTick(pos,this,1);
    }
    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        level.getBlockEntity(pos); // Create the screen entity when upgrading old chunks.
        refresh(level,pos,StaffComputers.get(level).occupied(level,pos));
    }

    @Override public ResearchComputer newBlockEntity(BlockPos pos,BlockState state){return new ResearchComputer(pos,state);}
    @Override public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(Level level,BlockState state,net.minecraft.world.level.block.entity.BlockEntityType<T> type){
        return !level.isClientSide && type==StaffBench.COMPUTER_TYPE.get() && state.getValue(OCCUPIED)
                ? (world,pos,s,entity)->((ResearchComputer)entity).work((ServerLevel)world):null;
    }
    private static final net.minecraft.world.phys.AABB POWER_BUTTON=new net.minecraft.world.phys.AABB(12.55,3.8,1.5,15.1,4.28,3.55);
    private static final net.minecraft.world.phys.AABB MONITOR_CASE=new net.minecraft.world.phys.AABB(1.65,4.3,5.65,14.35,15.3,12.6);
    private static final net.minecraft.world.phys.AABB REAR_CASE=new net.minecraft.world.phys.AABB(2.5,5,12.6,13.5,14.55,15.6);
    // Project through the coarse block selection box onto the raised button beside the keyboard.
    static boolean hitsPower(BlockState state,BlockPos pos,net.minecraft.world.phys.Vec3 eye,net.minecraft.world.phys.BlockHitResult hit){
        var front=state.getValue(FACING);
        var normal=net.minecraft.world.phys.Vec3.atLowerCornerOf(front.getNormal());
        var side=net.minecraft.world.phys.Vec3.atLowerCornerOf(front.getClockWise().getNormal());
        var origin=eye.subtract(net.minecraft.world.phys.Vec3.atCenterOf(pos));
        var start=new net.minecraft.world.phys.Vec3(8+16*origin.dot(side),8+16*origin.y,8-16*origin.dot(normal));
        var ray=hit.getLocation().subtract(eye);
        var extended=ray.add(ray.normalize().scale(1.75));
        var end=start.add(16*extended.dot(side),16*extended.y,-16*extended.dot(normal));
        var point=POWER_BUTTON.clip(start,end);
        return point.isPresent() && start.y>=3.8 && MONITOR_CASE.clip(start,point.get()).isEmpty()
                && REAR_CASE.clip(start,point.get()).isEmpty();

    }
    @Override protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,net.minecraft.world.entity.player.Player player,net.minecraft.world.phys.BlockHitResult hit){
        if(hitsPower(state,pos,player.getEyePosition(),hit)){
            if(!level.isClientSide){
                if(player.isSpectator() || player instanceof net.minecraft.server.level.ServerPlayer sp &&
                        !com.example.examplemod.city.CityProtectionManager.canModify(sp.serverLevel(),sp,pos))
                    return net.minecraft.world.InteractionResult.FAIL;
                boolean on=!screenOn(state);
                level.setBlock(pos,state.setValue(DISPLAY,on?DisplayPower.ON:DisplayPower.OFF),Block.UPDATE_CLIENTS);
                level.playSound(null,pos,net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),
                        net.minecraft.sounds.SoundSource.BLOCKS,.3f,on?1.1f:.9f);
            }
            return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
        }
        if(!screenOn(state))return net.minecraft.world.InteractionResult.PASS;
        var pixel=ResearchComputer.pixel(state,pos,player.getEyePosition(),hit);
        if(pixel==null || !state.getValue(OCCUPIED))return net.minecraft.world.InteractionResult.PASS;
        if(player instanceof net.minecraft.server.level.ServerPlayer sp && level.getBlockEntity(pos) instanceof ResearchComputer pc)
            pc.click(sp.serverLevel(),sp,pixel[0],pixel[1]);
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }
    static void refresh(ServerLevel level, BlockPos pos, boolean occupied) {
        var state = level.getBlockState(pos);
        if (state.is(StaffWorkBlocks.COMPUTER.get()) && state.getValue(OCCUPIED) != occupied)
            level.setBlock(pos,state.setValue(OCCUPIED,occupied).setValue(ACTIVITY,Activity.IDLE),Block.UPDATE_CLIENTS);
    }
}
