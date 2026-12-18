package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.example.examplemod.economy.EconomyManager;
import com.simibubi.create.content.logistics.packager.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.util.*;

/** Metadata for actual Create networks, not item storage. A network may be registered only once. */
public final class CargoWarehouseRegistry extends net.minecraft.world.level.saveddata.SavedData {
    public record Warehouse(UUID id,UUID creator,String name,UUID point,CargoInfrastructure.Location ticker,
                            UUID tickerInstance,UUID network,CargoInfrastructure.Location receiver) {}
    private final Map<UUID, CargoInfrastructure.Location> pickupLocations = new HashMap<>();
    private final Set<UUID> pickupCounters = new HashSet<>();
    private final Map<UUID,Warehouse> entries=new HashMap<>();
    public static CargoWarehouseRegistry get(MinecraftServer s){if(!s.isSameThread())throw new IllegalStateException("Server thread");return s.overworld().getDataStorage().computeIfAbsent(new Factory<>(CargoWarehouseRegistry::new,CargoWarehouseRegistry::load,null),"ccec_cargo_warehouses");}
    public List<Warehouse> all(){return List.copyOf(entries.values());}
    List<Warehouse> mapCandidates(int limit) { return entries.values().stream().limit(limit).toList(); }

    public Optional<Warehouse> find(UUID id){return Optional.ofNullable(entries.get(id));}
    public static CargoOwners.Access access(MinecraftServer s,Warehouse w){return CargoOwners.get(s).access("warehouse/"+w.id(),w.creator(),CargoTrainRegistry.AccessMode.PRIVATE);}
    public static CargoTickerBlockEntity ticker(MinecraftServer s,Warehouse w){var be=w.ticker().loaded(s);return be instanceof CargoTickerBlockEntity t&&!t.isRemoved()&&w.tickerInstance().equals(t.instanceId())&&w.network().equals(t.behaviour.freqId)?t:null;}
    /** Registration was explicitly authorized by this UUID with native mayAdministrate. No fake Player is created. */
    public static boolean nativeAuthorized(MinecraftServer s,Warehouse w){if(!s.isSameThread()||!access(s,w).owner().available(s))return false;
        var network=com.simibubi.create.Create.LOGISTICS.logisticsNetworks.get(w.network());
        return network!=null&&nativePermission(network.owner,network.locked,w.creator());
    }
    static boolean nativePermission(UUID owner,boolean locked,UUID authorizedPrincipal){return owner==null||!locked||owner.equals(authorizedPrincipal);}
    public static boolean permits(ServerPlayer actor,Warehouse w){return CargoOwners.permits(actor.getServer(),OwnerRef.player(actor.getUUID()),access(actor.getServer(),w));}
    public static boolean manages(ServerPlayer actor,Warehouse w){return access(actor.getServer(),w).owner().manages(actor.getServer(),actor.getUUID());}
    public Warehouse register(ServerPlayer actor,UUID pointId,String name,OwnerRef owner){
        var s=actor.getServer();var p=CargoPointRegistry.find(s,pointId).orElseThrow(()->new IllegalArgumentException("setup_point_required"));
        if(!owner.manages(s,actor.getUUID())||!CargoOwners.point(s,p).manages(s,actor.getUUID()))throw new IllegalArgumentException("setup_permission");
        if(!(CargoInfrastructure.lookedAt(actor) instanceof CargoTickerBlockEntity t)||t.isRemoved()||!actor.getUUID().equals(t.ownerId())||!t.behaviour.mayAdministrate(actor)||!t.behaviour.mayInteract(actor)||t.behaviour.freqId==null)throw new IllegalArgumentException("setup_ticker_required");
        if(entries.values().stream().anyMatch(w->w.network().equals(t.behaviour.freqId)))throw new IllegalArgumentException("setup_ticker_registered");
        var w=new Warehouse(UUID.randomUUID(),actor.getUUID(),CargoInfrastructure.name(name),pointId,new CargoInfrastructure.Location(actor.level().dimension().location(),t.getBlockPos()),t.instanceId(),t.behaviour.freqId,null);
        CargoOwners.get(s).change(s,actor.getUUID(),"warehouse/"+w.id(),w.creator(),CargoTrainRegistry.AccessMode.PRIVATE,new CargoOwners.Access(owner,CargoTrainRegistry.AccessMode.PRIVATE,Set.of(),Set.of()));
        entries.put(w.id(),w);setDirty();return w;
    }
    public boolean rename(ServerPlayer actor,UUID id,String name){var w=entries.get(id);if(w==null||!manages(actor,w))return false;entries.put(id,new Warehouse(id,w.creator(),CargoInfrastructure.name(name),w.point(),w.ticker(),w.tickerInstance(),w.network(),w.receiver()));setDirty();return true;}
    public boolean remove(ServerPlayer actor,UUID id){
        var w=entries.get(id);
        if(w==null||!manages(actor,w))return false;
        var server=actor.getServer();
        CargoShipmentRegistry.get(server).requireUnused("warehouse",id);
        requireUnbound(server, id);
        requireNoOffers(server,id);
        requireNoWaiting(server,w);
        entries.remove(id);pickupCounters.remove(id);pickupLocations.remove(id);setDirty();return true;
    }
    static void requireUnbound(MinecraftServer server, UUID warehouse) {
        var binding = MasterCityTradeService.book(server).binding();
        if (binding != null && binding.warehouse().equals(warehouse))
            throw new IllegalArgumentException("setup_warehouse_master");
    }

