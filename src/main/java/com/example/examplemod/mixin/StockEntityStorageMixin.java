package com.example.examplemod.mixin;

import com.example.examplemod.city.MilitaryStock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.concurrent.Executor;

@Mixin(EntityStorage.class)
abstract class StockEntityStorageMixin {
    // Use the server's own region worker, including queued saves. Never open a second region writer.
    @Inject(method="<init>",at=@At("RETURN"))
    private void ccec$storage(SimpleRegionStorage files,ServerLevel level,Executor executor,CallbackInfo ci) {
        MilitaryStock.register(level,files);
    }
}
