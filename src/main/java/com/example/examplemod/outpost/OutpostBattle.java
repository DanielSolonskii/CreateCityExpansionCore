package com.example.examplemod.outpost;

import com.example.examplemod.auth.PlayerNames;
import net.minecraft.core.particles.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** One live encounter. The site owns no entity IDs, chunk tickets or native handles on disk. */
final class OutpostBattle implements AutoCloseable {
    final ServerLevel world;
    final OutpostSite site;
    final UUID city, country, commander;
    final boolean practice;
    final int tier;
    final OutpostModel model;
    final OutpostPhysics physics;
    final ServerBossEvent bar;
    final Vec3 base;
    final CommandantMotion knight;
    private final Set<UUID> ramHits = new HashSet<>();
    final List<ServerPlayer> attackers = new ArrayList<>(), defenders = new ArrayList<>();
    final Map<UUID,Integer> lastHit = new HashMap<>();
    private final Set<UUID> enrolled = new HashSet<>();
    private OutpostTarget target;
    private double x, z, y, angle;
    private int age, stage, empty, hold, vulnerable, cartUntil, shot;
    private int maxHp, hp, priority, aftershock;
    private Vec3 mark, strike, mine;
    private boolean charging;
    private String cue;
    private int cueUntil;

    OutpostBattle(ServerLevel world, OutpostSite site, UUID city, UUID country, int training, ServerPlayer leader) {
        this.world = world;
        this.site = site;
        this.city = city;
        this.country = country;
        commander = leader.getUUID();
        practice = training > 0;
        tier = practice ? training : site.level;
        maxHp = hp = OutpostRules.health(tier,1);
        base = Vec3.atBottomCenterOf(site.origin);
        knight = site.spider ? null : new CommandantMotion(base);
        y = site.spider ? 9 : 1;
        z = site.spider ? -3 : -6;
        bar = new ServerBossEvent(Component.literal(site.title()),BossEvent.BossBarColor.YELLOW,
                BossEvent.BossBarOverlay.PROGRESS);
        model = new OutpostModel(world,site.origin,site.spider,tier,active(1),active(2));
        physics = new OutpostPhysics(world,site.spider);
        try {
            add(leader,true);
            signal(help(),100);
        } catch (RuntimeException failure) {
            close();
            throw failure;
        }
    }

