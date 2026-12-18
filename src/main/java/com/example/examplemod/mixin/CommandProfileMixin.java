package com.example.examplemod.mixin;

import com.example.examplemod.auth.CommandNames;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.context.CommandContext;
import java.util.Collection;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameProfileArgument.class)
public abstract class CommandProfileMixin {
    // Resolve before the offline profile cache can create a different UUID for the nickname.
    @Inject(method = "getGameProfiles", at = @At("HEAD"), cancellable = true)
    private static void ccec$profile(CommandContext<CommandSourceStack> context, String argument,
                                     CallbackInfoReturnable<Collection<GameProfile>> result) {
        for (var node : context.getNodes()) {
            if (!node.getNode().getName().equals(argument)
                    || !(node.getNode() instanceof com.mojang.brigadier.tree.ArgumentCommandNode<?, ?> arg)
                    || !(arg.getType() instanceof GameProfileArgument)) continue;
            String input = node.getRange().get(context.getInput());
            var player = CommandNames.verified(context.getSource().getServer().getPlayerList(), input);
            if (player != null) result.setReturnValue(List.of(player.getGameProfile()));
            return;
        }
    }
}
