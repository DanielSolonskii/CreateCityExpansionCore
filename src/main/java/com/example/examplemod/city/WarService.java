package com.example.examplemod.city;

import com.example.examplemod.city.WarView.*;
import com.example.examplemod.network.WarNetwork;
import com.example.examplemod.network.CampaignNetwork;
import net.minecraft.commands.arguments.UuidArgument;
import com.example.examplemod.network.WarSignal;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Commands only change political decisions. Occupation is sampled from the authoritative server every tick. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class WarService {
    private WarService() {}
    private static final Map<MinecraftServer,WarBook> books=new IdentityHashMap<>();
    private static final Map<UUID,Delivery> listeners=new HashMap<>();
    private static final String LAST_SEEN="CcecWarLastSeen";
    private static final class Delivery {
        long lastSeen, heartbeat, nextNoise;
        long activeAt;
        float yaw,pitch,steps;
        WarSignal previous;
        boolean civilian;
        String cue="";
        boolean greeting=true,warned;

        /** Vanilla's idle timestamp alone misses walking and looking. Ignore vehicle movement. */
        boolean idle(ServerPlayer player,long now) {
            if (activeAt==0 || player.getLastActionTime()>activeAt || Math.abs(yaw-player.getYRot())>3
                    || Math.abs(pitch-player.getXRot())>3 || !player.isPassenger() && Math.abs(steps-player.walkDist)>.75f) {
                activeAt=now;
                steps=player.walkDist;
                yaw=player.getYRot();
                pitch=player.getXRot();
                warned=false;
            }
            if (now-activeAt>75_000 && !warned && previous!=null && previous.phase()==Phase.ATTACK
                    && previous.target()!=null && previous.target().equals(
                        CityPlot.at(player.level().dimension().location(),player.blockPosition()))) {
                warned=true;
                player.displayClientMessage(Component.translatable("gui.createcityexpansioncore.war.hud.idle_warn"),true);
            }
            return now-activeAt>90_000;
        }
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        var channel=new Delivery();
        channel.lastSeen=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getLong(LAST_SEEN);
        listeners.put(player.getUUID(),channel);
        if(book(player.serverLevel().getServer()).joined(player.getUUID(),System.currentTimeMillis()))
            player.sendSystemMessage(Component.translatable("gui.createcityexpansioncore.war.server.request_end"));
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        var server=player.serverLevel().getServer();
        if(server.isRunning() && player.isAlive() && !player.isCreative() && !player.isSpectator()) {
            var wars=book(server);
            var pos=CityPlot.at(player.level().dimension().location(),player.blockPosition());
            wars.left(player.getUUID(),pos,player.blockPosition(),System.currentTimeMillis());
        }
        listeners.remove(player.getUUID());
        seen(player,System.currentTimeMillis());
    }
    private static void seen(ServerPlayer player,long now) {
        var personal=player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        personal.putLong(LAST_SEEN,now);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,personal);
    }

    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("war").then(Commands.literal("front").executes(context->{
            var player=context.getSource().getPlayerOrException();
            if (player instanceof FakePlayer) return 0;
            var channel=listeners.get(player.getUUID());
            if (channel==null || channel.previous==null) handle(player,null);
            else PacketDistributor.sendToPlayer(player,WarSignal.end("OPEN"));
            return 1;
        })).then(Commands.literal("report").then(Commands.argument("war",UuidArgument.uuid()).executes(context->{
            var player=context.getSource().getPlayerOrException();
            if(player instanceof FakePlayer) return 0;
            var war=UuidArgument.getUuid(context,"war");
            if(book(player.serverLevel().getServer()).campaign(war)==null) {
                player.sendSystemMessage(Component.translatable("gui.createcityexpansioncore.campaign.unavailable"));
                return 0;
            }
            PacketDistributor.sendToPlayer(player,new CampaignNetwork.OpenReport(war));
            return 1;
        }))).executes(context->{
            handle(context.getSource().getPlayerOrException(),null);
            return 1;
        }));
    }

    static WarBook book(MinecraftServer server) {
        var book=books.computeIfAbsent(server,s->CityManager.get(s.overworld()).stateLand().wars());
        if (book.needsLedger()) book.accounting(com.example.examplemod.economy.EconomyManager.get(server.overworld()).states());
        return book;
    }
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        books.remove(event.getServer());
        listeners.clear();
    }

    private static boolean eligible(ServerPlayer player) {
        return !(player instanceof FakePlayer) && !player.hasDisconnected() && (!player.isRemoved()
                || player.getRemovalReason()==net.minecraft.world.entity.Entity.RemovalReason.KILLED)
                && !player.isSpectator() && !player.isCreative();
    }

    static WarBook.Presence presence(MinecraftServer server,WarBook book) {
        var entries=new ArrayList<WarBook.Position>();
        for (var player:server.getPlayerList().getPlayers()) if (eligible(player)) {
            var pos=player.blockPosition();
            var channel=listeners.get(player.getUUID());
            entries.add(new WarBook.Position(player.getUUID(),CityPlot.at(player.level().dimension().location(),pos),
                    pos,player.serverLevel(),player.isAlive() && !KnockdownService.downed(player),
                    channel!=null && channel.idle(player,Util.getMillis())
                            || player.isFallFlying() || player.getAbilities().flying,player.isShiftKeyDown()));
        }
        return book.new Presence(entries);
    }

    public static boolean canLocate(CityManager manager,UUID viewer,UUID subject) {
        return manager.stateLand().wars().canLocate(viewer,subject);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server=event.getServer();
        if (server.overworld()==null) return;
        var book=book(server);
        long now=System.currentTimeMillis();
        if (!book.needsTick(now)) {
            for (var player:server.getPlayerList().getPlayers()) {
                var channel=listeners.get(player.getUUID());
                if (channel!=null && (channel.previous!=null || channel.civilian || !channel.cue.isEmpty())) end(player,channel);
            }
            return;
        }
        long before=book.updates();
        var online=presence(server,book);
        book.tick(online,now);
        book.scout(online,now);
        if (before!=book.updates()) announce(server,book,online,now);
        if (before!=book.updates() || server.getTickCount()%5==0) broadcast(server,book,online,now);
    }

    private static void end(ServerPlayer player,Delivery channel) {
        PacketDistributor.sendToPlayer(player,WarSignal.end(channel.cue));
        channel.previous=null;
        channel.civilian=false;
        channel.cue="";
    }

    private static void broadcast(MinecraftServer server,WarBook book,WarBook.Presence online,long now) {
        for (var player:server.getPlayerList().getPlayers()) {
            var id=player.getUUID();
            var channel=listeners.get(id);
            if (channel==null) continue;
            int[] delta=channel.greeting && book.isWartime(id)?book.changes(id,channel.lastSeen):null;
            var next=book.signal(id,online,now,delta,channel.cue);
            if(next==null && book.civilian(id)){
                if(!channel.civilian)PacketDistributor.sendToPlayer(player,WarSignal.end("CIVIL"));
                channel.civilian=true;
                channel.previous=null;
                channel.cue="";
                continue;
            }
            if (next==null) {
                if (channel.previous!=null || channel.civilian || !channel.cue.isEmpty()) end(player,channel);
                continue;
            }
            channel.civilian=false;
            if (delta!=null) {
                channel.greeting=false;
                player.sendSystemMessage(link(Component.translatable("gui.createcityexpansioncore.war.hud.arrival",
                        next.attacking()?next.defenders():next.attackers(),delta[0],delta[1]),true));
            }
            if (now>=channel.heartbeat || !next.equals(channel.previous)) {
                if (now>=channel.heartbeat) seen(player,now);
                PacketDistributor.sendToPlayer(player,next);
                channel.previous=next;
                // A steady sighting stays at age zero and otherwise compares equal
                // throughout a contested capture. Keep the display clock in sync.
                channel.heartbeat=now+(next.intel().empty()?5_000:1_000);
            }
            channel.cue="";
        }
    }
    private static Component link(net.minecraft.network.chat.MutableComponent text,boolean front) {
        if (front) text.append(Component.translatable("gui.createcityexpansioncore.war.hud.link")
                .withStyle(net.minecraft.ChatFormatting.GOLD));
        return text.withStyle(style->style.withClickEvent(new net.minecraft.network.chat.ClickEvent(
                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,front?"/war front":"/war")));
    }

    public static void handle(ServerPlayer player, WarNetwork.Request request) {
        handle(player,request,"");
    }

    public static void handle(ServerPlayer player, WarNetwork.Request request, String address) {
        if (player instanceof FakePlayer || player.getServer()==null) return;
        long second=Util.getMillis()/1000;
        var limit=player.getPersistentData();
        if (limit.getLong("WarWindow")!=second) {
            limit.putLong("WarWindow",second);
            limit.putInt("WarRequests",0);
        }
        int count=limit.getInt("WarRequests");
        if (count>=6) return;
        limit.putInt("WarRequests",count+1);
        var server=player.getServer();
        var book=book(server);
        var dim=player.level().dimension().location();
        var online=presence(server,book);
        long now=System.currentTimeMillis(), before=book.updates();
        String result="view";
        if (request!=null) {
            // Orders belong to the government. The atlas dimension selects the reply's geometry only.
            if (request.action()!=Action.VIEW)
                result=book.action(request.action(),player.getUUID(),dim,request.war(),request.revision(),
                    request.opponent(),online,now,request.total(),request.available());
            dim=request.dimension();
        }
        var city=request!=null && (request.action()==Action.VIEW || request.action().challenge())?request.war():null;
        var view=WarIntel.project(book.view(player.getUUID(),dim,online,now,result,city));
        if ("ok".equals(result) && request != null && request.action().challenge()) {
            CityGazette.get(server).manifesto(view,player.getUUID(),
                    com.example.examplemod.auth.PlayerNames.name(player),address);
        }
        PacketDistributor.sendToPlayer(player,new WarNetwork.State(request==null?0:request.token(),request==null,view));
        if (before!=book.updates()) announce(server,book,online,now);
    }

    /** Only the two countries receive field reports. Settlements are public political events. */
    static void announce(MinecraftServer server, WarBook book, WarBook.Presence online,long now) {
        var notices=book.dispatch(now);
        if (notices.isEmpty()) return;
        for (ServerPlayer player:server.getPlayerList().getPlayers()) {
            if (player instanceof FakePlayer) continue;
            var channel=listeners.get(player.getUUID());
            if (channel==null) continue;
            for (var b:notices) {
                UUID state=book.represented(player.getUUID(),b.war());
                var item=b.event();
                boolean participant=b.a().equals(state) || b.b().equals(state);
                boolean annex="ANNEX".equals(item.kind());
                if (WarEpilogue.decision(item.kind()) || annex) {
                    if(participant) channel.cue=""; // The ceremony owns the sound for both sides.
                    boolean peace="PEACE".equals(item.kind());
                    boolean reverse=!peace && b.b().equals(item.state());
                    String first=reverse?b.second():b.first(),second=reverse?b.first():b.second();
                    var tone=annex?WarEpilogue.Tone.BORDERS:
                            WarEpilogue.perspective(b.a(),b.b(),peace?null:item.state(),state);
                    int medals=annex?0:book.distinctions(b.war(),player.getUUID());
                    PacketDistributor.sendToPlayer(player,new CampaignNetwork.Bulletin(
                            b.war(),tone,first,second,b.transfers(),b.pending(),medals));
                    String key=annex?"borders":peace?"peace":"END_ABSENCE".equals(item.kind())?"absence":"victory";
                    var message=Component.translatable("gui.createcityexpansioncore.campaign.finale.news."+key,
                            first,second,b.transfers()).withStyle(net.minecraft.ChatFormatting.GOLD);
                    message.append(Component.translatable("gui.createcityexpansioncore.campaign.finale.read")
                            .withStyle(net.minecraft.ChatFormatting.GREEN,net.minecraft.ChatFormatting.UNDERLINE));
                    player.sendSystemMessage(message.withStyle(style->style.withClickEvent(new net.minecraft.network.chat.ClickEvent(
                            net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,"/war report "+b.war()))));
                    if(!annex) {
                        if(medals!=0) {
                            var names=Component.empty();
                            for(var medal:WarChronicle.Medal.values())if((medals&medal.bit)!=0) {
                                if(!names.getSiblings().isEmpty())names.append(" · ");
                                names.append(Component.translatable("gui.createcityexpansioncore.chronicle.medal."+medal.key()));
                            }
                            player.sendSystemMessage(Component.translatable("gui.createcityexpansioncore.chronicle.decorated",names)
                                    .withStyle(net.minecraft.ChatFormatting.GOLD));
                        }
                    }
                    continue;
                }
                if (!participant) continue;
                String other=b.a().equals(state)?b.second():b.first();
                if (Set.of("RESET","CONTEST","CLEAR","TARGET","PAUSE","RESUME").contains(item.kind())) {
                    if (now<channel.nextNoise) continue;
                    channel.nextNoise=now+15_000;
                }
                channel.cue=item.kind();
                String owner=item.state()==null?"":b.a().equals(item.state())?b.first():b.second();
                var target=item.plot()!=null?item.plot():b.target();
                var anchor=target!=null && target.equals(b.target())?WarIntel.marker(target,b.anchor()):null;
                var text=Component.translatable("gui.createcityexpansioncore.war.server."+item.kind().toLowerCase(Locale.ROOT),
                        other,target==null?0:target.centerX(),target==null?0:target.centerZ(),owner);
                if (item.kind().equals("PAUSE") && online.online(state)>0)
                    text=Component.translatable("gui.createcityexpansioncore.war.hud.do.waiting",other);
                if (anchor!=null) {
                    if (Set.of("TARGET","CONTEST","CLEAR").contains(item.kind())) {
                        text=Component.translatable("gui.createcityexpansioncore.war.log."+item.kind().toLowerCase(Locale.ROOT));
                        if (!owner.isEmpty() && !item.kind().equals("CLEAR")) text.append(" · "+owner);
                    }
                    text.append(" · ").append(WarSignal.world(target.dimension())).append(
                            " · X "+anchor.getX()+" Y "+anchor.getY()+" Z "+anchor.getZ());
                } else if (target!=null) {
                    text.append(" · ").append(WarSignal.world(target.dimension()));
                    if (item.plot()==null || Set.of("RALLY","PAUSE","RESUME").contains(item.kind()))
                        text.append(" · X "+target.centerX()+" Z "+target.centerZ());
                }
                player.sendSystemMessage(link(text,b.fighting() && !item.kind().startsWith("PEACE")));
            }
        }
    }
}
