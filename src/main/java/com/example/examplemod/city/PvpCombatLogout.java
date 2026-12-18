package com.example.examplemod.city;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = "createcityexpansioncore")
public final class PvpCombatLogout {
    private static final int DURATION = 10 * 20;
    private static final Map<ServerPlayer, Timer> timers = new HashMap<>();

    private static final class Timer {
        final ServerBossEvent bar = new ServerBossEvent(label(10), BossEvent.BossBarColor.RED,
                BossEvent.BossBarOverlay.PROGRESS);
        int start;

        Timer(ServerPlayer player) {
            bar.addPlayer(player);
        }

        int remaining(int now) {
            return DURATION - (now - start);
        }

        void update(int ticks) {
            bar.setProgress(ticks / (float) DURATION);
            bar.setName(label((ticks + 19) / 20));
        }

        static Component label(int seconds) {
            return Component.literal("PvP · " + seconds + " с · При выходе вы погибнете и потеряете вещи");
        }
    }

    private static boolean eligible(ServerPlayer player) {
        return !(player instanceof FakePlayer) && !player.isCreative() && !player.isSpectator();
    }

    @SubscribeEvent
    public static void damage(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0 || !(event.getEntity() instanceof ServerPlayer victim)
                || !(event.getSource().getEntity() instanceof ServerPlayer attacker)
                || attacker == victim || !eligible(attacker) || !eligible(victim)) return;
        var wars=WarService.book(attacker.serverLevel().getServer());
        if(wars.hit(attacker.getUUID(),victim.getUUID(),System.currentTimeMillis())) {
            clear(attacker);
            clear(victim);
            ((com.example.examplemod.mixin.WarSpawnAccess)attacker).ccec$endSpawnProtection(0);
            return;
        }
        if(!wars.isWartime(attacker.getUUID())) tag(attacker);
        if(!wars.isWartime(victim.getUUID())) tag(victim);
    }

    private static void tag(ServerPlayer player) {
        if (!player.isAlive() || player.hasDisconnected()) return;
        Timer timer = timers.computeIfAbsent(player, Timer::new);
        timer.start = player.serverLevel().getServer().getTickCount();
        timer.update(DURATION);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        int now = event.getServer().getTickCount();
        timers.entrySet().removeIf(entry -> {
            Timer timer = entry.getValue();
            int left = timer.remaining(now);
            if (left <= 0 || !entry.getKey().isAlive()) {
                timer.bar.removeAllPlayers();
                return true;
            }
            timer.update(left);
            return false;
        });
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    private static Timer clear(ServerPlayer player) {
        Timer timer = timers.remove(player);
        if (timer != null) timer.bar.removeAllPlayers();
        return timer;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Timer timer = clear(player);
        var server = player.serverLevel().getServer();
        if (timer == null || timer.remaining(server.getTickCount()) <= 0 || !server.isRunning()
                || !player.isAlive() || !eligible(player)) return;

        // A pre-war tag must never kill a participant during protected service.
        if (WarService.book(server).isWartime(player.getUUID())) return;
        player.closeContainer();
        player.getInventory().dropAll();
        player.kill();
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        timers.values().forEach(timer -> timer.bar.removeAllPlayers());
        timers.clear();
    }
}
