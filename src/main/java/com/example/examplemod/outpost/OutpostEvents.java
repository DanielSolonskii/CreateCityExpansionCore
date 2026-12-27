package com.example.examplemod.outpost;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.level.*;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.List;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class OutpostEvents {
    @SubscribeEvent public static void start(ServerStartedEvent event) {
        var world = event.getServer().overworld();
        var data = OutpostData.get(world);
        if (!data.sites.isEmpty()) data.reserve(world);
    }

    @SubscribeEvent public static void stop(ServerStoppingEvent event) {
        var data = OutpostData.get(event.getServer().overworld());
        data.battles.values().forEach(OutpostBattle::close);
        data.battles.clear();
        for (var site : List.copyOf(data.residents.keySet())) OutpostDirector.clear(data,site);
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var data = OutpostData.get(player.serverLevel());
        if (data.sites.isEmpty()) return;
        var ctx = new OutpostCampaign(player.serverLevel());
        var city = ctx.member(player);
        if (ctx.politics == null || city == null) return;
        var nation = ctx.state(city.getId());
        for (var site : data.sites.values()) {
            ctx.reconcile(site);
            if (site.challenger == null) continue;
            if (site.own(city.getId(),nation) || city.getId().equals(site.challenger)
                    || nation != null && nation.equals(site.challengerState))
                OutpostViews.send(player,"Штурм «" + site.variant() + "» у " + site.core().toShortString()
                        + " • " + OutpostViews.time(site.opens) + " — " + OutpostViews.time(site.closes));
        }
    }

    // Never enable PvP where another server rule has disabled it. During a siege
    // isolate enrolled participants from friendly fire and unregistered helpers.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void duel(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)
                || !(event.getSource().getEntity() instanceof ServerPlayer source) || source == victim) return;
        var world = victim.serverLevel();
        if (world != source.serverLevel() || world.dimension() != Level.OVERWORLD) return;
        var data = OutpostData.get(world);
        if (data.battles.isEmpty()) return;
        var fight = data.battles.get(data.at(victim.blockPosition()));
        if (fight == null) return;
        int from = fight.side(source), to = fight.side(victim);
        if ((from != 0 || to != 0) && (fight.practice || from * to != -1 || !fight.site.contains(source.blockPosition())))
            event.setCanceled(true);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var world = event.getServer().overworld();
        var data = OutpostData.get(world);
        if (data.sites.isEmpty()) return;
        boolean refresh = event.getServer().getTickCount() % 40 == 0;
        if (!refresh && data.battles.isEmpty()) return;
        var ctx = new OutpostCampaign(world);
        if (refresh) for (var site : data.sites.values()) {
            ctx.reconcile(site);
            try {
                OutpostDirector.refresh(ctx,site);
            } catch (RuntimeException failure) {
                OutpostDirector.clear(data,site);
                com.mojang.logging.LogUtils.getLogger().error("Could not display outpost at {}",site.origin,failure);
            }
        }
        for (var fight : List.copyOf(data.battles.values())) {
            try {
                fight.tick(ctx);
            } catch (RuntimeException failure) {
                com.mojang.logging.LogUtils.getLogger().error("Stopping damaged outpost encounter at {}",fight.site.origin,failure);
                data.battles.remove(fight.site);
                fight.close();
            }
        }
    }

    private static OutpostSite site(Object access,BlockPos pos) {
        if (!(access instanceof ServerLevel world) || world.dimension() != Level.OVERWORLD
                || !world.getServer().isSameThread()) return null;
        return OutpostData.get(world).at(pos);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        var pos = event.getPos();
        var site = site(p.serverLevel(), pos);
        if (site == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getHand() != InteractionHand.MAIN_HAND || p.isSpectator() || !p.isAlive()
                || !p.canInteractWithBlock(pos,1) || !site.contains(p.blockPosition())) return;
        if (site.core().equals(pos)) {
            OutpostCommands.use(p,"info",0);
            return;
        }
        int index = site.postIndex(pos);
        if (index >= 0) {
            var fight = OutpostData.get(p.serverLevel()).battles.get(site);
            if (fight == null) OutpostCommands.use(p,"help",0);
            else OutpostViews.send(p,fight.interact(p,index));
        }
    }

    @SubscribeEvent public static void breaking(BlockEvent.BreakEvent event) {
        if (site(event.getLevel(),event.getPos()) != null) event.setCanceled(true);
    }
    @SubscribeEvent public static void place(BlockEvent.EntityPlaceEvent event) {
        if (site(event.getLevel(),event.getPos()) != null || event instanceof BlockEvent.EntityMultiPlaceEvent multi
                && multi.getReplacedBlockSnapshots().stream().anyMatch(s -> site(event.getLevel(),s.getPos()) != null))
            event.setCanceled(true);
    }
    @SubscribeEvent public static void destroy(LivingDestroyBlockEvent event) {
        if (site(event.getEntity().level(),event.getPos()) != null) event.setCanceled(true);
    }
    @SubscribeEvent public static void blast(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel world && world.dimension() == Level.OVERWORLD) {
            var data = OutpostData.get(world);
            if (!data.sites.isEmpty()) event.getAffectedBlocks().removeIf(pos -> data.at(pos) != null);
        }
    }
    @SubscribeEvent public static void piston(PistonEvent.Pre event) {
        if (site(event.getLevel(),event.getPos()) != null || site(event.getLevel(),event.getFaceOffsetPos()) != null)
            event.setCanceled(true);
    }
    @SubscribeEvent public static void fluid(BlockEvent.FluidPlaceBlockEvent event) {
        if (site(event.getLevel(),event.getPos()) != null) {
            event.setNewState(event.getOriginalState());
            event.setCanceled(true);
        }
    }
}
