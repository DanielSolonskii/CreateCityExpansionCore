package com.example.examplemod.electrical.bridge.mixin;

import com.example.examplemod.electrical.bridge.WireReloadGuard;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNodeConnection;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets="com.george_vi.electroenergetics.simulation.infrastructure.WireLifetimeModule", remap=false)
abstract class EeWireLifetimeMixin {
    @Shadow @Final private ServerLevel level;

    // Ignore transient heating at reconnecting endpoints. Native cooling and current flow continue.
    @ModifyExpressionValue(method="finishSimulation", at=@At(value="INVOKE", target="Ljava/lang/Math;min(DD)D"))
    private double ccec$settleWire(double heat, @Local(index=7) InWorldNodeConnection connection) {
        return WireReloadGuard.settling(level, connection.node1().sourcePos())
                || WireReloadGuard.settling(level, connection.node2().sourcePos()) ? 0 : heat;
    }
}
