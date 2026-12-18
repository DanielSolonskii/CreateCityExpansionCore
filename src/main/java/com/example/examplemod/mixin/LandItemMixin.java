package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

/** Direct edits from items outside the regular transactional ItemStack.useOn path. */
@Mixin(ItemStack.class)
abstract class LandItemMixin {
    @WrapMethod(method = "use")
    private InteractionResultHolder<ItemStack> ccec$itemUse(Level level, Player user, InteractionHand hand,
                                                             Operation<InteractionResultHolder<ItemStack>> original) {
        if (!(user instanceof ServerPlayer player)) return original.call(level, user, hand);
        try (var ignored = LandEditScope.tool(player)) {
            return original.call(level, user, hand);
        }
    }

    @WrapMethod(method = "onItemUseFirst")
    private InteractionResult ccec$toolUse(UseOnContext context, Operation<InteractionResult> original) {
        if (!(context.getPlayer() instanceof ServerPlayer player)) return original.call(context);
        try (var ignored = LandEditScope.tool(player)) {
            return original.call(context);
        }
    }
}