    static void requireNoOffers(MinecraftServer server,UUID warehouse){
        if(EconomyManager.get(server.overworld()).cargo().offers().stream().anyMatch(offer->
                offer.warehouse().equals(warehouse)&&offer.active()&&offer.remaining()>0))
            throw new IllegalArgumentException("setup_warehouse_offers");
    }
    /** Receiver is selected in world and must sit beside an owned Router at this point. */
    public boolean attachReceiver(ServerPlayer actor,UUID id){
        var looked=CargoInfrastructure.lookedAt(actor);
        return looked instanceof PackagerBlockEntity&&attachReceiverAt(actor,id,new CargoInfrastructure.Location(actor.level().dimension().location(),looked.getBlockPos()));
    }
    public boolean attachReceiverAt(ServerPlayer actor,UUID id,CargoInfrastructure.Location location){var w=entries.get(id);if(w==null||!manages(actor,w))return false;
        CargoShipmentRegistry.get(actor.getServer()).requireUnused("warehouse",id);
        requireNoWaiting(actor.getServer(),w);
        var proposed=withReceiver(w,location);
        if(!nearReceiverRouter(actor.getServer(),proposed))return false;
        var inventory = receivingInventory(actor.getServer(),proposed);
        if (inventory == null) return false;
        if (isPickup(actor.getServer(),inventory)) {
            requireUnbound(actor.getServer(), id);
            pickupCounters.add(id);
            pickupLocations.put(id,inventory);
        } else {
            pickupCounters.remove(id);
            pickupLocations.remove(id);
        }
        entries.put(id, proposed);
        setDirty();return true;
    }
    static Warehouse withReceiver(Warehouse warehouse, CargoInfrastructure.Location receiver) {
        return new Warehouse(warehouse.id(),warehouse.creator(),warehouse.name(),warehouse.point(),warehouse.ticker(),warehouse.tickerInstance(),warehouse.network(),receiver);
    }
    static boolean nearReceiverRouter(MinecraftServer server, Warehouse warehouse) {
        var point=CargoPointRegistry.find(server,warehouse.point()).orElse(null);
        var receiver=warehouse.receiver();
        return point!=null&&receiver!=null&&point.routers().stream().anyMatch(ref->
                nearReceiverRouter(server,receiver,ref));
    }
    static boolean nearReceiverRouter(MinecraftServer server,CargoInfrastructure.Location receiver,CargoPointRegistry.RouterRef ref) {
        return ref.dimension().equals(receiver.dimension())&&ref.pos().distSqr(receiver.pos())<=256
                &&CargoInfrastructure.router(server,ref)!=null;
    }
    public static CargoInfrastructure.Location receivingInventory(MinecraftServer s,Warehouse w){
        if(w.receiver()==null||!(w.receiver().loaded(s) instanceof PackagerBlockEntity p)||!p.getBlockState().hasProperty(BlockStateProperties.FACING))return null;
        if(!(p.getLevel() instanceof ServerLevel level))return null;
        var facing=p.getBlockState().getValue(BlockStateProperties.FACING);
        var pos=p.getBlockPos().relative(facing.getOpposite());
        if(!level.hasChunkAt(pos))return null;
        var state = level.getBlockState(pos);
        if (!state.is(CargoBlocks.PICKUP.get()) && CargoUnpackingObserver.receivingHandler(level,pos,state,facing) == null) return null;
        return new CargoInfrastructure.Location(w.receiver().dimension(),pos);
    }
    public void setPickupOpen(ServerPlayer actor, UUID id, boolean open) {
        var warehouse = entries.get(id);
        if (warehouse == null || !manages(actor, warehouse))
            throw new IllegalArgumentException("setup_permission");
        var inventory = open ? receivingInventory(actor.getServer(), warehouse) : null;
        if (open && !isPickup(actor.getServer(), inventory))
            throw new IllegalArgumentException("setup_receiver_invalid");
        if (open) {
            requireUnbound(actor.getServer(), id);
            rememberPickupLocation(id, inventory);
        }
        if (open ? pickupCounters.add(id) : pickupCounters.remove(id)) setDirty();
    }
    public boolean publishedPickup(UUID warehouse) {
        return pickupCounters.contains(warehouse);
    }