    private boolean active(int bit) { return practice ? tier >= (bit == 1 ? 2 : 4) : site.active(bit); }
    int side(ServerPlayer p) { return attackers.contains(p) ? 1 : defenders.contains(p) ? -1 : 0; }
    boolean valid(OutpostCampaign ctx) {
        return practice || ctx.politics != null && !site.own(city,country)
                && !com.example.examplemod.city.OutpostUsers.peaceful(ctx.cities,ctx.cities.getCity(city))
                && Objects.equals(country,ctx.state(city));
    }
    private boolean eligible(OutpostCampaign ctx, ServerPlayer p, boolean attack) {
        if (p.isRemoved() || !p.isAlive() || p.serverLevel() != world || p.isSpectator()
                || !site.contains(p.blockPosition())) return false;
        if (practice) return attack && (p.getUUID().equals(commander) || p.hasPermissions(2));
        if (!ctx.fighter(p)) return false;
        UUID id = ctx.member(p).getId(), state = ctx.state(id);
        if (!attack) return site.own(id,state);
        return country == null ? city.equals(id) && state == null : country.equals(state);
    }
    private void add(ServerPlayer p, boolean attack) {
        (attack ? attackers : defenders).add(p);
        if (attack && enrolled.add(p.getUUID()) && hp > 0 && attackers.size() > 1) {
            int newMax = OutpostRules.health(tier,attackers.size());
            if (newMax > maxHp) {
                hp = (int)Math.ceil((double)hp * newMax / maxHp);
                maxHp = newMax;
            }
        }
        bar.addPlayer(p);
    }
    String join(OutpostCampaign ctx,ServerPlayer p) {
        if (attackers.contains(p) || defenders.contains(p)) return help();
        boolean attack = eligible(ctx,p,true);
        if (!attack && !eligible(ctx,p,false)) return "Вы не участник одной из сторон.";
        if ((attack ? attackers : defenders).size() >= OutpostRules.PARTY) return "В отряде уже пять бойцов.";
        add(p,attack);
        return attack ? help() : "Вы в гарнизоне. Не дайте врагу удержать ядро. Живой защитник у ядра останавливает отсчёт.";
    }
    String help() {
        if (site.spider) return (tier == 5 ? "Сначала ПКМ по меди у ядра, затем " : "")
                + "ПКМ по меди у тросов, когда зажимы сойдутся. Бейте по бирюзовому приводу.";
        return (tier == 5 ? "Отразите второй выстрел. " : "")
                + "Наведите луч на золотой отражатель и отойдите после щелчка. Бейте по сердцу в нагруднике.";
    }
    boolean hit(ServerPlayer p,float amount) {
        if (hp <= 0 || vulnerable <= 0 || target == null || !attackers.contains(p)
                || !eligible(new OutpostCampaign(world),p,true) || !Float.isFinite(amount) || amount <= 0
                || age - lastHit.getOrDefault(p.getUUID(),-100) < 8) return false;
        lastHit.put(p.getUUID(),age);
        hp = Math.max(0,hp - Mth.clamp(Math.round(amount),1,16));
        sparks(target.position().add(0,1.3,0),ParticleTypes.CRIT,10);
        sound(SoundEvents.ANVIL_LAND,1.7f);
        if (hp == 0) {
            discardTarget();
            model.remove();
            sparks(base.add(x,y+1,z),ParticleTypes.EXPLOSION,12);
            bar.setColor(BossEvent.BossBarColor.GREEN);
            signal(practice ? "Страж повержен. Тренировка завершена." : "Страж повержен! Удерживайте центральный магнитный камень 60 секунд.",120);
        }
        return true;
    }
    String interact(ServerPlayer p,int control) {
        if (!attackers.contains(p) || !eligible(new OutpostCampaign(world),p,true)) return "Вступите в штурм через /outpost join.";
        if (hp <= 0) return "Удерживайте ядро!";
        if (!site.spider) return "Наведите красный луч на золото. После щелчка уходите за пределы метки.";
        if (vulnerable > 0) return "Привод уже открыт!";
        if (control >= 2) {
            cartUntil = age + 500;
            sound(SoundEvents.CHAIN_PLACE,.7f);
            return "Пустая вагонетка под крюком на 25 секунд. Теперь к тросам!";
        }
        if (stage < 76 || stage > 157) return "Подождите, пока паук схватится за оба троса.";
        if (tier == 5 && age > cartUntil) return "Страховка натянута. Подведите вагонетку с поста у ядра.";
        cartUntil = 0;
        physics.impulse((control == 0 ? -1 : 1));
        expose();
        return "Реверс! Паук сорвался на страховку.";
    }

