package com.example.examplemod.city;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.network.KnockdownNetwork.Input;
import com.example.examplemod.network.KnockdownNetwork.View;
import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.*;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import static com.example.examplemod.city.KnockdownRules.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class KnockdownService {
    private KnockdownService() {}
    private static final String BLEED_KEY = "CcecBleedTicks", READY = "CcecNextKnock";
    private static final ResourceLocation SLOW = ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","crawl");
    private static final Map<ServerPlayer,Wound> wounds = new IdentityHashMap<>();
    private static final Map<ServerPlayer,Hold> holds = new IdentityHashMap<>();
    private static final Map<ServerPlayer,Long> shields = new IdentityHashMap<>();

    private static final class Wound {
        int left;
        long lastCall = -200;
        final DamageSource source;
        final Set<ServerPlayer> viewers = Collections.newSetFromMap(new IdentityHashMap<>());
        Wound(int left, DamageSource source) { this.left = left; this.source = source; }
    }

    private record Hold(ServerPlayer target, Action action, long start, long last) {}
    public static boolean downed(ServerPlayer p) { return wounds.containsKey(p); }
    private static long now(ServerPlayer p) { return p.serverLevel().getGameTime(); }
    private static boolean eligible(ServerPlayer p) {
        return !p.isCreative() && !p.isSpectator() && !(p instanceof FakePlayer) && !p.hasDisconnected();
    }

    private static boolean allied(ServerPlayer a, ServerPlayer b) {
        var server = a.serverLevel().getServer();
        var cities = CityManager.get(server.overworld());
        var city = cities.getMemberCity(a.getUUID());
        if (city == null || !city.hasPrimaryMember(a.getUUID())) return false;
        if (city.hasPrimaryMember(b.getUUID())) return true;
        var wars = WarService.book(server);
        var side = wars.country(a.getUUID());
        return side != null && side.equals(wars.country(b.getUUID()));
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void death(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        shields.remove(p);
        holds.remove(p);
        if (downed(p)) {
            clear(p);
            return;
        }
        var source = event.getSource();
        boolean pvp = source.getEntity() instanceof ServerPlayer attacker && attacker != p && eligible(attacker);
        if (!eligible(p) || !canStart(pvp, source.is(DamageTypeTags.BYPASSES_INVULNERABILITY),
                p.getPersistentData().getLong(READY) - now(p))) return;
        // Vanilla already attempted to use a totem. Cancel before drops, telemetry and war casualty tracking.
        event.setCanceled(true);
        enter(p, new Wound(BLEED, source));
    }

    private static void enter(ServerPlayer p, Wound wound) {
        wounds.put(p,wound);
        p.getPersistentData().putInt(BLEED_KEY,wound.left);
        p.setHealth(1);
        p.stopRiding();
        p.stopSleeping();
        p.stopUsingItem();
        p.stopFallFlying();
        p.closeContainer();
        p.setSprinting(false);
        p.setForcedPose(Pose.SWIMMING);
        p.setPose(Pose.SWIMMING);
        // Vanilla crawling already multiplies movement by 0.3.
        var speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        speed.removeModifier(SLOW);
        speed.addTransientModifier(new AttributeModifier(SLOW,-0.5,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        publish(p,wound);
    }

    private static void clear(ServerPlayer p) {
        Wound w = wounds.remove(p);
        if (w == null) return;
        p.getPersistentData().remove(BLEED_KEY);
        p.getAttribute(Attributes.MOVEMENT_SPEED).removeModifier(SLOW);
        p.setForcedPose(null);
        holds.entrySet().removeIf(e -> e.getKey() == p || e.getValue().target == p);
        for (var viewer : w.viewers) hide(viewer,p);
    }

    private static void finish(ServerPlayer p, DamageSource source) {
        // Keep the wound through die() so the death event cannot start a second knock.
        p.setHealth(0);
        p.die(source);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void blockShot(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (!event.loadedFromDisk() && event.getEntity() instanceof net.minecraft.world.entity.projectile.Projectile shot
                && shot.getOwner() instanceof ServerPlayer player && downed(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void blockUse(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player && downed(player)) event.setCanceled(true);
    }

    @SubscribeEvent public static void attack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            shields.remove(p);
            if (downed(p)) event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void incoming(LivingIncomingDamageEvent event) {
        if (event.getSource().getEntity() instanceof ServerPlayer attacker) {
            if (downed(attacker) && event.getEntity() != attacker
                    && event.getSource().is(DamageTypeTags.IS_PROJECTILE)) {
                event.setCanceled(true);
                return;
            }
            shields.remove(attacker);
        }
        if (event.getEntity() instanceof ServerPlayer p && shields.getOrDefault(p,0L) > now(p)
                && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void damage(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getNewDamage() <= 0) return;
        holds.remove(p);
        var w = wounds.get(p);
        if (w == null || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        w.left = wounded(w.left,event.getNewDamage());
        event.setNewDamage(0);
    }

    @SubscribeEvent public static void heal(LivingHealEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && downed(p)) event.setCanceled(true);
    }
    @SubscribeEvent public static void travel(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && downed(p)) event.setCanceled(true);
    }
    @SubscribeEvent public static void use(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof ServerPlayer p && downed(p)) event.setCanceled(true);
    }

    public static void handle(ServerPlayer actor, Input input) {
        if (input.action() == Action.STOP) { holds.remove(actor); return; }
        if (!eligible(actor) || !actor.isAlive()) return;
        long time = now(actor);
        if (input.action() == Action.HELP) {
            var w = wounds.get(actor);
            if (w != null && time - w.lastCall >= 100) {
                w.lastCall = time;
                publish(actor,w);
                for (var v : w.viewers) if (v != actor && allied(v,actor))
                    v.displayClientMessage(Component.literal("§c✚ §f" + PlayerNames.name(actor) + " зовёт на помощь"),true);
            }
            return;
        }
        if (!(actor.level().getEntity(input.target()) instanceof ServerPlayer target)) return;
        Hold old = holds.get(actor);
        if (old != null && old.target == target && old.action == input.action()) {
            holds.put(actor,new Hold(target,old.action,old.start,time));
        } else if (allowed(actor,target,input.action())) {
            holds.put(actor,new Hold(target,input.action(),time,time));
        }
    }

    private static boolean allowed(ServerPlayer a, ServerPlayer b, Action action) {
        if (!downed(b) || !a.isAlive() || !b.isAlive() || !eligible(a) || !eligible(b)
                || a.level() != b.level() || (a != b && downed(a))) return false;
        if (a == b) return action == Action.GIVE_UP;
        if (action == Action.FINISH && !a.canHarmPlayer(b)) return false;
        return valid(action,false,allied(a,b),a.distanceToSqr(b),a.hasLineOfSight(b));
    }

    private static void advance(ServerPlayer actor, Hold hold) {
        var target = hold.target;
        long time = now(actor);
        if (time - hold.last > 6 || !allowed(actor,target,hold.action)) {
            holds.remove(actor);
            return;
        }
        if (time - hold.start < hold.action.duration) return;
        switch (hold.action) {
            case REVIVE -> {
                clear(target);
                target.setHealth(Math.min(6,target.getMaxHealth()));
                target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,200));
                target.getPersistentData().putLong(READY,time + COOLDOWN);
                shields.put(target,time + SHIELD);
            }
            case FINISH -> finish(target,actor.damageSources().playerAttack(actor));
            case GIVE_UP -> finish(target,wounds.get(target).source);
            default -> holds.remove(actor);
        }
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        shields.entrySet().removeIf(e -> now(e.getKey()) >= e.getValue());
        if (wounds.isEmpty()) return;
        for (var p : List.copyOf(wounds.keySet())) {
            var w = wounds.get(p);
            if (!p.isAlive() || p.isCreative() || p.isSpectator()) { clear(p); continue; }
            if (--w.left <= 0) { finish(p,w.source); continue; }
            p.getPersistentData().putInt(BLEED_KEY,w.left);
            p.setSprinting(false);
            if (p.isPassenger()) p.stopRiding();
            if (p.containerMenu != p.inventoryMenu) p.closeContainer();
            if (now(p) % 3 == 0) publish(p,w);
        }
        for (var actor : List.copyOf(holds.keySet())) {
            var hold = holds.get(actor);
            if (hold != null) advance(actor,hold);
        }
    }

    private static void hide(ServerPlayer viewer, ServerPlayer p) {
        if (!viewer.hasDisconnected()) PacketDistributor.sendToPlayer(viewer,new View(p.getId(),0,false,Action.STOP,0,false));
    }

    private static void publish(ServerPlayer p, Wound w) {
        Set<ServerPlayer> previous = new HashSet<>(w.viewers);
        w.viewers.clear();
        long time = now(p);
        for (var v : p.serverLevel().players()) {
            if (!eligible(v) || v.distanceToSqr(p) > RANGE * RANGE) continue;
            boolean friendly = v == p || allied(v,p);
            if (!friendly && (v.distanceToSqr(p) > 9 || !v.hasLineOfSight(p) || !v.canHarmPlayer(p))) continue;
            w.viewers.add(v);
            previous.remove(v);
            var h = holds.get(v);
            if (v == p && h == null) h = holds.values().stream()
                    .filter(x -> x.target == p && x.action == Action.REVIVE)
                    .min(Comparator.comparingLong(Hold::start)).orElse(null);
            boolean active = h != null && h.target == p;
            PacketDistributor.sendToPlayer(v,new View(p.getId(),friendly ? w.left : 1,friendly,
                    active ? h.action : Action.STOP,active ? (int)(time - h.start) : 0,
                    friendly && time - w.lastCall < 60));
        }
        for (var v : previous) hide(v,p);
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            int left = p.getPersistentData().getInt(BLEED_KEY);
            if (left > 0 && eligible(p)) enter(p,new Wound(left,p.damageSources().generic()));
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        holds.remove(p);
        shields.remove(p);
        for (var w : wounds.values()) w.viewers.remove(p);
        var w = wounds.get(p);
        if (w == null) return;
        if (p.serverLevel().getServer().isRunning() && p.isAlive()) finish(p,w.source);
        else {
            clear(p);
            p.getPersistentData().putInt(BLEED_KEY,w.left);
        }
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        wounds.clear();
        holds.clear();
        shields.clear();
    }
}