    CargoInfrastructure.Location pickupLocation(Warehouse warehouse) {
        return pickupLocations.getOrDefault(warehouse.id(), warehouse.receiver());
    }

    void rememberPickupLocation(UUID warehouse, CargoInfrastructure.Location location) {
        if (!location.equals(pickupLocations.put(warehouse,location))) setDirty();
    }

    private static void requireNoWaiting(MinecraftServer server, Warehouse warehouse) {
        var receiver = warehouse.receiver();
        if (receiver != null && CargoDeliveryReceipts.get(server).hasWaiting(receiver.dimension(),receiver.pos(),true))
            throw new IllegalArgumentException("pickup_waiting_orders");
    }
    public static boolean isPickup(MinecraftServer server, CargoInfrastructure.Location location) {
        if (location == null) return false;
        var level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION, location.dimension()));
        return level != null && level.hasChunkAt(location.pos())
                && level.getBlockState(location.pos()).is(CargoBlocks.PICKUP.get());
    }
    /** Remove metadata only. Never extracts, deletes or moves the physical Packager or its contents. */
    public boolean detachReceiver(ServerPlayer actor,UUID id) {
        var warehouse=entries.get(id);if(warehouse==null||!manages(actor,warehouse)||warehouse.receiver()==null)return false;
        if (MasterCityTradeService.book(actor.getServer()).enabled()) requireUnbound(actor.getServer(), id);
        CargoShipmentRegistry.get(actor.getServer()).requireUnused("warehouse",id);
        requireNoWaiting(actor.getServer(),warehouse);
        entries.put(id,withoutReceiver(warehouse));pickupCounters.remove(id);pickupLocations.remove(id);setDirty();return true;
    }
    static Warehouse withoutReceiver(Warehouse warehouse) {
        return new Warehouse(warehouse.id(),warehouse.creator(),warehouse.name(),warehouse.point(),warehouse.ticker(),warehouse.tickerInstance(),warehouse.network(),null);
    }
    public static CargoWarehouseRegistry load(CompoundTag root,HolderLookup.Provider lookup){
        if(root.getInt("Version")!=1)throw new IllegalArgumentException("Warehouse version");var d=new CargoWarehouseRegistry();var networks=new HashSet<UUID>();
        for(Tag raw:root.getList("Entries",10)){var t=(CompoundTag)raw;var w=new Warehouse(t.getUUID("Id"),t.getUUID("Creator"),CargoInfrastructure.name(t.getString("Name")),t.getUUID("Point"),CargoInfrastructure.Location.load(t.getCompound("Ticker")),t.getUUID("Instance"),t.getUUID("Network"),t.contains("Receiver")?CargoInfrastructure.Location.load(t.getCompound("Receiver")):null);
            if(t.getBoolean("PickupPublished"))d.pickupCounters.add(w.id());
            if(t.contains("PickupLocation", Tag.TAG_COMPOUND))d.pickupLocations.put(w.id(),CargoInfrastructure.Location.load(t.getCompound("PickupLocation")));
            if(d.entries.putIfAbsent(w.id(),w)!=null||!networks.add(w.network()))throw new IllegalArgumentException("Duplicate warehouse");}return d;
    }
    @Override public CompoundTag save(CompoundTag root,HolderLookup.Provider lookup){root.putInt("Version",1);var list=new ListTag();for(var w:entries.values()){var t=new CompoundTag();t.putUUID("Id",w.id());t.putUUID("Creator",w.creator());t.putString("Name",w.name());t.putUUID("Point",w.point());t.put("Ticker",w.ticker().save());t.putUUID("Instance",w.tickerInstance());t.putUUID("Network",w.network());if(w.receiver()!=null)t.put("Receiver",w.receiver().save());if(pickupCounters.contains(w.id()))t.putBoolean("PickupPublished",true);var pickup=pickupLocations.get(w.id());if(pickup!=null)t.put("PickupLocation",pickup.save());list.add(t);}root.put("Entries",list);return root;}
}
