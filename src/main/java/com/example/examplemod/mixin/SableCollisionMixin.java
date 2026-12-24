package com.example.examplemod.mixin;

import com.example.examplemod.physics.SableGrid;
import com.example.examplemod.physics.SablePhysicsMonitor;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.ActiveSableCompanion;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision", remap = false)
abstract class SableCollisionMixin {
    // Limit this to the immediately consumed candidate list. Other queries can
    // be lazy. Sable itself still adds the tracked body and resolves all contacts.
    @WrapOperation(method = "collide", at = @At(value = "INVOKE", target =
            "Ldev/ryanhcode/sable/ActiveSableCompanion;getAllIntersecting(Lnet/minecraft/world/level/Level;Ldev/ryanhcode/sable/companion/math/BoundingBox3dc;)Ljava/lang/Iterable;"),
            require = 0)
    private static Iterable<SubLevel> ccec$nearby(ActiveSableCompanion helper, Level level,
            BoundingBox3dc box, Operation<Iterable<SubLevel>> original) {
        if (level instanceof ServerLevel server && server.getServer().isSameThread()
                && SablePhysicsMonitor.enabled()) {
            var container = SubLevelContainer.getContainer(server);
            if (container instanceof SableGrid.Holder holder) {
                return SablePhysicsMonitor.nearby(holder.ccec$grid(), container.getAllSubLevels(),
                        box, server.getServer().getTickCount(), helper, level, original);
            }
        }
        return original.call(helper, level, box);
    }
}