    void tick(OutpostCampaign ctx) {
        age++;
        if (age >= OutpostRules.DEADLINE || !OutpostInstallation.loaded(world,site)
                || (age % 20 == 1 && !valid(ctx))) {
            ctx.finish(this,false);
            return;
        }
        attackers.removeIf(p -> drop(ctx,p,true));
        defenders.removeIf(p -> drop(ctx,p,false));
        if (attackers.isEmpty()) {
            hold = 0;
            if (++empty >= 200) ctx.finish(this,false);
            return;
        }
        empty = 0;
        if (hp == 0) {
            if (practice) {
                ctx.finish(this,false);
                return;
            }
            boolean occupied = attackers.stream().anyMatch(p -> nearCore(ctx,p,true));
            boolean blocked = defenders.stream().anyMatch(p -> nearCore(ctx,p,false));
            hold = OutpostRules.progress(hold,occupied,blocked);
            bar.setProgress((float)hold/OutpostRules.HOLD);
            if (age % 10 == 0) {
                bar.setName(Component.literal((blocked ? "Защитник у ядра" : occupied ? "Захват" : "Встаньте на ядро") + " • " + hold/20 + " / 60 с"));
                ring(Vec3.atCenterOf(site.core()).add(0,.7,0),3,ParticleTypes.HAPPY_VILLAGER);
            }
            if (hold == OutpostRules.HOLD) ctx.finish(this,true);
            return;
        }
        if (vulnerable > 0) {
            if (--vulnerable == 0) {
                discardTarget();
                stage = shot = 0;
                signal("Броня восстановлена",35);
            }
        } else {
            stage++;
            if (site.spider) crusher();
            else commandant();
        }
        if (site.spider) y = Mth.approach((float)y, vulnerable > 0 ? 4 : 9,.45f);
        angle = physics.step(vulnerable > 0,charging);
        if (site.spider) model.pose(base.x+x,base.y+y,base.z+z,angle,vulnerable>0,charging,age);
        else model.knight.animate(knight,angle,vulnerable>0,charging,age);
        if (vulnerable > 0 && (site.spider ? y <= 4.1 : angle > .7)) {
            if (target == null) {
                target = new OutpostTarget(this);
                target.setPos((site.spider ? base.add(x,y,z+1.4) : model.knight.reactor()).add(0,-1.4,0));
                if (!world.addFreshEntity(target)) {
                    target = null;
                    ctx.finish(this,false);
                    return;
                }
            }
            if (!site.spider) target.setPos(model.knight.reactor().add(0,-1.4,0));
            if (age % 4 == 0) sparks(target.position().add(0,1.35,0)
                    .add(site.spider ? new Vec3(0,0,1.2) : CommandantMotion.forward(knight.yaw).scale(.5)),
                    ParticleTypes.ELECTRIC_SPARK,8);
        }
        if (age % 5 == 0) {
            bar.setProgress((float)hp/maxHp);
            bar.setColor(target != null ? BossEvent.BossBarColor.GREEN : charging ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.YELLOW);
            String state = target != null ? "Открыт на " + (vulnerable+19)/20 + " с" : charging ? "Атака" : "Броня";
            bar.setName(Component.literal(site.title() + " • Ур. " + tier + " • " + hp + " / " + maxHp + " • " + state));
            if (age < cueUntil) for (var p : attackers) p.displayClientMessage(Component.literal("§e" + cue),true);
        }
    }

    private boolean nearCore(OutpostCampaign ctx, ServerPlayer p, boolean attack) {
        return p.distanceToSqr(Vec3.atCenterOf(site.core()).add(0,.5,0)) <= 9 && eligible(ctx,p,attack);
    }
    private boolean drop(OutpostCampaign ctx,ServerPlayer p,boolean attack) {
        if (age % 10 != 1 && p.isAlive() && !p.isRemoved() && p.serverLevel() == world
                && site.contains(p.blockPosition()) && !p.isSpectator()
                && !com.example.examplemod.city.KnockdownService.downed(p)) return false;
        if (eligible(ctx,p,attack)) return false;
        bar.removePlayer(p);
        return true;
    }
    private void expose() {
        vulnerable = site.spider ? 220 : 160;
        charging = false;
        mine = strike = null;
        aftershock = 0;
        if (!site.spider) {
            physics.impulse(1);
            knight.stop();
        }
        signal(site.spider ? "Паук сорвался! Бейте по приводу" : "Рикошет! Бейте по сердцу в нагруднике",70);
        sound(SoundEvents.IRON_GOLEM_HURT,.6f);
    }

