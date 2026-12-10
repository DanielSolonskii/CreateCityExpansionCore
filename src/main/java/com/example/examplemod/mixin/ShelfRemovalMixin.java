package com.example.examplemod.mixin;

import com.example.examplemod.belt.*;
import com.simibubi.create.content.kinetics.belt.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=BeltBlock.class,remap=false)
public class ShelfRemovalMixin {
    @Inject(method="getCloneItemStack",at=@At("HEAD"),cancellable=true)
    private void ccec$pick(BlockState state,HitResult hit,LevelReader level,BlockPos pos,Player p,CallbackInfoReturnable<ItemStack> result){
        if(level.getBlockEntity(pos) instanceof ShelfCarrier c && c.ccec$shelf()!=null)
            result.setReturnValue(new ItemStack(BuiltInRegistries.ITEM.get(ShelfConnector.ID)));
    }
    @Inject(method="onRemove",at=@At("HEAD"))
    private void ccec$unload(BlockState state,Level world,BlockPos pos,BlockState next,boolean moving,CallbackInfo ci){
        if(world.isClientSide || moving || state.is(next.getBlock()) || !(world.getBlockEntity(pos) instanceof ShelfCarrier c) || c.ccec$shelf()==null)return;
        for(boolean forward:new boolean[]{false,true}){
            var p=pos;var current=state;
            while(world.getBlockEntity(p) instanceof BeltBlockEntity belt && ((ShelfCarrier)belt).ccec$shelf()!=null){
                ((ShelfCarrier)belt).ccec$shelf().spill(belt);
                p=BeltBlock.nextSegmentPosition(current,p,forward);
                if(p==null || !world.hasChunkAt(p))break;
                current=world.getBlockState(p);
                if(!(current.getBlock() instanceof BeltBlock))break;
            }
        }
    }
}
