package com.example.examplemod.journey;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.cargo.center.CargoShipmentRegistry;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.projects.Project;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;
import static com.example.examplemod.journey.JourneyModel.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class JourneyServer {
    private static final Map<ServerPlayer,Long> nextLookup = new WeakHashMap<>();
    public static boolean visible(Marker m,Progress p){return m.enabled&&(!m.newcomers||!p.graduated)&&(m.afterQuest.isEmpty()||p.completed.contains(m.afterQuest));}
    private static boolean visible(JourneyData data, Marker marker, Progress progress) {
        return marker != null && visible(marker, progress) && JourneyRouteAuthoring.accessible(data, progress, marker.id);
    }
    public static Point location(ServerPlayer p){var b=p.blockPosition();return new Point(p.level().dimension().location().toString(),b.getX(),b.getY(),b.getZ());}
    public static boolean near(Marker m,ServerPlayer p){return m.point.distance(p.level().dimension().location().toString(),p.getX(),p.getY(),p.getZ())<=m.radius;}
    public static void request(ServerPlayer player,JourneyRequestPayload request){
        if(player instanceof FakePlayer)return;
        if (JourneyPlaytestNetwork.active(player) && request.action() != JourneyRequestPayload.Action.STATE) return;
        var budget=player.getPersistentData();long window=net.minecraft.Util.getMillis()/1000;
        if(budget.getLong("CCECJourneyWindow")!=window){budget.putLong("CCECJourneyWindow",window);budget.putInt("CCECJourneyRequests",0);}
        int count=budget.getInt("CCECJourneyRequests");if(count>=6)return;budget.putInt("CCECJourneyRequests",count+1);
        if (request.action() == JourneyRequestPayload.Action.STATE && request.id().startsWith("n/")) {
            var query = NavigationLookup.parse(request.id());
            if (query == null || window < nextLookup.getOrDefault(player, 0L)) return;
            nextLookup.put(player, window + 2);
            PacketDistributor.sendToPlayer(player, new JourneyStatePayload(JourneyObjectLookup.read(player, query)));
            return;
        }
        if (request.action() == JourneyRequestPayload.Action.STATE || request.action() == JourneyRequestPayload.Action.JOURNAL) {
            send(player, request.action() == JourneyRequestPayload.Action.JOURNAL, "");
            return;
        }
        var d=JourneyData.get(player.getServer());var p=d.player(player.getUUID());
        try{switch(request.action()){
            case STATE,JOURNAL -> {}
            case TRACK_QUEST -> {var q=d.quest(request.id());if(!JourneyRouteAuthoring.accessible(d,p,q.id)||!available(q,p,d.chains.values()))throw new IllegalArgumentException("Quest unavailable");p.accept(q.id);}
            case TRACK_MARKER -> {var m=d.marker(request.id());if(!visible(d,m,p))throw new IllegalArgumentException("Marker unavailable");p.activeQuest="";p.activeMarker=m.id;p.paused=false;}
            case UNPIN -> {p.accepted.remove(request.id());if(p.activeQuest.equals(request.id())){p.activeQuest="";p.paused=true;}}
            case START -> {var c=d.chain(request.id());if(!c.enabled||c.steps.isEmpty()||!JourneyRouteAuthoring.accessible(d,p,c.id))throw new IllegalArgumentException("Journey unavailable");String next=JourneyModel.next(c,p);if(!next.isEmpty()&&!p.accepted.contains(next)&&p.accepted.size()>=3)throw new IllegalArgumentException("Only three pinned quests are allowed");p.chain=c.id;p.activeMarker=p.activeQuest="";p.autoStarted=true;p.paused=false;advance(d,p);}
            case PAUSE -> p.paused=true;
            case RESUME -> {
                p.paused = false;
                if (!p.chain.isEmpty()) p.activeMarker = "";
                advance(d, p);
            }
        }}catch(IllegalArgumentException failure){player.displayClientMessage(Component.translatable("gui.createcityexpansioncore.journey.error",failure.getMessage()),false);}
        d.setDirty();send(player,false,"");
    }
    public static void advance(JourneyData d,Progress p){
        var c=d.chains.get(p.chain);if(p.paused||c==null||!c.enabled)return;
        String next=JourneyModel.next(c,p);
        if (next.isEmpty()) {
            if (c.automatic || guidedRoute(d, c)) p.graduated = true;
            p.chain = "";
            return;
        }
        if(!p.activeQuest.isEmpty()||!p.activeMarker.isEmpty())return;
        var q=d.quests.get(next);if(available(q,p,d.chains.values())&&(p.accepted.contains(next)||p.accepted.size()<3))p.accept(next);
    }
    /** Discover places from the server position. Keep a chosen destination stable until arrival. */
    static boolean explore(JourneyData data, Progress progress, String dimension, Vec3 position,
                           Set<String> cityStops) {
        if (progress.paused) return false;
        String previous = progress.activeMarker;
        boolean changed = false;
        Marker nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        if (!visible(data, data.markers.get(previous), progress)) progress.activeMarker = "";
        for (Marker marker : data.markers.values()) {
            if (!visible(data, marker, progress) || !dimension.equals(marker.point.dimension())) continue;
            double distance = marker.point.distance(dimension, position.x, position.y, position.z);
            if (distance <= marker.radius) {
                changed |= progress.visited.add(marker.id);
                if (marker.id.equals(progress.activeMarker)) progress.activeMarker = "";
            } else if (cityStops.contains(marker.id) && !progress.visited.contains(marker.id)
                    && distance < nearestDistance) {
                nearest = marker;
                nearestDistance = distance;
            }
        }
        if (nearest != null && !progress.graduated && progress.chain.isEmpty()
                && progress.activeQuest.isEmpty() && progress.activeMarker.isEmpty()) {
            progress.activeMarker = nearest.id;
            progress.autoStarted = true;
        }
        return changed || !previous.equals(progress.activeMarker);
    }

    static Chain walkingRoute(JourneyData data) {
        return data.chains.values().stream()
                .filter(chain -> canAutoStart(data, chain))
                .min(Comparator.comparingInt(chain -> guidedRoute(data, chain) ? 0 : chain.automatic ? 1 : 2))
                .orElse(null);
    }

    private static boolean guidedRoute(JourneyData data, Chain chain) {
        return JourneyRouteAuthoring.CHAIN_ID.equals(chain.id) && Boolean.TRUE.equals(data.publishedAutoStart);
    }

    private static boolean canAutoStart(JourneyData data, Chain chain) {
        if (!chain.enabled || chain.steps.isEmpty()) return false;
        if (JourneyRouteAuthoring.CHAIN_ID.equals(chain.id)) {
            if (Boolean.FALSE.equals(data.publishedAutoStart)) return false;
        } else if (!chain.automatic) return false;

        // Only a published, explicitly enabled tour may ask a newcomer to interact or gather items.
        boolean guided = guidedRoute(data, chain);
        for (String id : chain.steps) {
            Quest quest = data.quests.get(id);
            if (quest == null || !quest.enabled || quest.objectives.isEmpty()) return false;
            for (Objective objective : quest.objectives) {
                if (!guided && objective.kind() != ObjectiveKind.VISIT) return false;
                boolean item = objective.kind() == ObjectiveKind.ITEM;
                if (!item && !JourneyRouteAuthoring.spatial(objective.kind())) return false;
                Marker stop = data.markers.get(item ? quest.marker : objective.target());
                if (stop == null || !stop.enabled) return false;
            }
        }
        return true;
    }

    static boolean startNewcomer(JourneyData data, Progress progress, Chain route) {
        if (route == null || progress.autoStarted || progress.paused || progress.graduated
                || !progress.chain.isEmpty() || !progress.activeQuest.isEmpty() || !progress.activeMarker.isEmpty()) return false;
        String next = JourneyModel.next(route, progress);
        if (next.isEmpty() || (progress.accepted.size() >= 3 && !progress.accepted.contains(next))) return false;
        progress.chain = route.id;
        progress.autoStarted = true;
        advance(data, progress);
        return true;
    }

    private static Set<String> cityStops(JourneyData data, net.minecraft.server.MinecraftServer server) {
        var master = EconomyManager.get(server.overworld()).masterCityId();
        var cities = CityManager.get(server.overworld());
        Set<String> stops = new HashSet<>();
        for (var marker : data.markers.values()) {
            if (!marker.enabled) continue;
            if (marker.newcomers) {
                stops.add(marker.id);
            } else if (master != null) {
                var point = marker.point;
                var city = cities.getCityAt(ResourceLocation.parse(point.dimension()), point.x(), point.z());
                if (city != null && master.equals(city.getId())) stops.add(marker.id);
            }
        }
        return stops;
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var server=event.getServer();if(server.getTickCount()%20!=0)return;var d=JourneyData.get(server);
        if(d.markers.isEmpty()&&d.quests.isEmpty())return;
        // Server state is sampled once per second; no chunks are requested or generated.
        List<CargoShipmentRegistry.Shipment> shipments=null;List<Project> projects=null;
        boolean cargo=d.quests.values().stream().anyMatch(q->q.enabled&&q.objectives.stream().anyMatch(o->o.kind()==ObjectiveKind.SHIPMENT_DELIVERED));
        boolean construction=d.quests.values().stream().anyMatch(q->q.enabled&&q.objectives.stream().anyMatch(o->o.kind()==ObjectiveKind.PROJECT_COMPLETED));
        if(cargo)shipments=CargoShipmentRegistry.get(server).all();if(construction)projects=EconomyManager.get(server.overworld()).projects().all();
        var stops = cityStops(d, server);
        var walkingRoute = walkingRoute(d);
        for(var player:server.getPlayerList().getPlayers()){
            if (player instanceof FakePlayer || JourneyPlaytestNetwork.active(player)) continue;
            var p=d.player(player.getUUID());
            boolean changed = startNewcomer(d, p, walkingRoute);
            changed |= explore(d, p, player.level().dimension().location().toString(), player.position(), stops);
            String completed="";
            if(!p.paused)for(String id:List.copyOf(p.accepted)){
                var q=d.quests.get(id);if(!JourneyRouteAuthoring.accessible(d,p,id)||!available(q,p,d.chains.values()))continue;
                for(var o:q.objectives){String key=q.id+"/"+o.id();if(!p.met.contains(key)&&satisfied(d,player,o,shipments,projects)){p.met.add(key);changed=true;}}
                if(p.finish(q)){completed=q.title;changed=true;}
            }
            String oldQuest = p.activeQuest, oldChain = p.chain;
            boolean graduated = p.graduated;
            advance(d, p);
            changed |= !oldQuest.equals(p.activeQuest) || !oldChain.equals(p.chain) || graduated != p.graduated;
            if(changed){d.setDirty();send(player,false,completed);}
        }
    }
    private static boolean satisfied(JourneyData d,ServerPlayer p,Objective o,List<CargoShipmentRegistry.Shipment> shipments,List<Project> projects){
        return switch(o.kind()){
            case VISIT -> {var m=d.markers.get(o.target());yield visible(d,m,d.player(p.getUUID()))&&near(m,p);}
            case INTERACT, OPEN_PYLON -> false;
            case ITEM -> {int total=0;for(var stack:p.getInventory().items)if(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(o.target()))total+=stack.getCount();yield total>=o.count();}
            case CITY_MEMBER -> CityManager.get(p.getServer().overworld()).getMemberCity(p.getUUID())!=null;
            case SHIPMENT_DELIVERED -> shipments!=null&&shipments.stream().filter(s->s.creator().equals(p.getUUID())&&s.stage()==CargoShipmentRegistry.Stage.COMPLETED&&s.physicalComplete()).count()>=o.count();
            case PROJECT_COMPLETED -> projects!=null&&projects.stream().filter(v->v.status()==Project.Status.COMPLETED&&v.executor()!=null&&v.executor().kind()==Project.ApplicantKind.PLAYER&&v.executor().id().equals(p.getUUID())).count()>=o.count();
            case ADVANCEMENT -> {var a=p.getServer().getAdvancements().get(ResourceLocation.parse(o.target()));yield a!=null&&p.getAdvancements().getOrStartProgress(a).isDone();}
        };
    }
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (!event.isCanceled() && event.getEntity() instanceof ServerPlayer player) {
            recordBlockAction(player, ObjectiveKind.INTERACT, event.getPos());
        }
    }

    @SubscribeEvent
    public static void openPylon(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getContainer() instanceof CityPylonMenu menu
                && player.level().dimension().location().equals(menu.getDimensionId())) {
            recordBlockAction(player, ObjectiveKind.OPEN_PYLON, menu.getPylonPos());
        }
    }

    private static void recordBlockAction(ServerPlayer player, ObjectiveKind kind, BlockPos pos) {
        if (player instanceof FakePlayer || JourneyPlaytestNetwork.active(player)) return;
        JourneyData data = JourneyData.get(player.getServer());
        Progress progress = data.players.get(player.getUUID());
        if (recordBlockAction(data, progress, kind, pos, player.level().dimension().location().toString(), player.position())) {
            data.setDirty();
        }
    }

    static boolean recordBlockAction(JourneyData data, Progress progress, ObjectiveKind kind, BlockPos pos,
                                     String dimension, Vec3 playerPosition) {
        if (progress == null || progress.paused) return false;

        boolean changed = false;
        for (String id : progress.accepted) {
            Quest quest = data.quests.get(id);
            if (!JourneyRouteAuthoring.accessible(data, progress, id) || !available(quest, progress, data.chains.values())) continue;
            for (Objective objective : quest.objectives) {
                if (objective.kind() != kind) continue;
                Marker marker = data.markers.get(objective.target());
                if (visible(data, marker, progress) && pos.getX() == marker.point.x()
                        && pos.getY() == marker.point.y() && pos.getZ() == marker.point.z()
                        && marker.point.distance(dimension, playerPosition.x, playerPosition.y, playerPosition.z) <= marker.radius) {
                    changed |= progress.met.add(quest.id + "/" + objective.id());
                }
            }
        }
        return changed;
    }

    public static String target(JourneyData data, Progress progress) {
        if (progress.paused) return "";
        if (!progress.activeMarker.isEmpty()) {
            return visible(data, data.markers.get(progress.activeMarker), progress) ? progress.activeMarker : "";
        }
        Quest quest = data.quests.get(progress.activeQuest);
        if (quest == null || !JourneyRouteAuthoring.accessible(data, progress, quest.id)
                || !available(quest, progress, data.chains.values())) return "";

        for (Objective objective : quest.objectives) {
            if (progress.met.contains(quest.id + "/" + objective.id())) continue;
            if (objective.kind() == ObjectiveKind.VISIT || objective.kind() == ObjectiveKind.INTERACT
                    || objective.kind() == ObjectiveKind.OPEN_PYLON) {
                return visible(data, data.markers.get(objective.target()), progress) ? objective.target() : "";
            }
        }
        return visible(data, data.markers.get(quest.marker), progress) ? quest.marker : "";
    }
    public static void send(ServerPlayer player, boolean open, String completed) {
        var data = JourneyData.get(player.getServer());
        data.requireAvailable();
        var progress = data.players.get(player.getUUID());
        var state = snapshot(data, progress == null ? new Progress() : progress, open, completed);
        state.putBoolean("CanEdit", player.hasPermissions(2));
        PacketDistributor.sendToPlayer(player, new JourneyStatePayload(state));
    }
    public static CompoundTag snapshot(JourneyData d,Progress p,boolean open,String completed){
        var t=new CompoundTag();t.putInt("NavigationLookupVersion",1);var markers=new ListTag();String target=target(d,p);d.markers.values().stream().filter(m->visible(d,m,p)).forEach(m->{var v=JourneyCodec.marker(m);if(!m.id.equals(target))v.remove("Route");markers.add(v);});t.put("Markers",markers);
        t.put("Visited", JourneyCodec.strings(d.markers.keySet().stream().filter(id -> p.visited.contains(id) && visible(d,d.markers.get(id),p)).toList()));
        var quests=new ListTag();for(var q:d.quests.values()){if(!q.enabled||!JourneyRouteAuthoring.accessible(d,p,q.id))continue;var v=JourneyCodec.quest(q);for(var raw:v.getList("Objectives",10)){var o=(CompoundTag)raw;o.putBoolean("Met",p.met.contains(q.id+"/"+o.getString("Id")));o.remove("Id");}v.putBoolean("Available",available(q,p,d.chains.values()));v.putBoolean("Done",p.completed.contains(q.id));v.putBoolean("Pinned",p.accepted.contains(q.id));int done=(int)q.objectives.stream().filter(o->p.met.contains(q.id+"/"+o.id())).count();v.putInt("DoneCount",done);quests.add(v);}t.put("Quests",quests);
        var chains=new ListTag();for(var c:d.chains.values())if(c.enabled&&JourneyRouteAuthoring.accessible(d,p,c.id)){var v=new CompoundTag();v.putString("Id",c.id);v.putString("Title",c.title);v.put("Steps",JourneyCodec.strings(c.steps));v.putInt("Total",c.steps.size());v.putInt("Done",(int)c.steps.stream().filter(p.completed::contains).count());chains.add(v);}t.put("Chains",chains);
        t.putString("Target",target);t.putString("ActiveQuest",p.activeQuest);t.putString("Chain",p.chain);t.putBoolean("Paused",p.paused);
        t.putBoolean("Detour", !p.chain.isEmpty() && !p.activeMarker.isEmpty());
        t.putBoolean("Open",open);t.putString("Completed",completed);return t;
    }
    private JourneyServer(){}
}
