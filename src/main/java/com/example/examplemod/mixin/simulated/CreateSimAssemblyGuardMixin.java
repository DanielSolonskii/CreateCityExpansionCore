package com.example.examplemod.mixin.simulated;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.territory.CreateAction;
import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.AssemblyException;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import dev.simulated_team.simulated.util.assembly.SimAssemblyContraption;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SimAssemblyHelper.class)
public abstract class CreateSimAssemblyGuardMixin {
    @Inject(method = "assembleFromSingleBlock", at = {
            @At(value = "INVOKE", target = "Ldev/simulated_team/simulated/util/SimAssemblyHelper;disassembleAndAddCreateContraptions(Lnet/minecraft/world/level/Level;Ldev/ryanhcode/sable/companion/math/BoundingBox3ic;Ljava/util/Collection;ZLjava/util/List;)V"),
            @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/api/SubLevelAssemblyHelper;assembleBlocks(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Ljava/lang/Iterable;Ldev/ryanhcode/sable/companion/math/BoundingBox3ic;)Ldev/ryanhcode/sable/sublevel/ServerSubLevel;")
    })
    private static void ccec$checkSource(Level level, BlockPos source, BlockPos start, boolean includeStart, boolean glue,
                                          CallbackInfoReturnable<?> cir, @Local SimAssemblyContraption body)
            throws AssemblyException {
        for (var pos : body.getBlocks()) {
            if (!LandGuard.sameDomain(level, source, pos) || !CreateAction.permits(level, pos))
                throw new AssemblyException(Component.literal("Конструкция пересекает границу привата."));
        }
    }

    // Includes nested contraptions. Stop before moving entities, inventories or plot blocks.
    @Inject(method = "disassembleSubLevel", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/sublevel/SubLevel;getLevel()Lnet/minecraft/world/level/Level;"), cancellable = true)
    private static void ccec$checkLanding(Level level, SubLevel body, BlockPos source, BlockPos goal,
                                          Rotation rotation, boolean sound, CallbackInfo ci,
                                          @Local SubLevelAssemblyHelper.AssemblyTransform transform,
                                          @Local ObjectArrayList<BlockPos> blocks) {
        for (var pos : blocks) {
            var target = transform.apply(pos);
            if (CreateAction.active() ? !CreateAction.permits(level, target) : LandGuard.protectedAt(level, target)) {
                ci.cancel();
                var requester = CreateAction.operatorId();
                if (requester != null && level instanceof ServerLevel server) {
                    var player = server.getServer().getPlayerList().getPlayer(requester);
                    if (player != null) {
                        String land = CityManager.landAt(server, target).label();
                        player.sendSystemMessage(Component.literal("Разборка отменена. Нельзя поставить блок в точке "
                                + target.toShortString() + (land.isBlank() ? "" : " («" + land + "»)")
                                + ". Переместите конструкцию или проверьте права на строительство."));
                    }
                }
                return;
            }
        }
    }
}
