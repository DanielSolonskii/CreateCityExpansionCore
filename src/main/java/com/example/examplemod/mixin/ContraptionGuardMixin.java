package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.example.examplemod.territory.ContraptionReturn;
import com.example.examplemod.territory.LandEditScope;
import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;
import java.util.Set;
import java.util.UUID;

@Mixin(Contraption.class)
public abstract class ContraptionGuardMixin implements CreateAction.Anchored, ContraptionReturn {
    @Shadow protected abstract BlockPos toLocalPos(BlockPos global);
    @Unique private BlockPos ccec$base;
    @Unique private UUID ccec$domain;

    @Override public BlockPos ccec$unclaimedBase() {
        return ccec$domain == null ? ccec$base : null;
    }

    @Override
    public void ccec$controller(Level level, BlockPos pos) {
        if (ccec$base != null) return;
        ccec$base = pos.immutable();
        ccec$domain = CreateAction.domain(level, ccec$base);
    }

    @Override
    public BlockPos ccec$origin(Level level) {
        // A wilderness machine must not gain rights when its old coordinates are bought.
        return ccec$domain != null && ccec$domain.equals(CreateAction.domain(level, ccec$base)) ? ccec$base : null;
    }

    @Inject(method = "searchMovedStructure", at = @At("HEAD"))
    private void ccec$originAtAssembly(Level level, BlockPos start, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        ccec$controller(level, start);
    }

    // Visiting a block may already stop a windmill or mount its inventory. The first
    // movementAllowed call checks the actual candidate, the second probes neighbours.
    @Inject(method = "moveBlock", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lcom/simibubi/create/content/contraptions/Contraption;movementAllowed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"))
    private void ccec$beforeCapture(Level level, Direction direction, Queue<BlockPos> queue, Set<BlockPos> visited,
                                    CallbackInfoReturnable<Boolean> cir, @Local BlockPos pos) throws AssemblyException {
        if (level instanceof ServerLevel server && (!LandGuard.sameDomain(level, ccec$base, pos)
                || !LandEditScope.permits(server, pos)))
            throw new AssemblyException(Component.literal("Штуковина пересекает границу привата."));
    }

    @Inject(method = "searchMovedStructure", at = @At("RETURN"))
    private void ccec$verifyAssembly(Level level, BlockPos start, Direction direction, CallbackInfoReturnable<Boolean> cir)
            throws AssemblyException {
        if (!(level instanceof ServerLevel server) || !cir.getReturnValueZ()) return;
        // Piston local coordinates include the initial extension. Invert that translation
        // before any blocks, glue, inventories or block entities have been transferred.
        BlockPos zero = start.subtract(toLocalPos(start));
        for (var block : ((Contraption) (Object) this).getBlocks().values()) {
            BlockPos pos = zero.offset(block.pos());
            if (!LandGuard.sameDomain(level, ccec$base, pos) || !LandEditScope.permits(server, pos))
                throw new AssemblyException(Component.literal("Штуковина пересекает границу привата."));
        }
    }

    // Other add-ons can call this method without first disassembling an entity.
    @Inject(method = "addBlocksToWorld", at = @At("HEAD"), cancellable = true)
    private void ccec$checkDirectPlacement(Level level, StructureTransform transform, CallbackInfo ci) {
        if (!(level instanceof ServerLevel) || CreateAction.active()) return;
        try (var ignored = CreateAction.machine(level, ccec$origin(level))) {
            if (!CreateAction.fits(level, (Contraption) (Object) this, transform)) ci.cancel();
        }
    }

    @Inject(method = "writeNBT", at = @At("RETURN"))
    private void ccec$saveSource(HolderLookup.Provider registries, boolean spawn, CallbackInfoReturnable<CompoundTag> cir) {
        if (!spawn && ccec$base != null) {
            cir.getReturnValue().putLong("CCECBase", ccec$base.asLong());
            if (ccec$domain != null) cir.getReturnValue().putUUID("CCECDomain", ccec$domain);
        }
    }

    @Inject(method = "readNBT", at = @At("RETURN"))
    private void ccec$restoreSource(Level level, CompoundTag tag, boolean spawn, CallbackInfo ci) {
        if (!spawn && tag.contains("CCECBase", 4)) {
            ccec$base = BlockPos.of(tag.getLong("CCECBase"));
            ccec$domain = tag.hasUUID("CCECDomain") ? tag.getUUID("CCECDomain") : null;
        }
    }
}
