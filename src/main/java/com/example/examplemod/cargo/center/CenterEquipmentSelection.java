package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagePort.postbox.PostboxBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Short-lived server selections. Picking equipment never changes registrations or block filters. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class CenterEquipmentSelection {
    private record Equipment<T extends BlockEntity>(CargoInfrastructure.Location location,T block) {
        boolean present(MinecraftServer server){return !block.isRemoved()&&location.loaded(server)==block;}
    }
    private record Pick(UUID warehouse,UUID token,long expires,ResourceLocation dimension,
                        Equipment<PackagerBlockEntity> packager, Equipment<PostboxBlockEntity> postbox,
                        Equipment<CargoRouterBlockEntity> local, CargoInfrastructure.Location inventory, boolean counter) {
        Pick withPackager(Equipment<PackagerBlockEntity> value, CargoInfrastructure.Location target, boolean pickup) {
            return new Pick(warehouse, token, expires, dimension, value, null, null, target, pickup);
        }
        Pick withPostbox(Equipment<PostboxBlockEntity> value) {
            return new Pick(warehouse, token, expires, dimension, packager, value, null, inventory, counter);
        }
        Pick localDelivery(Equipment<CargoRouterBlockEntity> router) {
            return new Pick(warehouse, token, expires, dimension, packager, null, router, inventory, counter);
        }
        boolean ready() { return packager != null && (postbox != null || local != null); }
    }
    private static final Map<ServerPlayer,Pick> PICKS=new WeakHashMap<>();
    private CenterEquipmentSelection() {}
    public static UUID session(ServerPlayer actor){var pick=PICKS.get(actor);return pick==null?null:pick.token();}
    /** Cancels selection only; an already saved receiver and physical blocks are untouched. */
    public static void cancel(ServerPlayer actor){PICKS.remove(actor);}

    public static void begin(ServerPlayer actor,UUID warehouse) {
        var server=actor.getServer();
        if(!canConfigure(actor,warehouse))throw new IllegalArgumentException("setup_permission");
        CargoShipmentRegistry.get(server).requireUnused("warehouse",warehouse);
        PICKS.put(actor,new Pick(warehouse,UUID.randomUUID(),server.overworld().getGameTime()+6000,
                actor.level().dimension().location(),null,null,null,null,false));
        prompt(actor,"pick.packager");
    }
    private static void prompt(ServerPlayer actor,String key){actor.displayClientMessage(Component.translatable("ccec.center."+key),true);}
    private static void progress(ServerPlayer actor,Pick pick,String hint){
        var data=new CompoundTag();data.putBoolean("EquipmentProgress",true);data.putUUID("EquipmentSession",pick.token());
        data.putInt("EquipmentStep",pick.packager()==null?0:1);data.putString("EquipmentHint",hint);
        if(pick.packager()!=null)data.put("EquipmentPackager",pick.packager().location().save());
        PacketDistributor.sendToPlayer(actor,new CenterState(data));
    }
    private static void cancelled(ServerPlayer actor,Pick pick,String hint){
        var data=new CompoundTag();data.putBoolean("EquipmentSelection",true);data.putBoolean("EquipmentCancelled",true);
        data.putUUID("EquipmentSession",pick.token());data.putString("EquipmentHint",hint);
        PacketDistributor.sendToPlayer(actor,new CenterState(data));
    }
    static boolean withinReach(double distanceSquared){return distanceSquared<=64;}
    static <T> Optional<T> unambiguous(List<T> candidates){return candidates.size()==1?Optional.of(candidates.getFirst()):Optional.empty();}
    private static boolean canConfigure(ServerPlayer actor, UUID warehouse){
        var server=actor.getServer();
        var value=CargoWarehouseRegistry.get(server).find(warehouse).orElse(null);
        if(value==null||!CargoWarehouseRegistry.manages(actor,value))return false;
        var point=CargoPointRegistry.find(server,value.point()).orElse(null);
        return point!=null&&CargoOwners.point(server,point).manages(server,actor.getUUID());
    }
    private static List<Equipment<PostboxBlockEntity>> nearby(ServerPlayer actor,Pick pick){
        var server=actor.getServer();
        var warehouse=CargoWarehouseRegistry.get(server).find(pick.warehouse()).orElseThrow();
        var point=CargoPointRegistry.find(server,warehouse.point()).orElseThrow();
        var candidates=new ArrayList<Equipment<PostboxBlockEntity>>();
        for(var ref:point.routers()){
            if(!CargoWarehouseRegistry.nearReceiverRouter(server,pick.packager().location(),ref))continue;
            var location=new CargoInfrastructure.Location(ref.dimension(),ref.pos().above());
            if(location.loaded(server) instanceof PostboxBlockEntity box&&!box.isRemoved())
                candidates.add(new Equipment<>(location,box));
        }
        return candidates;
    }
    private static String invalidSession(ServerPlayer actor, Pick pick){
        if(actor.getServer().overworld().getGameTime()>=pick.expires()||!actor.level().dimension().location().equals(pick.dimension()))return "expired";
        return canConfigure(actor,pick.warehouse())?null:"cancelled";
    }
    /** The closest bound router is evidence of a local connection, never a new rail binding. */
    private static Equipment<CargoRouterBlockEntity> localRouter(MinecraftServer server, CargoWarehouseRegistry.Warehouse proposed) {
        var terminal = CargoPointRegistry.find(server, proposed.point()).orElse(null);
        if (terminal == null) return null;
        var receiver = proposed.receiver();
        return terminal.routers().stream()
                .filter(ref -> CargoWarehouseRegistry.nearReceiverRouter(server, receiver, ref))
                .min(Comparator.comparingDouble((CargoPointRegistry.RouterRef ref) -> ref.pos().distSqr(receiver.pos()))
                        .thenComparing(CargoPointRegistry.RouterRef::pos))
                .map(ref -> new Equipment<>(new CargoInfrastructure.Location(ref.dimension(), ref.pos()),
                        CargoInfrastructure.router(server, ref))).orElse(null);
    }
    @SubscribeEvent public static void expire(ServerTickEvent.Post event){
        if(PICKS.isEmpty()||event.getServer().overworld().getGameTime()%20!=0)return;
        var entries=PICKS.entrySet().iterator();
        while(entries.hasNext()){
            var entry=entries.next();var actor=entry.getKey();var pick=entry.getValue();
            if(actor.getServer()!=event.getServer())continue;
            String reason=invalidSession(actor,pick);
            if(reason!=null){entries.remove();if(actor.connection!=null)cancelled(actor,pick,reason);}
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer actor)cancel(actor);
    }
    @SubscribeEvent public static void click(PlayerInteractEvent.RightClickBlock event){
        if(!(event.getEntity() instanceof ServerPlayer actor))return;
        var pick=PICKS.get(actor);if(pick==null||pick.ready())return;
        String reason=invalidSession(actor,pick);
        if(reason!=null){PICKS.remove(actor);cancelled(actor,pick,reason);return;}
        event.setCanceled(true);event.setCancellationResult(InteractionResult.SUCCESS);
        if(actor.isShiftKeyDown()){
            PICKS.remove(actor);cancelled(actor,pick,"cancelled");return;
        }
        if(event.getHand()!=net.minecraft.world.InteractionHand.MAIN_HAND)return;
        if(!withinReach(actor.getEyePosition().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(event.getPos())))){progress(actor,pick,"too_far");return;}
        var location=new CargoInfrastructure.Location(actor.level().dimension().location(),event.getPos());
        boolean automatic=false;
        if(pick.packager()==null){
            var server=actor.getServer();
            if(!(location.loaded(server) instanceof PackagerBlockEntity packager)){prompt(actor,"pick.packager");progress(actor,pick,"packager_required");return;}
            var warehouse=CargoWarehouseRegistry.get(server).find(pick.warehouse()).orElseThrow();
            var proposed=CargoWarehouseRegistry.withReceiver(warehouse,location);
            var inventory = CargoWarehouseRegistry.receivingInventory(server, proposed);
            if (inventory == null) { progress(actor, pick, "storage_required"); return; }
            var router = localRouter(server, proposed);
            if (router == null) { progress(actor, pick, "router_required"); return; }
            pick = pick.withPackager(new Equipment<>(location, packager), inventory, CargoWarehouseRegistry.isPickup(server, inventory));
            var candidates = nearby(actor, pick);
            if (candidates.isEmpty()) {
                pick = pick.localDelivery(router);
            } else if (unambiguous(candidates).isPresent()) {
                pick = pick.withPostbox(candidates.getFirst());
            } else {
                PICKS.put(actor, pick);
                prompt(actor, "pick.postbox");
                progress(actor, pick, "ambiguous");
                return;
            }
            automatic = true;
        }else{
            if(!pick.packager().present(actor.getServer())){
                pick=pick.withPackager(null,null,false);PICKS.put(actor,pick);progress(actor,pick,"receiver_invalid");return;
            }
            var box=nearby(actor,pick).stream().filter(candidate->candidate.location().equals(location)).findFirst();
            if(box.isEmpty()){prompt(actor,"pick.postbox_invalid");progress(actor,pick,"postbox_invalid");return;}
            pick=pick.withPostbox(box.get());
        }
        PICKS.put(actor,pick);reply(actor,pick,automatic);
    }
    private static void reply(ServerPlayer actor,Pick pick,boolean automatic) {
        var data = new CompoundTag();
        data.putBoolean("EquipmentSelection", true);
        data.putUUID("EquipmentSession", pick.token());
        data.putUUID("EquipmentToken", pick.token());
        data.putBoolean("EquipmentAuto", automatic);
        data.putBoolean("EquipmentCounter", pick.counter());
        data.put("EquipmentPackager", pick.packager().location().save());
        if (pick.local() != null) data.put("EquipmentRouter", pick.local().location().save());
        else data.put("EquipmentPostbox", pick.postbox().location().save());
        PacketDistributor.sendToPlayer(actor, new CenterState(data));
    }
    public static void confirm(ServerPlayer actor,UUID warehouse,String token){
        var pick=PICKS.get(actor);
        if(pick==null)throw new IllegalArgumentException("setup_expired");
        String reason=invalidSession(actor,pick);
        if(reason!=null){PICKS.remove(actor);throw new IllegalArgumentException(reason.equals("expired")?"setup_expired":"setup_permission");}
        if(!pick.warehouse().equals(warehouse)||!pick.token().toString().equals(token)||!pick.ready())throw new IllegalArgumentException("setup_selection_changed");
        var server = actor.getServer();
        var registry = CargoWarehouseRegistry.get(server);
        var proposed = CargoWarehouseRegistry.withReceiver(registry.find(warehouse).orElseThrow(),pick.packager().location());
        var target = CargoWarehouseRegistry.receivingInventory(server, proposed);
        if (!pick.packager().present(server) || !pick.inventory().equals(target)
                || pick.counter() != CargoWarehouseRegistry.isPickup(server, target))
            throw new IllegalArgumentException("setup_receiver_invalid");
        if (pick.local() != null) {
            if (!pick.local().present(server) || !pick.local().equals(localRouter(server, proposed)))
                throw new IllegalArgumentException("setup_receiver_invalid");
        } else if (!pick.postbox().present(server) || !nearby(actor,pick).contains(pick.postbox())) {
            throw new IllegalArgumentException("setup_postbox_invalid");
        }
        if (!registry.attachReceiverAt(actor,warehouse,pick.packager().location())) throw new IllegalArgumentException("setup_receiver_invalid");
        if (pick.postbox() != null) CenterOperations.configurePostbox(pick.postbox().block(),proposed.point());
        PICKS.remove(actor);
    }
}
