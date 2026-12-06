package com.example.examplemod.mixin;

import com.example.examplemod.quests.CreateQuestState;
import com.simibubi.create.content.kinetics.deployer.ManualApplicationRecipe;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ManualApplicationRecipe.class, remap = false)
public abstract class BrassCasingQuestMixin {
    @Inject(method = "manualApplicationRecipesApplyInWorld", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/simibubi/create/content/kinetics/deployer/ManualApplicationRecipe;awardAdvancements(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/block/state/BlockState;)V"),
            remap = false, require = 1, allow = 1)
    private static void ccec$creditCasing(PlayerInteractEvent.RightClickBlock event, CallbackInfo ci) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CreateQuestState.applied(player, event.getLevel().getBlockState(event.getPos()));
        }
    }
}
