package com.example.examplemod.quarry;

import com.example.examplemod.multiblock.MineBlueprints;
import com.simibubi.create.content.contraptions.gantry.GantryCarriageBlock;
import com.simibubi.create.content.kinetics.gantry.GantryShaftBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/** Owns the blocks between departure from and return to the mounting positions. */
final class QuarryBridge {
    record Piece(BlockPos offset,BlockState state) {}
    final Map<BlockPos,Piece> pieces=new LinkedHashMap<>();
    private Direction facing=Direction.NORTH;

    boolean matches(BlockState expected,BlockState actual){
        if(!actual.is(expected.getBlock()))return false;
        if(QuarryPlan.isVerticalRod(expected))return QuarryPlan.isVerticalRod(actual);
        if(actual.getBlock() instanceof GantryCarriageBlock){
            return actual.getValue(GantryCarriageBlock.FACING)==expected.getValue(GantryCarriageBlock.FACING)
                    && GantryCarriageBlock.getValidGantryShaftAxis(actual)==GantryCarriageBlock.getValidGantryShaftAxis(expected);
        }
        return !(actual.getBlock() instanceof GantryShaftBlock)
                || actual.getValue(GantryShaftBlock.FACING)==expected.getValue(GantryShaftBlock.FACING);
    }

    boolean start(ServerLevel level,BlockPos controller,Direction direction,QuarryPlan plan){
        if(!pieces.isEmpty())return direction==facing && pieces.keySet().equals(plan.moving.keySet());
        var staged=new LinkedHashMap<BlockPos,Piece>();
        for(var part:plan.moving.entrySet()){
            var pos=plan.plan.worldPosition(part.getKey(),controller,direction);
            if(!level.hasChunkAt(pos))return false;
            var state=level.getBlockState(pos);
            if(!matches(MineBlueprints.rotate(part.getValue(),MineBlueprints.rotation(direction)),state))return false;
            staged.put(part.getKey(),new Piece(pos.subtract(controller),state));
        }
        facing=direction;
        for(var entry:staged.entrySet()){
            var pos=controller.offset(entry.getValue().offset());
            if(!level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE|Block.UPDATE_SUPPRESS_DROPS)){
                park(level,controller,false);
                return false;
            }
            pieces.put(entry.getKey(),entry.getValue());
        }
        for(var part:pieces.values())level.updateNeighborsAt(controller.offset(part.offset()),part.state().getBlock());
        return true;
    }

    void park(ServerLevel level,BlockPos controller,boolean dismantling){
        if(!dismantling && pieces.values().stream().anyMatch(p->!level.hasChunkAt(controller.offset(p.offset()))))return;
        var returning=Map.copyOf(pieces);
        pieces.clear();
        for(var part:returning.values()){
            var pos=controller.offset(part.offset());
            if(level.hasChunkAt(pos) && level.getBlockState(pos).isAir()
                    && level.setBlock(pos,part.state(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE))continue;
            Block.popResource(level,controller,new ItemStack(part.state().getBlock()));
        }
        for(var part:returning.values()){
            var pos=controller.offset(part.offset());
            if(level.hasChunkAt(pos))level.updateNeighborsAt(pos,part.state().getBlock());
        }
    }

    BlockState localState(Piece piece){
        var inverse=switch(facing){
            case EAST -> Rotation.COUNTERCLOCKWISE_90;
            case WEST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            default -> Rotation.NONE;
        };
        return MineBlueprints.rotate(piece.state(),inverse);
    }

    void write(CompoundTag tag){
        if(pieces.isEmpty())return;
        tag.putString("BridgeFacing",facing.getName());
        var list=new ListTag();
        pieces.forEach((mount,piece)->{
            var entry=new CompoundTag();
            entry.putLong("Mount",mount.asLong());
            entry.putLong("Offset",piece.offset().asLong());
            entry.put("State",NbtUtils.writeBlockState(piece.state()));
            list.add(entry);
        });
        tag.put("BridgeParts",list);
    }

    void read(CompoundTag tag){
        pieces.clear();
        facing=Direction.byName(tag.getString("BridgeFacing"));
        if(facing==null)facing=Direction.NORTH;
        var list=tag.getList("BridgeParts",Tag.TAG_COMPOUND);
        for(int i=0;i<list.size();i++){
            var entry=list.getCompound(i);
            var state=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),entry.getCompound("State"));
            pieces.put(BlockPos.of(entry.getLong("Mount")),new Piece(BlockPos.of(entry.getLong("Offset")),state));
        }
    }
}
