package com.example.examplemod.passenger;

import com.example.examplemod.client.PassengerRouteClient;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class PassengerRouteNetwork {
    public record Platform(UUID id, String name) {}
    public record View(UUID session, String trainName, String name, int dwell, List<Platform> stops,
                       List<Platform> choices, boolean active) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(id("train_route_view_v1"));
        static final StreamCodec<RegistryFriendlyByteBuf,View> CODEC = StreamCodec.of((buf,v)->{
            buf.writeUUID(v.session); buf.writeUtf(v.trainName,96); buf.writeUtf(v.name,64); buf.writeVarInt(v.dwell);
            writePlatforms(buf,v.stops); writePlatforms(buf,v.choices); buf.writeBoolean(v.active);
        },buf->new View(buf.readUUID(),buf.readUtf(96),buf.readUtf(64),buf.readVarInt(),
                readPlatforms(buf,PassengerTimetable.MAX_STOPS),readPlatforms(buf,PassengerData.MAX_PLATFORMS),buf.readBoolean()));
        public Type<View> type() { return TYPE; }
    }

    public record Submit(UUID session, UUID nonce, String name, int dwell, List<UUID> stops,
                         boolean start, boolean remove) implements CustomPacketPayload {
        static final Type<Submit> TYPE = new Type<>(id("train_route_submit_v1"));
        static final StreamCodec<RegistryFriendlyByteBuf,Submit> CODEC = StreamCodec.of((buf,v)->{
            buf.writeUUID(v.session); buf.writeUUID(v.nonce); buf.writeUtf(v.name,64); buf.writeVarInt(v.dwell);
            buf.writeCollection(v.stops,(b,stop)->b.writeUUID(stop));
            buf.writeBoolean(v.start); buf.writeBoolean(v.remove);
        },buf->{
            var session = buf.readUUID(); var nonce = buf.readUUID(); var name = buf.readUtf(64); int dwell = buf.readVarInt();
            int count = count(buf,PassengerTimetable.MAX_STOPS);
            var stops = new ArrayList<UUID>(count);
            for (int i=0;i<count;i++) stops.add(buf.readUUID());
            return new Submit(session,nonce,name,dwell,List.copyOf(stops),buf.readBoolean(),buf.readBoolean());
        });
        public Type<Submit> type() { return TYPE; }
    }

    public record Result(UUID session, UUID nonce, String status) implements CustomPacketPayload {
        static final Type<Result> TYPE = new Type<>(id("train_route_result_v1"));
        static final StreamCodec<RegistryFriendlyByteBuf,Result> CODEC = StreamCodec.of((buf,v)->{
            buf.writeUUID(v.session); buf.writeUUID(v.nonce); buf.writeUtf(v.status,40);
        },buf->new Result(buf.readUUID(),buf.readUUID(),buf.readUtf(40)));
        public Type<Result> type() { return TYPE; }
    }

    public record Options(UUID session,List<Platform> lines) implements CustomPacketPayload {
        static final Type<Options> TYPE=new Type<>(id("train_route_options"));
        static final StreamCodec<RegistryFriendlyByteBuf,Options> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.session); writePlatforms(b,p.lines);
        }, b->new Options(b.readUUID(),readPlatforms(b,PassengerData.MAX_LINES)));
        public Type<Options> type() { return TYPE; }
    }

    public record Join(UUID session,UUID nonce,UUID serviceGeneration) implements CustomPacketPayload {
        static final Type<Join> TYPE=new Type<>(id("train_route_join"));
        static final StreamCodec<RegistryFriendlyByteBuf,Join> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.session); b.writeUUID(p.nonce); b.writeUUID(p.serviceGeneration);
        }, b->new Join(b.readUUID(),b.readUUID(),b.readUUID()));
        public Type<Join> type() { return TYPE; }
    }

    private record Session(UUID id, TrainRouteDraft.Draft draft) {}
    private static final WeakHashMap<ServerPlayer,Session> sessions = new WeakHashMap<>();

    private static ResourceLocation id(String key) { return ResourceLocation.fromNamespaceAndPath("createcityexpansioncore",key); }
    private static int count(RegistryFriendlyByteBuf buf,int limit) {
        int size = buf.readVarInt();
        if (size < 0 || size > limit) throw new IllegalArgumentException("Invalid route size");
        return size;
    }
    private static void writePlatforms(RegistryFriendlyByteBuf buf,List<Platform> values) {
        buf.writeCollection(values,(b,p)->{ b.writeUUID(p.id); b.writeUtf(p.name,96); });
    }
    private static List<Platform> readPlatforms(RegistryFriendlyByteBuf buf,int limit) {
        int count = count(buf,limit);
        var result = new ArrayList<Platform>(count);
        for (int i=0;i<count;i++) result.add(new Platform(buf.readUUID(),buf.readUtf(96)));
        return List.copyOf(result);
    }
    static boolean supported(ServerPlayer actor) {
        return actor.connection.hasChannel(View.TYPE) && actor.connection.hasChannel(Submit.TYPE) && actor.connection.hasChannel(Result.TYPE);
    }
    static void invalidate(ServerPlayer actor) { sessions.remove(actor); }

    static void open(ServerPlayer actor, UUID trainId) {
        var draft = TrainRouteDraft.select(actor,trainId);
        var train = TrainRouteDraft.train(actor,trainId);
        var choices = TrainRouteDraft.platforms(actor,train).stream().map(p->new Platform(p.id(),p.name()))
                .sorted(Comparator.comparing(Platform::name,String.CASE_INSENSITIVE_ORDER).thenComparing(Platform::id)).toList();
        var names = new HashMap<UUID,String>();
        for (var option : choices) names.put(option.id(),option.name());
        var stops = draft.stops().stream().map(id->new Platform(id,names.getOrDefault(id,"?"))).toList();
        var session = new Session(UUID.randomUUID(),draft);
        sessions.put(actor,session);
        PacketDistributor.sendToPlayer(actor,new View(session.id(),train.name.getString(96),draft.name(),draft.dwell(),
                stops,choices,draft.line()!=null));
        if (draft.line()==null && actor.connection.hasChannel(Options.TYPE) && actor.connection.hasChannel(Join.TYPE)) {
            var routes = new java.util.LinkedHashMap<UUID,Platform>();
            for (var line : PassengerData.get(actor.getServer()).lines.values()) {
                if (line.generation==null || line.train==null || !line.owner.equals(actor.getUUID())
                        || line.stops.isEmpty() || !names.keySet().containsAll(line.stops)) continue;
                String label=line.name+" · "+names.get(line.stops.getFirst());
                routes.putIfAbsent(line.routeId,new Platform(line.generation,label.substring(0,Math.min(96,label.length()))));
            }
            PacketDistributor.sendToPlayer(actor,new Options(session.id(),List.copyOf(routes.values())));
        }
    }

    private static void submit(ServerPlayer actor, Submit packet) {
        var session = sessions.get(actor);
        String status = "stale";
        if (session != null && session.id().equals(packet.session())) {
            if (!actor.isAlive() || actor.isSpectator() || !actor.isHolding(stack->stack.getItem() instanceof RailwayBinder)) {
                invalidate(actor);
                status = "tablet_required";
            } else {
                try {
                    TrainRouteDraft.apply(actor,session.draft(),packet.name(),packet.dwell(),packet.stops(),packet.start(),packet.remove());
                    invalidate(actor);
                    status = "ok";
                } catch (IllegalArgumentException ex) {
                    status = ex.getMessage()!=null && ex.getMessage().matches("[a-z_]{1,40}") ? ex.getMessage() : "unavailable";
                }
            }
        }
        PacketDistributor.sendToPlayer(actor,new Result(packet.session(),packet.nonce(),status));
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("passenger-tablet-1").optional();
        registrar.playToClient(Options.TYPE,Options.CODEC,(p,ctx)->ctx.enqueueWork(()->PassengerRouteClient.options(ctx.connection(),p)));
        registrar.playToServer(Join.TYPE,Join.CODEC,(p,ctx)->ctx.enqueueWork(()->{
            if (!(ctx.player() instanceof ServerPlayer actor) || !supported(actor)) return;
            var session=sessions.get(actor);
            String status="stale";
            if (session!=null && session.id().equals(p.session()) && session.draft().equals(TrainRouteDraft.get(actor))) {
                try { PassengerService.joinRoute(actor,p.serviceGeneration()); status="ok"; }
                catch (IllegalArgumentException ex) { status=ex.getMessage(); }
            }
            PacketDistributor.sendToPlayer(actor,new Result(p.session(),p.nonce(),status));
        }));
        registrar.playToServer(Submit.TYPE,Submit.CODEC,(p,ctx)->ctx.enqueueWork(()->{
            if (ctx.player() instanceof ServerPlayer actor && supported(actor)) submit(actor,p);
        }));
        registrar.playToClient(View.TYPE,View.CODEC,(p,ctx)->ctx.enqueueWork(()->PassengerRouteClient.open(ctx.connection(),p)));
        registrar.playToClient(Result.TYPE,Result.CODEC,(p,ctx)->ctx.enqueueWork(()->PassengerRouteClient.reply(ctx.connection(),p)));
    }
    private PassengerRouteNetwork() {}
}
