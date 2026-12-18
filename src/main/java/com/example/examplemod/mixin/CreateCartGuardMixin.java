package com.example.examplemod.mixin;

import com.example.examplemod.territory.CreateAction;
import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.OrientedContraptionEntity;
import com.simibubi.create.content.contraptions.mounted.MinecartContraptionItem;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecartContraptionItem.class)
public abstract class CreateCartGuardMixin {
    // A cart item can change hands. Its old assembly site cannot grant the new owner build rights.
    @ModifyExpressionValue(method = "create", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/contraptions/Contraption;writeNBT(Lnet/minecraft/core/HolderLookup$Provider;Z)Lnet/minecraft/nbt/CompoundTag;"))
    private static CompoundTag ccec$stripSource(CompoundTag data) {
        data.remove("CCECBase");
        data.remove("CCECDomain");
        return data;
    }

    @WrapMethod(method = "useOn")
    private InteractionResult ccec$placeCart(UseOnContext ctx, Operation<InteractionResult> original) {
        if (!(ctx.getLevel() instanceof ServerLevel level)) return original.call(ctx);
        if (!(ctx.getPlayer() instanceof ServerPlayer player)
                || !LandGuard.canEdit(level, player, ctx.getClickedPos())) return InteractionResult.FAIL;
        try (var ignored = CreateAction.operator(level, player.getUUID())) {
            return original.call(ctx);
        }
    }

    @WrapOperation(method = "addContraptionToMinecart", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/contraptions/Contraption;fromNBT(Lnet/minecraft/world/level/Level;Lnet/minecraft/nbt/CompoundTag;Z)Lcom/simibubi/create/content/contraptions/Contraption;"))
    private static Contraption ccec$rebindCart(Level world, CompoundTag data, boolean spawn, Operation<Contraption> original,
                                               Level level, ItemStack stack, AbstractMinecart cart, Direction facing) {
        var body = original.call(world, ccec$stripSource(data.copy()), spawn);
        if (CreateAction.operatorId() != null && CreateAction.permits(level, cart.blockPosition())
                && body instanceof CreateAction.Anchored anchored) anchored.ccec$controller(level, cart.blockPosition());
        return body;
    }

    @Inject(method = "wrenchCanBeUsedToPickUpMinecartContraptions", at = @At("HEAD"), cancellable = true)
    private static void ccec$protectPickup(PlayerInteractEvent.EntityInteract event, CallbackInfo ci) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getItemStack().getItem() instanceof WrenchItem)
                || !(event.getTarget().getRootVehicle() instanceof AbstractMinecart cart)) return;
        for (var passenger : cart.getPassengers()) {
            if (!(passenger instanceof OrientedContraptionEntity entity)) continue;
            var source = CreateAction.origin(player.level(), entity.getContraption());
            if (!LandGuard.canEdit(player.serverLevel(), player, cart.blockPosition())
                    || source != null && !LandGuard.canEdit(player.serverLevel(), player, source)) {
                event.setCancellationResult(InteractionResult.FAIL);
                event.setCanceled(true);
                ci.cancel();
                return;
            }
        }
    }
}
