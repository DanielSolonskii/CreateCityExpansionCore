package com.example.examplemod.mixin;

import com.example.examplemod.belt.*;
import com.simibubi.create.content.kinetics.belt.*;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=BeltBlockEntity.class,remap=false)
public abstract class ShelfBeltMixin implements ShelfCarrier {
    @Unique private ShelfSegment ccec$segment;
    public ShelfSegment ccec$shelf(){return ccec$segment;}
    public void ccec$install(){if(ccec$segment==null)ccec$segment=new ShelfSegment();}
    @Unique private BeltBlockEntity ccec$belt(){return (BeltBlockEntity)(Object)this;}
    @Inject(method="write",at=@At("RETURN"))
    private void ccec$save(CompoundTag n,HolderLookup.Provider lookup,boolean client,CallbackInfo ci){
        if(ccec$segment!=null){var tag=new CompoundTag();ccec$segment.save(tag,lookup);n.put("CcecShelf",tag);}
    }
    @Inject(method="read",at=@At("RETURN"))
    private void ccec$read(CompoundTag n,HolderLookup.Provider lookup,boolean client,CallbackInfo ci){
        if(n.contains("CcecShelf")){ccec$install();ccec$segment.load(n.getCompound("CcecShelf"),lookup);}
        else ccec$segment=null;
    }
    @Inject(method="tick",at=@At("RETURN"))
    private void ccec$move(CallbackInfo ci){
        if(ccec$segment==null)return;
        var belt=ccec$belt();
        if(belt.isRemoved() || !(belt.getBlockState().getBlock() instanceof BeltBlock))return;
        if(ShelfSegment.vertical(belt)!=null)ccec$segment.tick(belt);
        else if(belt.getLevel().isClientSide)ShelfClient.track(belt);
    }
    @Inject(method="canInsertFrom",at=@At("HEAD"),cancellable=true)
    private void ccec$allows(Direction side,CallbackInfoReturnable<Boolean> ci){
        if(ccec$segment!=null && ShelfSegment.vertical(ccec$belt())!=null)ci.setReturnValue(ccec$segment.accepts(ccec$belt(),side));
    }
    @Inject(method="isOccupied",at=@At("HEAD"),cancellable=true)
    private void ccec$occupied(Direction side,CallbackInfoReturnable<Boolean> ci){
        if(ccec$segment!=null && ShelfSegment.vertical(ccec$belt())!=null)ci.setReturnValue(!ccec$segment.cargo.isEmpty() || !ccec$segment.accepts(ccec$belt(),side));
    }
    @Inject(method="tryInsertingFromSide",at=@At("HEAD"),cancellable=true)
    private void ccec$receive(TransportedItemStack stack,Direction side,boolean simulate,CallbackInfoReturnable<ItemStack> ci){
        if(ccec$segment!=null && ShelfSegment.vertical(ccec$belt())!=null)
            ci.setReturnValue(ccec$segment.accepts(ccec$belt(),side)?ccec$segment.insert(ccec$belt(),stack.stack,simulate):stack.stack);
    }
}
