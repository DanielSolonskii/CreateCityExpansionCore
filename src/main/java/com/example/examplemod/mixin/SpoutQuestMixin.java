package com.example.examplemod.mixin;

import com.example.examplemod.quests.CreateQuestState;
import com.simibubi.create.content.fluids.spout.FillingBySpout;
import com.simibubi.create.content.fluids.spout.SpoutBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = SpoutBlockEntity.class, remap = false)
public abstract class SpoutQuestMixin {
    @Redirect(method = "whenItemHeld", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/simibubi/create/content/fluids/spout/FillingBySpout;fillItem(Lnet/minecraft/world/level/Level;ILnet/minecraft/world/item/ItemStack;Lnet/neoforged/neoforge/fluids/FluidStack;)Lnet/minecraft/world/item/ItemStack;"),
            remap = false, require = 1, allow = 1)
    private ItemStack ccec$creditFirstFilling(Level level, int amount, ItemStack input, FluidStack fluid) {
        FluidStack before = fluid.copy();
        var ingredient = input.getItem();
        ItemStack result = FillingBySpout.fillItem(level, amount, input, fluid);
        if (level instanceof ServerLevel server) {
            CreateQuestState.filled((SpoutBlockEntity) (Object) this, server, before, amount, result);
            var spout = (SpoutBlockEntity)(Object)this;
            if (!spout.isVirtual() && !result.is(ingredient))
                com.example.examplemod.city.ReputationProduction.crafted(server,spout.getBlockPos(),null,result);
        }
        return result;
    }
}
