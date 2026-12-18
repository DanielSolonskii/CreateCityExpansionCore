package com.example.examplemod.electrical.bridge.mixin;

import com.drmangotea.tfmg.content.electricity.connection.cables.CableConnection;
import com.drmangotea.tfmg.content.electricity.connection.cables.CableConnectorBlockEntity;
import com.example.examplemod.electrical.bridge.TfmgTerminal;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = CableConnectorBlockEntity.class, remap = false)
abstract class TfmgCableSaveMixin {
    @Redirect(method = "read", at = @At(value = "INVOKE",
            target = "Lcom/drmangotea/tfmg/content/electricity/connection/cables/CableConnection;loadConnection(Lnet/minecraft/nbt/CompoundTag;)Lcom/drmangotea/tfmg/content/electricity/connection/cables/CableConnection;"))
    private CableConnection ccec$readCable(CompoundTag saved) {
        return TfmgTerminal.readCable(saved, ((CableConnectorBlockEntity) (Object) this).getBlockPos());
    }
}
