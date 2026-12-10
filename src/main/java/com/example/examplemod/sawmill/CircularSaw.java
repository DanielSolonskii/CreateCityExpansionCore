package com.example.examplemod.sawmill;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;

public final class CircularSaw extends HorizontalDirectionalBlock implements EntityBlock {
    public enum Mount implements StringRepresentable {
        FLOOR,WALL,CEILING,FLAT;
        public String getSerializedName(){return name().toLowerCase(java.util.Locale.ROOT);}
    }
    public static final EnumProperty<Mount> MOUNT=EnumProperty.create("mount",Mount.class);
    public static final IntegerProperty CELL=IntegerProperty.create("cell",0,8);
    public static final BooleanProperty MOVING=BooleanProperty.create("moving");
    public static final EnumProperty<net.minecraft.world.item.DyeColor> PAINT=com.example.examplemod.machine.MachinePanels.COLOR;
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos,BlockState state){
        return isFoot(state)?new SawRotor(pos,state):null;
    }
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(Level level,BlockState state,net.minecraft.world.level.block.entity.BlockEntityType<T> type){
        return type==Sawmill.ROTOR.get() && isFoot(state)?(world,pos,s,entity)->((SawRotor)entity).tick(world):null;
    }
    public static boolean matches(BlockState a,BlockState b){
        return a!=null && a.is(b.getBlock()) && a.getValue(CELL).equals(b.getValue(CELL)) && a.getValue(MOUNT)==b.getValue(MOUNT) && a.getValue(FACING)==b.getValue(FACING);
    }
    static Direction rise(BlockState s){return switch(s.getValue(MOUNT)){case FLOOR->Direction.UP;case CEILING->Direction.DOWN;default->s.getValue(FACING);};}
    static Direction across(BlockState s){return s.getValue(MOUNT)==Mount.WALL?Direction.UP:s.getValue(FACING).getClockWise();}
    private static final MapCodec<CircularSaw> CODEC=simpleCodec(CircularSaw::new);
    protected MapCodec<CircularSaw> codec(){return CODEC;}
    CircularSaw(Properties properties){super(properties);registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH).setValue(MOUNT,Mount.FLOOR).setValue(CELL,1).setValue(MOVING,false).setValue(PAINT,net.minecraft.world.item.DyeColor.GREEN));}
    protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING,MOUNT,CELL,PAINT,MOVING);}
    public static boolean isFoot(BlockState state){return state.getValue(CELL)==1;}
    public static BlockPos offset(BlockState state,int cell){
        return BlockPos.ZERO.relative(rise(state),cell/3).relative(across(state),cell%3-1);
    }
    public BlockState getStateForPlacement(BlockPlaceContext ctx){
        Direction face=ctx.getClickedFace();
        var mount=face==Direction.UP?Mount.FLOOR:face==Direction.DOWN?Mount.CEILING:
                ctx.isSecondaryUseActive()?Mount.WALL:Mount.FLAT;
        var state=defaultBlockState().setValue(FACING,face.getAxis().isHorizontal()?face:ctx.getHorizontalDirection().getOpposite()).setValue(MOUNT,mount);
        for(int cell=0;cell<9;cell++){
            var pos=ctx.getClickedPos().offset(offset(state,cell));
            var level=ctx.getLevel();
            if(level.isOutsideBuildHeight(pos)||!level.getWorldBorder().isWithinBounds(pos)||!level.hasChunkAt(pos)
                    ||ctx.getPlayer() instanceof net.minecraft.server.level.ServerPlayer player &&
                    !com.example.examplemod.city.CityProtectionManager.canModify(player.serverLevel(),player,pos)
                    ||!level.getBlockState(pos).canBeReplaced()||!level.getFluidState(pos).isEmpty()
                    ||(ctx.getPlayer()!=null && (!ctx.getPlayer().mayUseItemAt(pos,face,ctx.getItemInHand()) || !level.mayInteract(ctx.getPlayer(),pos))))return null;
        }
        return state;
    }
    public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack){
        if(!level.isClientSide)for(int i=0;i<9;i++)if(i!=1)level.setBlock(pos.offset(offset(state,i)),state.setValue(CELL,i),Block.UPDATE_ALL);
    }
    protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved){
        super.onRemove(state,level,pos,next,moved);
        if(level.isClientSide || next.is(this))return;
        var root=pos.subtract(offset(state,state.getValue(CELL)));
        for(int i=0;i<9;i++){
            var other=root.offset(offset(state,i));
            if(!other.equals(pos) && matches(level.getBlockState(other),state.setValue(CELL,i)))level.removeBlock(other,false);
        }
    }
    protected BlockState rotate(BlockState s,Rotation r){return s.setValue(FACING,r.rotate(s.getValue(FACING)));}
    protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState s,BlockGetter l,BlockPos p,net.minecraft.world.phys.shapes.CollisionContext c){
        var f=s.getValue(FACING);
        if(s.getValue(MOUNT)==Mount.FLAT)return box(0,5,0,16,11,16);
        boolean x=s.getValue(MOUNT)==Mount.WALL?f.getAxis()==Direction.Axis.X:f.getAxis()==Direction.Axis.Z;
        return x?box(0,0,5,16,16,11):box(5,0,0,11,16,16);
    }
}
