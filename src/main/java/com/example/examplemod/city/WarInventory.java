package com.example.examplemod.city;

import com.example.examplemod.auth.PlayerNames;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Mark the original entity, never a global gamerule or a second saved copy of the inventory. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class WarInventory {
    private static final String RETAINED="CCECWarRetained";
    private WarInventory() {}

    public static boolean keep(ServerPlayer player,boolean original) {
        if (player instanceof FakePlayer || player.getServer()==null || player.isSpectator()) return original;
        boolean war=WarService.book(player.getServer()).isWartime(player.getUUID());
        if (war) player.getPersistentData().putBoolean(RETAINED,true);
        else player.getPersistentData().remove(RETAINED);
        return original || war;
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (!event.isWasDeath() || !(event.getOriginal() instanceof ServerPlayer old)
                || !(event.getEntity() instanceof ServerPlayer next) || !old.getPersistentData().getBoolean(RETAINED)) return;
        // A peace, disconnect or restart while the death screen is open cannot change the decision.
        next.getInventory().replaceWith(old.getInventory());
        old.getPersistentData().remove(RETAINED);
        next.getPersistentData().remove(RETAINED);
    }

    @SubscribeEvent public static void died(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer dead) || dead instanceof FakePlayer || dead.isCreative()
                || dead.getServer()==null || !dead.getPersistentData().getBoolean(RETAINED)) return;
        var source=event.getSource();
        var killer=source.getEntity() instanceof ServerPlayer hit && !(hit instanceof FakePlayer)
                && !hit.isCreative() && !hit.isSpectator() ? hit : null;
        WarService.book(dead.getServer()).casualty(dead.getUUID(),killer==null?null:killer.getUUID(),
                source.getDirectEntity()!=null && "createbigcannons".equals(
                net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(source.getDirectEntity().getType()).getNamespace()),
                System.currentTimeMillis(),killer==null?"":PlayerNames.name(killer));
    }
}