    private ServerPlayer focus() { return attackers.get(priority % attackers.size()); }
    private void signal(String text,int ticks) {
        cue = text;
        cueUntil = age + ticks;
        for (var p : attackers) p.sendSystemMessage(Component.literal("§6" + text));
    }
    private void sound(SoundEvent event,float pitch) {
        world.playSound(null,site.origin,event,SoundSource.HOSTILE,2,pitch);
    }
    private void sparks(Vec3 v, SimpleParticleType particle,int n) {
        world.sendParticles(particle,v.x,v.y,v.z,n,.45,.45,.45,.06);
    }
    private void line(Vec3 start,Vec3 end,SimpleParticleType type) {
        int n = Math.min(42,(int)(start.distanceTo(end)*1.5)+1);
        for (int i=0;i<=n;i++) {
            Vec3 v = start.lerp(end,(double)i/n);
            world.sendParticles(type,v.x,v.y,v.z,1,0,0,0,0);
        }
    }
    private void ring(Vec3 center,double radius,SimpleParticleType type) {
        for (int j=0;j<20;j++) {
            double a = j*Math.PI/10;
            world.sendParticles(type,center.x+radius*Math.cos(a),center.y+.15,center.z+radius*Math.sin(a),1,0,0,0,0);
        }
    }
    private void blast(Vec3 center,double radius,float damage) {
        sparks(center,ParticleTypes.EXPLOSION,4);
        world.playSound(null,center.x,center.y,center.z,SoundEvents.GENERIC_EXPLODE.value(),SoundSource.HOSTILE,1,.75f);
        for (ServerPlayer p : attackers) {
            if (p.distanceToSqr(center) <= radius*radius) {
                p.hurt(world.damageSources().generic(),damage);
                push(p,p.position().subtract(center).normalize().scale(.65).add(0,.28,0));
            }
        }
    }
    private void push(ServerPlayer player,Vec3 force) {
        player.push(force.x,force.y,force.z);
        player.hurtMarked = true;
    }

    private void commandant() {
        // A mortar precedes the aimed shot. The cannon never tracks a player after the click.
        int delay = shot == 1 ? 0 : active(2) ? 96 : 50;
        int timer = stage - delay;
        knight.advance(focus().position().add(0,.4,0),stage,shot,active(2) && shot==0,timer,mark);
        x=knight.feet.x-base.x;
        z=knight.feet.z-base.z;
        if (active(1) && shot==0 && stage == 10) {
            mine = focus().position();
            signal("Миномёт! Уходите из круга",35);
        }
        if (mine != null) {
            if (stage % 4 == 0) ring(mine,3,ParticleTypes.FLAME);
            if (stage >= 47) {
                blast(mine,3,6+tier);
                mine = null;
            }
        }
        if (active(2) && shot == 0 && stage <= 96) {
            if (stage==50) {
                ramHits.clear();
                sound(SoundEvents.IRON_GOLEM_ATTACK,.58f);
                signal("Таран щитом! Уходите с огненной дорожки",40);
            }
            if (knight.winding && stage%2==0) {
                for (int side : new int[]{-1,1}) {
                    Vec3 offset=CommandantMotion.right(knight.yaw).scale(2.6*side).add(0,.12,0);
                    line(knight.feet.add(offset),knight.chargeEnd().add(offset),ParticleTypes.FLAME);
                }
            }
            if (knight.ramming) {
                Vec3 thrust=CommandantMotion.forward(knight.yaw);
                for (var p : attackers) {
                    Vec3 delta=p.position().subtract(knight.feet);
                    if (Math.abs(delta.y)<4 && Math.abs(delta.dot(thrust)-1.6)<2.1
                            && Math.abs(delta.dot(CommandantMotion.right(knight.yaw)))<2.8
                            && ramHits.add(p.getUUID())) {
                        p.hurt(world.damageSources().generic(),6+tier);
                        push(p,thrust.scale(.84).add(0,.35,0));
                    }
                }
            }
            if (stage==90) {
                sound(SoundEvents.IRON_GOLEM_STEP,.45f);
                ring(knight.feet,2.8,ParticleTypes.POOF);
            }
            return;
        }
        if (timer <= 0) return;
        ServerPlayer aim = focus();
        if (timer == 1) {
            charging = true;
            String advice = tier == 5 && shot == 0 ? "Первый снаряд пробивает защиту. Уходите от метки!"
                    : "Наведите луч на золотой отражатель!";
            signal(PlayerNames.name(aim) + " • " + advice,55);
            sound(SoundEvents.BEACON_ACTIVATE,.7f);
        }
        Vec3 muzzle = model.knight.muzzle();
        if (timer <= 60) mark = aim.position().add(0,.4,0);
        if (timer == 60) {
            sound(SoundEvents.IRON_TRAPDOOR_CLOSE,1.3f);
            signal("Прицел зафиксирован! В сторону!",20);
        }
        if (timer % 3 == 0) {
            line(muzzle,mark,ParticleTypes.FLAME);
            ring(mark,3,ParticleTypes.SMOKE);
        }
        if (timer < 82) return;
        charging = false;
        int plate = -1;
        if (Math.abs(mark.y-base.y-1.6) < 2.1) {
            for (int i=0;i<4;i++) if (OutpostRules.aligned(mark.x-base.x,mark.z-base.z,i)) plate=i;
        }
        blast(mark,3.3,7+tier);
        if (tier == 5 && shot == 0) {
            shot = 1;
            stage = 0;
            return;
        }
        priority++;
        if (plate >= 0) {
            line(Vec3.atCenterOf(site.post(plate)),model.knight.shield(),ParticleTypes.ELECTRIC_SPARK);
            expose();
        } else {
            stage = shot = 0;
            signal("Промах мимо плиты. Встаньте рядом с золотым блоком.",44);
        }
    }

