package com.example.examplemod.sawmill;

import com.example.examplemod.block.SimulatedCompat;
import com.example.examplemod.city.CityProtectionManager;
import com.example.examplemod.quarry.QuarryController;
import com.example.examplemod.electrical.DrillUnitBlock;
import com.example.examplemod.electrical.bridge.DcBridgeBlock;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import java.util.LinkedHashMap;

@EventBusSubscriber(modid=Sawmill.ID)
public final class WorkshopWrench {
    private WorkshopWrench(){}
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void click(PlayerInteractEvent.RightClickBlock event){
        if(!(event.getItemStack().getItem() instanceof WrenchItem) || event.getEntity().isShiftKeyDown())return;
        var pos=event.getPos();
        var state=event.getLevel().getBlockState(pos);
        if(!BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals(Sawmill.ID))return;
        var facing=state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)?BlockStateProperties.HORIZONTAL_FACING:BlockStateProperties.FACING;
        if(!state.hasProperty(facing))return;
        var face=event.getHitVec().getDirection();
        // On the bridge the front and side controls keep their existing direction-of-current action.
        if(state.getBlock() instanceof DcBridgeBlock && face!=Direction.UP)return;
        boolean ok=true;
        if(event.getEntity() instanceof ServerPlayer player){
            var current=state.getValue(facing);
            Direction next=facing==BlockStateProperties.HORIZONTAL_FACING?current.getClockWise():current.getClockWise(face.getAxis());
            if(next==current && facing==BlockStateProperties.FACING)next=current.getClockWise(face.getAxis()==Direction.Axis.Y?Direction.Axis.X:Direction.Axis.Y);
            ok=rotate(player,pos,state,facing,next,face,event.getItemStack());
            if(ok)player.serverLevel().playSound(null,pos,net.minecraft.sounds.SoundEvents.IRON_TRAPDOOR_CLOSE,net.minecraft.sounds.SoundSource.BLOCKS,.35f,1.55f);
        }
        event.setCanceled(true);
        event.setCancellationResult(ok?InteractionResult.sidedSuccess(event.getLevel().isClientSide):InteractionResult.FAIL);
    }
    private static boolean allowed(ServerPlayer p,BlockPos pos,Direction face,ItemStack tool){
        var level=p.serverLevel();
        return p.mayBuild() && level.isInWorldBounds(pos) && level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(p,pos) && p.mayUseItemAt(pos,face,tool) && CityProtectionManager.canModify(level,p,pos)
                && SimulatedCompat.canModifySubLevelBlock(p,level,pos);
    }
    static boolean rotate(ServerPlayer p,BlockPos pos,BlockState state,DirectionProperty property,Direction facing,Direction face,ItemStack tool){
        var level=p.serverLevel();
        if(!allowed(p,pos,face,tool))return false;
        var next=state.setValue(property,facing);
        if(state.getBlock() instanceof QuarryController console){
            var root=state.getValue(QuarryController.WING)?QuarryController.other(state,pos):pos;
            var base=level.getBlockState(root);
            if(!base.is(console) || base.getValue(QuarryController.WING))return false;
            var old=QuarryController.other(base,root);
            var rotated=base.setValue(property,facing);
            var dest=QuarryController.other(rotated,root);
            if(!allowed(p,root,face,tool) || !allowed(p,old,face,tool) || !allowed(p,dest,face,tool)
                    || !level.isEmptyBlock(dest) || !level.isUnobstructed(rotated,dest,net.minecraft.world.phys.shapes.CollisionContext.empty()))return false;
            return console.turn(level,root,rotated);
        }
        if(state.getBlock() instanceof CircularSaw){
            var mount=state.getValue(CircularSaw.MOUNT);
            if((mount==CircularSaw.Mount.WALL || mount==CircularSaw.Mount.FLAT) && face.getAxis()==state.getValue(CircularSaw.FACING).getAxis())
                next=state.setValue(CircularSaw.MOUNT,mount==CircularSaw.Mount.FLAT?CircularSaw.Mount.WALL:CircularSaw.Mount.FLAT);
            return changeSaw(p,pos,state,next,null,face,tool);
        }
        if(state.getBlock() instanceof DcBridgeBlock){
            var root=state.getValue(DcBridgeBlock.TFMG)?DcBridgeBlock.partner(pos,state):pos;
            var base=level.getBlockState(root);
            if(!base.is(state.getBlock()) || base.getValue(DcBridgeBlock.TFMG))return false;
            var old=DcBridgeBlock.partner(root,base);
            var rotated=base.setValue(property,facing);
            var target=DcBridgeBlock.partner(root,rotated);
            if(!allowed(p,root,face,tool)||!allowed(p,old,face,tool)||!allowed(p,target,face,tool)
                    ||!DcBridgeBlock.matches(base,level.getBlockState(old))||!level.isEmptyBlock(target))return false;
            var port=level.getBlockEntity(old);
            if(port==null || !port.saveWithoutMetadata(level.registryAccess()).getList("TerminalCables",10).isEmpty())return false;
            // Keep the EE controller and its settings at their original position.
            level.setBlock(root,rotated,Block.UPDATE_CLIENTS);
            level.removeBlock(old,false);
            level.setBlockAndUpdate(target,rotated.setValue(DcBridgeBlock.TFMG,true));
            level.updateNeighborsAt(root,base.getBlock());
            return true;
        }
        var changes=new LinkedHashMap<BlockPos,BlockState>();
        if(state.getBlock() instanceof DrillUnitBlock drill && state.getValue(DrillUnitBlock.PART)!=DrillUnitBlock.Part.SINGLE){
            var root=DrillUnitBlock.origin(pos,state);
            for(var d:BlockPos.betweenClosed(0,0,0,1,1,1)){
                var at=root.offset(d);
                var expected=drill.partState(d.getX(),d.getY(),d.getZ(),state.getValue(property));
                if(!allowed(p,at,face,tool) || level.getBlockState(at)!=expected)return false;
                changes.put(at,expected.setValue(property,facing));
            }
        }else if(state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)){
            var half=state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
            var other=half==DoubleBlockHalf.UPPER?pos.below():pos.above();
            if(!allowed(p,other,face,tool))return false;
            var second=level.getBlockState(other);
            if(!second.is(state.getBlock()) || second.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF)==half)return false;
            changes.put(other,second.setValue(property,facing));
            changes.put(pos,next);
        }else changes.put(pos,next);
        changes.forEach((at,s)->level.setBlock(at,s,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE));
        changes.forEach((at,s)->level.updateNeighborsAt(at,s.getBlock()));
        return true;
    }
    public static boolean paintSaw(ServerPlayer p,BlockPos pos,BlockState state,DyeColor color,Direction face,ItemStack tool){
        return changeSaw(p,pos,state,state,color,face,tool);
    }
    private static boolean changeSaw(ServerPlayer p,BlockPos pos,BlockState state,BlockState rotated,DyeColor color,Direction face,ItemStack tool){
        var level=p.serverLevel();
        var root=pos.subtract(CircularSaw.offset(state,state.getValue(CircularSaw.CELL)));
        var original=new java.util.HashSet<BlockPos>();
        for(int i=0;i<9;i++){
            var at=root.offset(CircularSaw.offset(state,i));
            if(!allowed(p,at,face,tool)||!CircularSaw.matches(level.getBlockState(at),state.setValue(CircularSaw.CELL,i)))return false;
            original.add(at);
        }
        if(color!=null){
            for(var at:original)level.setBlock(at,level.getBlockState(at).setValue(CircularSaw.PAINT,color),Block.UPDATE_CLIENTS);
            return true;
        }
        for(int i=0;i<9;i++){
            var at=root.offset(CircularSaw.offset(rotated,i));
            if(!allowed(p,at,face,tool)||!original.contains(at) && !level.isEmptyBlock(at))return false;
        }
        level.removeBlock(root,false);
        var foot=rotated.setValue(CircularSaw.CELL,1).setValue(CircularSaw.MOVING,false);
        level.setBlockAndUpdate(root,foot);
        ((CircularSaw)foot.getBlock()).setPlacedBy(level,root,foot,p,ItemStack.EMPTY);
        return true;
    }
}
