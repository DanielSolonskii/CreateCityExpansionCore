package com.example.examplemod.mixin;

import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.auth.PlayerNames;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "com.b1n_ry.yigd.block.entity.GraveBlockEntity", remap = false)
abstract class GraveNameMixin {
    @Shadow private UUID graveId;
    @Shadow private ResolvableProfile graveSkull;

    // YIGD rebuilds the default inscription from the login profile on load. Only
    // replace that literal in the client update, leaving the saved owner and skull intact.
    @ModifyArg(method = "getUpdateTag", index = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/chat/Component$Serializer;toJson(Lnet/minecraft/network/chat/Component;Lnet/minecraft/core/HolderLookup$Provider;)Ljava/lang/String;"))
    private Component ccec$inscription(Component text) {
        if (graveId == null || graveSkull == null || !(((BlockEntity) (Object) this).getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return text;
        UUID id = graveSkull.id().orElse(null);
        String name = graveSkull.name().orElse(null);
        if (id == null || name == null || !PlayerDisplayNames.placeholder(id, name)
                || !text.equals(Component.literal(name))) return text;
        return Component.literal(PlayerNames.name(level.getServer(), id));
    }
}