    private void crusher() {
        double old = x;
        x = 6*Math.sin(stage*Math.PI/100);
        if (stage == 50 || stage == 150) physics.impulse(old > 0 ? 1 : -1);
        if (stage == 15 && active(1)) {
            signal("Магнит! Присядьте, чтобы удержаться",45);
            sound(SoundEvents.BEACON_ACTIVATE,1.4f);
        }
        if (active(1) && stage >= 24 && stage < 50 && stage % 4 == 0) {
            for (var p : attackers) if (!p.isShiftKeyDown())
                push(p,base.add(x,1,z).subtract(p.position()).normalize().scale(.27));
        }
        if (stage == 35) {
            strike = focus().position();
            charging = true;
            signal("Груз над площадкой! Выйдите из круга",36);
        }
        if (strike != null) {
            if (stage % 4 == 0) {
                ring(strike,3.6,ParticleTypes.CRIT);
                line(base.add(x+Math.sin(angle)*3, y-5.3,z),strike,ParticleTypes.ASH);
            }
            if (stage == 70 || stage == 98 && aftershock > 0) {
                charging = false;
                blast(strike,3.6,7+tier);
                if (active(2) && stage == 70) {
                    aftershock = 1;
                    signal("Двойное дно! Вторая порция через секунду",25);
                } else {
                    strike = null;
                    aftershock = 0;
                }
            }
        }
        if (stage == 76) {
            sound(SoundEvents.CHAIN_BREAK,.8f);
            signal(tier == 5 && age > cartUntil ? "Нужна вагонетка. Нажмите медный блок у ядра!" : "Зажимы сомкнулись! ПКМ по меди у тросов",70);
        }
        if (age % 6 == 0) {
            int pair = tier == 5 && age > cartUntil ? 2 : 0;
            if (pair == 2 || stage >= 76 && stage <= 157)
                for (int i=pair;i<pair+2;i++) sparks(Vec3.atCenterOf(site.post(i)).add(0,1.1,0),ParticleTypes.HAPPY_VILLAGER,5);
        }
        if (stage >= 200) {
            stage = 0;
            priority++;
        }
    }

    private void discardTarget() {
        if (target != null) target.discard();
        target = null;
    }
    @Override public void close() {
        try {
            bar.removeAllPlayers();
            discardTarget();
        } finally {
            try { model.remove(); } finally { physics.close(); }
        }
    }
}
