package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.DimensionDataStorage;
import java.util.*;

/** Metadata/physical observations only. Request acceptance is never evidence of goods or delivery. */
public final class CargoShipmentRegistry extends com.example.examplemod.world.SnapshotSavedData {
    public static final String DATA_NAME = "ccec_cargo_shipments";
    public enum Stage { REQUESTED,PACKAGED,IN_TRANSIT,TRANSSHIPMENT,ARRIVED,DELIVERED,COMPLETED,BLOCKED,FAILED,CANCELLED }
    public static final class Shipment {
        private final UUID id,creator,sourceWarehouse,destinationWarehouse,source,finalPoint;
        private final OwnerRef owner;
        private final ItemStack type;
        private final int quantity;
        private final List<CargoRoutePlanner.Leg> route;
        private CompoundTag trip=new CompoundTag();
        private final CargoInfrastructure.Location receiver,inventory;
        private final Map<UUID,CompoundTag> parcels=new LinkedHashMap<>();
        private final List<String> history=new ArrayList<>();
        private Stage stage=Stage.REQUESTED;
        private int[] inspectionHopUnits;
        private boolean packagingClaimed;
        private boolean rejectedBeforeDispatch;
        private boolean cancellationRequested;
        private OwnerRef receiverOwner;
        private String problem="";
        private Stage lastAlert;
        private Shipment(UUID id,UUID creator,OwnerRef owner,UUID sourceWarehouse,UUID destinationWarehouse,UUID source,UUID finalPoint,ItemStack type,int quantity,List<CargoRoutePlanner.Leg> route,CargoInfrastructure.Location receiver,CargoInfrastructure.Location inventory){
            this.id=id;this.creator=creator;this.owner=owner;this.sourceWarehouse=sourceWarehouse;this.destinationWarehouse=destinationWarehouse;this.source=source;this.finalPoint=finalPoint;this.type=type.copyWithCount(1);this.quantity=quantity;this.route=List.copyOf(route);this.receiver=receiver;this.inventory=inventory;
        }
        public UUID id(){return id;} public UUID creator(){return creator;} public OwnerRef owner(){return owner;}
        public UUID sourceWarehouse(){return sourceWarehouse;} public UUID destinationWarehouse(){return destinationWarehouse;}
        public UUID source(){return source;} public UUID finalPoint(){return finalPoint;}
        public ItemStack type(){return type.copy();} public int quantity(){return quantity;} public List<CargoRoutePlanner.Leg> route(){return route;}
        public CompoundTag trip(){return trip.copy();}
        // Hot router checks must not copy all route geometry, charge records and return paths.
        boolean fleet() { return trip.getBoolean("Fleet"); }
        UUID fleetTrain() { return trip.getUUID("Train"); }
        OwnerRef fleetCarrier() { return OwnerRef.load(trip.getCompound("Carrier")); }
        boolean matchesItem(ItemStack item) { return ItemStack.isSameItemSameComponents(type,item); }
        public boolean pickup(){return trip.getBoolean("Pickup");}
        CargoInfrastructure.Location counter() { return pickup() ? inventory : null; }
        /** Unloaded stops cannot be inspected. Never load a remote chunk to dispatch a parcel. */
        boolean receiverIntact(MinecraftServer server) {
            var destination = CargoWarehouseRegistry.get(server).find(destinationWarehouse).orElse(null);
            if (destination == null || !receiver.equals(destination.receiver())) return false;
            var level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, receiver.dimension()));
            if (level == null) return false;
            if (!level.hasChunkAt(receiver.pos()) || !level.hasChunkAt(inventory.pos())) return true;
            return inventory.equals(CargoWarehouseRegistry.receivingInventory(server, destination))
                    && pickup() == CargoWarehouseRegistry.isPickup(server, inventory);
        }
        public boolean packagingClaimed(){return packagingClaimed;}
        boolean recordedReceiverOwner() { return receiverOwner != null; }
        boolean pendingPhysicalEvidence() {
            return parcels.values().stream().anyMatch(p -> !p.getBoolean("Delivered") && !p.getBoolean("Recovered")
                    && (p.getBoolean("UnpackUnconfirmed") || p.hasUUID("RecoveryPlayer")));
        }
        boolean closedBeforeDispatch() {
            if (packagingClaimed || !parcels.isEmpty()) return false;
            if (stage == Stage.CANCELLED) return true;
            if (stage != Stage.BLOCKED) return false;
            // Older worlds stored the reason alone. Only these reasons were exclusive to preflight.
            return rejectedBeforeDispatch || switch (problem) {
                case "Warehouse ownership changed before packaging", "master_import_reconciliation_required",
                     "master_buffer_unavailable", "master_import_receipt_missing" -> true;
                default -> false;
            };
        }
        public int parcelCount(){return parcels.size();}
        public boolean cancellationRequested(){return cancellationRequested;}
        public Stage stage(){return stage;} public String problem(){return problem;} public List<String> history(){return List.copyOf(history);}
        public List<CompoundTag> parcelPositions() {
            return parcelPositions(parcels.size());
        }
        List<CompoundTag> parcelPositions(int limit) {
            return parcels.values().stream().limit(Math.max(0,limit)).map(Shipment::observation).toList();
        }
        private static CompoundTag observation(CompoundTag parcel) {
            var result = new CompoundTag();
            result.putUUID("Id", parcel.getUUID("Id"));
            if (!parcel.getBoolean("Delivered") && !parcel.getBoolean("Recovered") && parcel.contains("Location")) result.put("Location", parcel.getCompound("Location").copy());
            if (parcel.hasUUID("Train") && parcel.hasUUID("BoardStation")) result.putUUID("Train", parcel.getUUID("Train"));
            result.putString("Status", parcel.getString("Status"));
            for (String key : List.of("Point","ObservedStation","ObservedAt","Observation")) {
                if (parcel.contains(key)) result.put(key,parcel.get(key).copy());
            }
            if (!result.contains("Observation")) result.putString("Observation",parcel.getBoolean("Delivered")?"DELIVERED":
                    parcel.hasUUID("BoardStation")?"IN_TRANSIT":parcel.getString("Status"));
            return result;
        }
        int inspectionUnits(int hop) {
            if(inspectionHopUnits==null) {
                inspectionHopUnits=new int[Math.min(32,route.size())];
                for(var p:parcels.values()) for(int h:p.getIntArray("Hops")) {
                    if(h>=0 && h<inspectionHopUnits.length) inspectionHopUnits[h]+=p.getInt("Units");
                }
            }
            return inspectionHopUnits[hop];
        }
        CompoundTag latestObservation() {
            UUID latest=null;
            long newest=-1;
            for(var entry:parcels.entrySet()) {
                long time=entry.getValue().getLong("ObservedAt");
                if(time>newest) {newest=time;latest=entry.getKey();}
            }
            // With several undated legacy parcels the order of their observations is unknown.
            return latest==null || newest==0 && parcels.size()!=1 ? new CompoundTag() : navigationObservation(latest);
        }
        public CompoundTag navigationObservation(UUID id) {
            var parcel = parcels.get(id);
            if (parcel == null) return new CompoundTag();
            var result = observation(parcel);
            int total = trip.getBoolean("Fleet") ? 1 : route.size();
            int done = (int)Arrays.stream(parcel.getIntArray("Hops")).filter(i -> i >= 0 && i < total).distinct().count();
            result.putInt("NextLeg",ShipmentInspection.nextLeg(parcel.getIntArray("Hops"),total));
            result.putInt("TotalLegs", total);
            result.putInt("CompletedLegs", done);
            return result;
        }
        public boolean receivingOwnerValid(MinecraftServer s){var destination=CargoWarehouseRegistry.get(s).find(destinationWarehouse).orElse(null);return receiverOwner!=null&&receiverOwner.available(s)&&destination!=null&&receiverOwner.equals(CargoWarehouseRegistry.access(s,destination).owner());}
        public int packaged(){return parcels.values().stream().mapToInt(p->p.getInt("Units")).sum();}
        public int delivered(){return parcels.values().stream().filter(p->p.getBoolean("Delivered")).mapToInt(p->p.getInt("Units")).sum();}
        public int recovered(){return parcels.values().stream().filter(p->p.getBoolean("Recovered")).mapToInt(p->p.getInt("Units")).sum();}
        public boolean cancellationResolved(){return cancellationRequested&&packaged()==quantity&&(long)delivered()+recovered()==quantity;}
        public int boardedUnits(UUID train,UUID station,int hop){return parcels.values().stream().filter(p->!p.getBoolean("Recovered")&&(Arrays.stream(p.getIntArray("Hops")).anyMatch(i->i==hop)||(p.hasUUID("Train")&&train.equals(p.getUUID("Train"))&&p.hasUUID("BoardStation")&&station.equals(p.getUUID("BoardStation"))))).mapToInt(p->p.getInt("Units")).sum();}
        public int hopUnits(int hop){return parcels.values().stream().filter(p->Arrays.stream(p.getIntArray("Hops")).anyMatch(i->i==hop)).mapToInt(p->p.getInt("Units")).sum();}
        public boolean physicalComplete(){return stage!=Stage.FAILED&&stage!=Stage.BLOCKED&&stage!=Stage.CANCELLED&&delivered()==quantity&&packaged()==quantity;}
        public boolean canCancel(CargoCommerceBook.Order order,boolean payerManages){return ShipmentCancellation.allowed(order,stage,packagingClaimed,parcels.size(),payerManages);}
        public boolean hopComplete(int hop){return physicalComplete()&&parcels.values().stream().allMatch(p->Arrays.stream(p.getIntArray("Hops")).anyMatch(i->i==hop));}
    }
    private CompoundTag unavailableData;
    private RuntimeException loadFailure;
    private final LinkedHashMap<UUID,Shipment> entries=new LinkedHashMap<>();
    /** Derived from the durable stage. Retain the complete journal for receipts, history and replay checks. */
    private final Map<UUID,Shipment> active=new LinkedHashMap<>();
    private final Collection<Shipment> activeView=Collections.unmodifiableCollection(active.values());
    Collection<Shipment> active() { return activeView; }
    private void indexStage(Shipment shipment) {
        if (ShipmentLocks.active(shipment.stage)) active.put(shipment.id,shipment);
        else active.remove(shipment.id);
    }
    private final Map<UUID,UUID> parcelShipments=new HashMap<>();
    public static CargoShipmentRegistry get(MinecraftServer s){if(!s.isSameThread())throw new IllegalStateException("Server thread");return fromStorage(s.overworld().getDataStorage(),() -> CargoCheckpoint.dataFile(s,DATA_NAME));}
    static CargoShipmentRegistry fromStorage(DimensionDataStorage storage,java.util.function.Supplier<java.nio.file.Path> file){
        var data=storage.computeIfAbsent(new Factory<>(() -> {
            CargoCheckpoint.requireNewFile(file.get());
            return new CargoShipmentRegistry();
        },CargoShipmentRegistry::loadForStorage,null),DATA_NAME);
        if(data.loadFailure!=null)throw new IllegalStateException("Cargo shipment data unavailable; original NBT retained",data.loadFailure);
        return data;
    }
    private static CargoShipmentRegistry loadForStorage(CompoundTag root,HolderLookup.Provider lookup){
        try{return load(root,lookup);}catch(RuntimeException invalid){var data=new CargoShipmentRegistry();data.unavailableData=root.copy();data.loadFailure=invalid;return data;}
    }
    public List<Shipment> all(){return List.copyOf(entries.values());}
    Collection<Shipment> recentMapShipments(int limit) {
        return entries.sequencedValues().reversed().stream().limit(limit).toList();
    }
    public Optional<Shipment> find(UUID id){return Optional.ofNullable(entries.get(id));}
    public Optional<Shipment> forParcel(UUID parcel) { return find(parcelShipments.get(parcel)); }
    /** Local parcels still require the observed box, exact contents, router arrival and frozen receiver. */
    public boolean pickupArrival(MinecraftServer server, Shipment shipment, UUID parcel, ItemStack box,
                                 net.minecraft.resources.ResourceLocation dimension, net.minecraft.core.BlockPos target, net.minecraft.core.BlockPos packager) {
        boolean local = shipment.source.equals(shipment.finalPoint) && shipment.route.isEmpty();
        return shipment.pickup() && (local || shipment.trip.getBoolean("Fleet"))
                && acceptsDelivery(server, shipment, parcel, box, dimension, target, packager);
    }

    public boolean acceptsDelivery(MinecraftServer server, Shipment shipment, UUID parcel, ItemStack box,
                                   net.minecraft.resources.ResourceLocation dimension, net.minecraft.core.BlockPos target,
                                   net.minecraft.core.BlockPos packager) {
        var observed = shipment.parcels.get(parcel);
        var address = CargoAddress.parse(PackageItem.getAddress(box)).orElse(null);
        var order = com.example.examplemod.economy.EconomyManager.get(server.overworld()).cargo().order(shipment.id).orElse(null);
        if (order == null || order.state() != CargoCommerceBook.State.ATTEMPTED
                && order.state() != CargoCommerceBook.State.CANCELLING) return false;
        int legs = shipment.trip.getBoolean("Fleet") ? 1 : shipment.route.size();
        if (observed == null) return false;
        var hops = observed.getIntArray("Hops");
        for (int leg = 0; leg < legs; leg++) {
            if (!org.apache.commons.lang3.ArrayUtils.contains(hops, leg)) return false;
        }
        return shipment.stage != Stage.COMPLETED && shipment.stage != Stage.CANCELLED
                && shipment.stage != Stage.BLOCKED && shipment.stage != Stage.FAILED
                && !observed.getBoolean("Recovered") && !observed.getBoolean("Delivered") && !observed.getBoolean("UnpackUnconfirmed")
                && !observed.hasUUID("RecoveryPlayer")
                && "ARRIVED".equals(observed.getString("Status"))
                && address != null && shipment.id.equals(address.shipment()) && shipment.finalPoint.equals(address.finalPoint())
                && shipment.inventory.dimension().equals(dimension) && shipment.inventory.pos().equals(target)
                && shipment.receiver.dimension().equals(dimension) && shipment.receiver.pos().equals(packager)
                && shipment.receivingOwnerValid(server)
                && box.getCount() == 1 && PackageItem.getContents(box).serializeNBT(server.registryAccess())
                        .equals(observed.getCompound("Contents"));
    }
    public int incomingAt(UUID buyer, net.minecraft.resources.ResourceLocation dimension, net.minecraft.core.BlockPos pos) {
        int count=0;
        for(var sh:active.values()){
            if(sh.pickup() && sh.creator.equals(buyer) && sh.inventory.dimension().equals(dimension)
                    && sh.inventory.pos().equals(pos) && ShipmentLocks.active(sh.stage)
                    && !sh.cancellationRequested && sh.delivered()<sh.quantity) count++;
        }
        return count;
    }

    public boolean hasActivePickup(net.minecraft.resources.ResourceLocation dimension, net.minecraft.core.BlockPos pos) {
        return active.values().stream().anyMatch(shipment -> shipment.pickup()
                && ShipmentLocks.active(shipment.stage) && shipment.inventory.dimension().equals(dimension)
                && shipment.inventory.pos().equals(pos));
    }

    public void unpackUnconfirmed(Shipment shipment, UUID parcel) {
        shipment.parcels.get(parcel).putBoolean("UnpackUnconfirmed", true);
        blocked(shipment.id(), "unpack_unconfirmed");
    }

    public void beforeUnpack(MinecraftServer server, Shipment shipment, UUID parcel) throws java.io.IOException {
        shipment.parcels.get(parcel).putBoolean("UnpackUnconfirmed", true);
        setDirty();
        CargoCheckpoint.write(server, DATA_NAME, this);
    }

    public void unpackResolved(Shipment shipment, UUID parcel) {
        shipment.parcels.get(parcel).remove("UnpackUnconfirmed");
        setDirty();
    }
    public boolean inUse(String kind,UUID id){return active.values().stream().anyMatch(shipment->ShipmentLocks.blocks(shipment.stage,kind,id,new ShipmentLocks.References(shipment.sourceWarehouse,shipment.destinationWarehouse,shipment.source,shipment.finalPoint,shipment.route)));}
    public void requireUnused(String kind,UUID id){if(inUse(kind,id))throw new IllegalArgumentException("shipment_in_use");}
    public boolean claimPackaging(UUID id){var shipment=entries.get(id);if(shipment==null||shipment.cancellationRequested||shipment.packagingClaimed||shipment.stage!=Stage.REQUESTED)return false;
        shipment.packagingClaimed=true;setDirty();return true;}
    /** Called on the server thread after the same order was refunded. No physical goods are touched. */
    public void cancelled(UUID id) {
        var shipment = entries.get(id);
        if (shipment == null || shipment.packagingClaimed || !shipment.parcels.isEmpty()
                || (shipment.stage != Stage.REQUESTED && !shipment.closedBeforeDispatch())) {
            throw new IllegalArgumentException("shipment_not_cancellable");
        }
        if (shipment.stage == Stage.CANCELLED) return;
        shipment.cancellationRequested = true;
        shipment.stage = Stage.CANCELLED;
        shipment.problem = "";
        event(shipment, "CANCELLED");
    }
    public void requestCancellation(UUID id){var shipment=entries.get(id);if(shipment==null)throw new IllegalArgumentException("Unknown shipment");if(!shipment.cancellationRequested){shipment.cancellationRequested=true;event(shipment,"CANCELLATION_REQUESTED");}}
    public void cancellationCompleted(UUID id){var shipment=entries.get(id);if(shipment==null||!shipment.cancellationResolved())throw new IllegalArgumentException("Physical cargo unresolved");shipment.stage=Stage.CANCELLED;shipment.problem="";event(shipment,"CANCELLED");}
    public boolean recoveredParcel(UUID parcel){var id=parcelShipments.get(parcel);var shipment=id==null?null:entries.get(id);return shipment!=null&&shipment.parcels.get(parcel).getBoolean("Recovered");}
    /** Validates an actual held box against frozen contents before inventory replacement. */
    CompoundTag recoverableParcel(MinecraftServer server,UUID shipmentId,UUID parcel,ItemStack box){
        var shipment=entries.get(shipmentId);var p=shipment==null?null:shipment.parcels.get(parcel);
        if(shipment==null||!shipment.cancellationRequested||p==null||p.getBoolean("Delivered")||p.getBoolean("Recovered")||p.getBoolean("UnpackUnconfirmed")||p.hasUUID("RecoveryPlayer")
                ||!CargoDeliveryReceipts.get(server).mayTransfer(parcel)||!p.getCompound("Contents").equals(PackageItem.getContents(box).serializeNBT(server.registryAccess())))return null;
        return p.copy();
    }
    void beforeRecovery(MinecraftServer server, Shipment shipment, UUID parcel, UUID player) throws java.io.IOException {
        var evidence = shipment.parcels.get(parcel);
        evidence.putUUID("RecoveryPlayer", player);
        setDirty();
        try {
            CargoCheckpoint.write(server, DATA_NAME, this);
        } catch (java.io.IOException failure) {
            evidence.remove("RecoveryPlayer");
            throw failure;
        }
    }

    void finishRecovery(net.minecraft.server.level.ServerPlayer player, Shipment shipment, UUID parcel) throws java.io.IOException {
        CargoCheckpoint.savePlayerProof(player, parcel);
        var evidence = shipment.parcels.get(parcel);
        var pending = evidence.copy();
        recovered(shipment.id, parcel);
        evidence.remove("RecoveryPlayer");
        try {
            CargoCheckpoint.write(player.getServer(), DATA_NAME, this);
        } catch (java.io.IOException failure) {
            shipment.parcels.put(parcel, pending);
            setDirty();
            throw failure;
        }
        CargoCheckpoint.playerProofs(player).remove(parcel.toString());
    }
    void recovered(UUID shipmentId,UUID parcel){var shipment=entries.get(shipmentId);var p=shipment.parcels.get(parcel);p.putBoolean("Recovered",true);p.putString("Status","RECOVERED");p.putString("Observation","RECOVERED");p.putLong("ObservedAt",System.currentTimeMillis());p.remove("Train");p.remove("BoardStation");p.remove("Location");event(shipment,"RECOVERED "+shipment.recovered()+"/"+shipment.quantity);}
    public Shipment create(MinecraftServer server,UUID id,UUID creator,OwnerRef owner,CargoWarehouseRegistry.Warehouse source,CargoWarehouseRegistry.Warehouse destination,ItemStack type,int count,CargoRoutePlanner.Route route){
        var inventory=CargoWarehouseRegistry.receivingInventory(server,destination);
        if(entries.containsKey(id)||count<1||count>CargoTickerBlockEntity.MAX_REQUEST_COUNT||type.isEmpty()||source.id().equals(destination.id())||inventory==null||destination.receiver()==null)throw new IllegalArgumentException("Invalid shipment or receiving Packager unavailable");
        var value=new Shipment(id,creator,owner,source.id(),destination.id(),source.point(),destination.point(),type,count,route.legs(),destination.receiver(),inventory);value.trip=route.trip();value.receiverOwner=CargoWarehouseRegistry.access(server,destination).owner();entries.put(id,value);event(value,"REQUESTED");return value;
    }
    public void blocked(UUID id,String reason){var value=entries.get(id);if(value==null)return;value.stage=Stage.BLOCKED;value.problem=reason;event(value,"BLOCKED: "+reason);}
    /** Older charter ticks recorded a wreck as a dispatch failure. Only a witnessed repair of
     * the assigned train can reach here. Never retry a native request or release an escrow. */
    boolean resumeCharter(Shipment shipment, CargoCommerceBook.State state) {
        if (entries.get(shipment.id)!=shipment || shipment.stage!=Stage.BLOCKED || shipment.fleet()
                || !"charter_dispatch_blocked".equals(shipment.problem) || shipment.rejectedBeforeDispatch
                || shipment.cancellationRequested || shipment.pendingPhysicalEvidence()) return false;
        if (state==CargoCommerceBook.State.HELD && !shipment.packagingClaimed && shipment.parcels.isEmpty()) {
            shipment.stage=Stage.REQUESTED;
        } else if (state==CargoCommerceBook.State.ATTEMPTED && !shipment.parcels.isEmpty()) {
            shipment.stage=shipment.parcels.values().stream().anyMatch(p -> p.hasUUID("Train"))
                    ? Stage.IN_TRANSIT : Stage.PACKAGED;
        } else return false;
        shipment.problem="";
        event(shipment,"CHARTER_RERAILED");
        return true;
    }
    void rejectBeforeDispatch(Shipment shipment, String reason) {
        if (shipment.stage == Stage.REQUESTED && !shipment.packagingClaimed && shipment.parcels.isEmpty()) {
            shipment.rejectedBeforeDispatch = true;
        }
        blocked(shipment.id, reason);
    }
    public void failed(UUID id,String reason){var value=entries.get(id);if(value==null)return;value.stage=Stage.FAILED;value.problem=reason;event(value,"FAILED: "+reason);}
    public void completed(UUID id){var value=entries.get(id);if(value!=null&&value.physicalComplete()&&value.stage!=Stage.COMPLETED){value.stage=Stage.COMPLETED;event(value,"COMPLETED");}}
    final CargoAlerts alerts = new CargoAlerts();
    private void event(Shipment value,String text){
        indexStage(value);
        if (value.stage != Stage.COMPLETED && value.stage != value.lastAlert) {
            value.lastAlert = value.stage;
            alerts.changed(value);
        }
        if(value.history.isEmpty()||!value.history.getLast().equals(text)){
            value.history.add(text);
            if(value.history.size()>64)value.history.removeFirst();
        }
        setDirty();
    }
    /** Called only for the actual Router slot, after stamping and state transitions. */
    public static void observe(MinecraftServer server,UUID point,CargoInfrastructure.Location location,ItemStack stack,CargoTransshipment.Status status){
        if(point==null||stack.getCount()!=1||!PackageItem.isPackage(stack))return;
        var address=CargoAddress.parse(PackageItem.getAddress(stack)).orElse(null);var parcel=CargoParcelIdentity.id(stack).orElse(null);
        if(address==null||address.shipment()==null||parcel==null)return;var data=get(server);var shipment=data.entries.get(address.shipment());
        if(shipment==null||shipment.stage==Stage.COMPLETED||shipment.stage==Stage.FAILED&&!shipment.cancellationRequested||shipment.stage==Stage.CANCELLED||!shipment.finalPoint.equals(address.finalPoint()))return;
        var current=shipment.parcels.get(parcel);
        if(current!=null && (current.getBoolean("Recovered") || current.getBoolean("Delivered"))) return;
        var inventory=PackageItem.getContents(stack);
        CompoundTag contents=inventory.serializeNBT(server.registryAccess());
        if(current==null){
            if(!point.equals(shipment.source)||data.parcelShipments.containsKey(parcel)){data.blocked(shipment.id,"Unexpected first parcel observation");return;}
            int units=0;for(int slot=0;slot<inventory.getSlots();slot++){var item=inventory.getStackInSlot(slot);if(!item.isEmpty()&&!ItemStack.isSameItemSameComponents(item,shipment.type)){data.blocked(shipment.id,"Unexpected parcel contents");return;}units+=item.getCount();}
            if(units<=0||shipment.packaged()+units>shipment.quantity){data.blocked(shipment.id,"Physical quantity mismatch");return;}
            current=new CompoundTag();current.putUUID("Id",parcel);current.put("Contents",contents);current.putInt("Units",units);current.putIntArray("Hops",new int[0]);shipment.parcels.put(parcel,current);data.parcelShipments.put(parcel,shipment.id);shipment.stage=Stage.PACKAGED;data.event(shipment,"PACKAGED "+shipment.packaged()+"/"+shipment.quantity);
        }else if(!contents.equals(current.getCompound("Contents"))){data.failed(shipment.id,"Parcel contents changed");return;}
        var previousLocation=current.getCompound("Location");
        boolean changedLocation=current.hasUUID("ObservedStation") || !previousLocation.contains("Pos")
                || previousLocation.getLong("Pos")!=location.pos().asLong()
                || !previousLocation.getString("Dimension").equals(location.dimension().toString());
        if(changedLocation || !current.hasUUID("Point") || !current.getUUID("Point").equals(point) || !current.getString("Status").equals(status.name())){
            current.putUUID("Point",point);current.put("Location",location.save());current.putString("Status",status.name());
            current.remove("ObservedStation"); current.putLong("ObservedAt",System.currentTimeMillis());
            current.putString("Observation",status.name());
            if(shipment.stage!=Stage.BLOCKED){shipment.stage=status==CargoTransshipment.Status.ARRIVED?Stage.ARRIVED:point.equals(shipment.source)?Stage.PACKAGED:Stage.TRANSSHIPMENT;}data.event(shipment,status+" "+CargoPointRegistry.find(server,point).map(CargoPointRegistry.Point::name).orElse("MISSING"));}
    }
    /** Post-insertion source clearing in native mail transfer proves actual boarding/alighting. */
    public static void mailTransfer(MinecraftServer server,ItemStack stack,GlobalStation station,Train train,boolean boarding){
        if(server==null||train==null||stack.isEmpty())return;var parcel=CargoParcelIdentity.id(stack).orElse(null);if(parcel==null)return;
        var data=get(server);var shipId=data.parcelShipments.get(parcel);var shipment=shipId==null?null:data.entries.get(shipId);if(shipment==null||shipment.stage==Stage.CANCELLED)return;var p=shipment.parcels.get(parcel);if(p.getBoolean("Recovered")||p.getBoolean("Delivered"))return;
        if(boarding){
            if(p.hasUUID("BoardStation") && station.id.equals(p.getUUID("BoardStation")) && p.hasUUID("Train") && train.id.equals(p.getUUID("Train"))) return;
            recordStation(p,station,"IN_TRANSIT");
            p.putUUID("BoardStation",station.id);p.putUUID("Train",train.id);if(shipment.stage!=Stage.BLOCKED)shipment.stage=Stage.IN_TRANSIT;data.event(shipment,"IN_TRANSIT "+train.name.getString());}
        else if(p.hasUUID("Train")&&train.id.equals(p.getUUID("Train"))&&p.hasUUID("BoardStation")){
            var completed=new TreeSet<Integer>();for(int h:p.getIntArray("Hops"))completed.add(h);
            if(shipment.trip.getBoolean("Fleet")&&shipment.trip.getUUID("Train").equals(train.id)&&shipment.trip.getUUID("SourceStation").equals(p.getUUID("BoardStation"))&&shipment.trip.getUUID("DestinationStation").equals(station.id)&&PublicFleetRegistry.get(server).assigned(shipment.id,train.id))completed.add(0);
            for(int i=0;i<shipment.route.size();i++){var leg=shipment.route.get(i);var line=CargoLineRegistry.get(server).find(leg.line()).orElse(null);if(line==null||!line.trains().contains(train.id))continue;
                var order=com.example.examplemod.economy.EconomyManager.get(server.overworld()).cargo().order(shipment.id).orElse(null);
                int index=i;if(order!=null&&order.fees().stream().anyMatch(f->f.hop()==index&&!f.recipient().equals(CargoLineRegistry.access(server,line).owner())))continue;
                for(int j=0;j<line.stops().size()-1;j++)if(line.stops().get(j).point().equals(leg.from())&&line.stops().get(j+1).point().equals(leg.next())&&line.stops().get(j).station().equals(p.getUUID("BoardStation"))&&line.stops().get(j+1).station().equals(station.id))completed.add(i);}
            shipment.inspectionHopUnits=null;
            p.putIntArray("Hops",completed.stream().mapToInt(Integer::intValue).toArray());p.remove("BoardStation");recordStation(p,station,"UNLOADED");data.event(shipment,"UNLOADED "+station.name);}
        data.setDirty();
    }
    private static void recordStation(CompoundTag parcel,GlobalStation station,String observation) {
        parcel.putUUID("ObservedStation",station.id);
        parcel.putString("Observation",observation);
        parcel.putLong("ObservedAt",System.currentTimeMillis());
        parcel.put("Location",new CargoInfrastructure.Location(station.getBlockEntityDimension().location(),station.getBlockEntityPos()).save());
    }
    /** Can safely be repeated after restart; UUID receipts are credited only to the frozen receiving equipment. */
    public void reconcile(MinecraftServer server) {
        var receipts = CargoDeliveryReceipts.get(server);
        if (!receipts.available()) return;
        for (var shipment : active.values()) {
            if (shipment.stage == Stage.COMPLETED || shipment.stage == Stage.CANCELLED
                    || shipment.stage == Stage.FAILED && !shipment.cancellationRequested) continue;
            for (var entry : shipment.parcels.entrySet()) {
                UUID parcel = entry.getKey();
                var state = entry.getValue();
                if (state.getBoolean("Delivered") || state.getBoolean("Recovered")) continue;
                if (state.hasUUID("RecoveryPlayer")) {
                    if (server.overworld().getGameTime() % 200 != 0) continue;
                    var player = server.getPlayerList().getPlayer(state.getUUID("RecoveryPlayer"));
                    if (player != null && CargoCheckpoint.playerProofs(player).getBoolean(parcel.toString())) {
                        try {
                            finishRecovery(player, shipment, parcel);
                        } catch (java.io.IOException failed) {
                            com.mojang.logging.LogUtils.getLogger().warn("Recovery of parcel {} awaits a player save", parcel, failed);
                        }
                    }
                    continue;
                }
                var receipt = receipts.receipt(parcel).orElse(null);
                if (receipt == null || !shipment.finalPoint.equals(receipt.finalPoint())
                        || !shipment.inventory.dimension().equals(receipt.dimension())
                        || !shipment.inventory.pos().equals(receipt.inventory())
                        || !shipment.receiver.pos().equals(receipt.packager())) continue;
                state.remove("UnpackUnconfirmed");
                state.putBoolean("Delivered", true);
                state.putString("Observation", "DELIVERED");
                state.putLong("ObservedAt", System.currentTimeMillis());
                event(shipment, "DELIVERED " + shipment.delivered() + "/" + shipment.quantity);
            }
            if (shipment.stage == Stage.DELIVERED || !shipment.physicalComplete()) continue;
            if (!shipment.receivingOwnerValid(server)) {
                blocked(shipment.id, "Receiving warehouse ownership changed");
                continue;
            }
            shipment.stage = Stage.DELIVERED;
            event(shipment, "DELIVERED");
        }
    }
    public static CargoShipmentRegistry load(CompoundTag root,HolderLookup.Provider lookup){if(root.getInt("Version")<1||root.getInt("Version")>3)throw new IllegalArgumentException("Shipment version");var data=new CargoShipmentRegistry();for(Tag raw:root.getList("Entries",10)){var t=(CompoundTag)raw;var route=new ArrayList<CargoRoutePlanner.Leg>();for(Tag value:t.getList("Route",10)){var v=(CompoundTag)value;route.add(new CargoRoutePlanner.Leg(v.getUUID("Line"),v.getUUID("From"),v.getUUID("Next"),v.getUUID("Train"),v.getLong("Tariff")));}
        var shipment=new Shipment(t.getUUID("Id"),t.getUUID("Creator"),OwnerRef.load(t.getCompound("Owner")),t.getUUID("SourceWarehouse"),t.getUUID("DestinationWarehouse"),t.getUUID("Source"),t.getUUID("Final"),ItemStack.parseOptional(lookup,t.getCompound("Item")),t.getInt("Quantity"),route,CargoInfrastructure.Location.load(t.getCompound("Receiver")),CargoInfrastructure.Location.load(t.getCompound("Inventory")));shipment.trip=t.getCompound("Trip").copy();shipment.receiverOwner=t.contains("ReceiverOwner")?OwnerRef.load(t.getCompound("ReceiverOwner")):null;shipment.packagingClaimed=t.getBoolean("PackagingClaimed");shipment.rejectedBeforeDispatch=t.getBoolean("RejectedBeforeDispatch");shipment.cancellationRequested=t.getBoolean("CancellationRequested");shipment.stage=Stage.valueOf(t.getString("Stage"));shipment.problem=t.getString("Problem");for(Tag value:t.getList("History",8))shipment.history.add(value.getAsString());for(Tag value:t.getList("Parcels",10)){var parcel=((CompoundTag)value).copy();UUID id=parcel.getUUID("Id");if(shipment.parcels.putIfAbsent(id,parcel)!=null||data.parcelShipments.putIfAbsent(id,shipment.id)!=null)throw new IllegalArgumentException("Duplicate physical parcel");}if(data.entries.putIfAbsent(shipment.id,shipment)!=null)throw new IllegalArgumentException("Duplicate shipment");
        data.indexStage(shipment);
    }
    return data;
    }
    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        return saveEntries(root, lookup, false);
    }

    @Override protected java.util.function.Supplier<CompoundTag> diskSnapshot(HolderLookup.Provider lookup) {
        var data = saveEntries(new CompoundTag(), lookup, true);
        return () -> data;
    }

    private CompoundTag saveEntries(CompoundTag root, HolderLookup.Provider lookup, boolean forDisk) {
        if (unavailableData != null) return unavailableData.copy();
        root.putInt("Version", 3);
        var list = new ListTag(entries.size());
        for (var shipment : entries.values()) {
            var t = new CompoundTag();
            t.putUUID("Id", shipment.id);
            t.putUUID("Creator", shipment.creator);
            t.put("Owner", shipment.owner.save());
            t.putUUID("SourceWarehouse", shipment.sourceWarehouse);
            t.putUUID("DestinationWarehouse", shipment.destinationWarehouse);
            t.putUUID("Source", shipment.source);
            t.putUUID("Final", shipment.finalPoint);
            // Trip is privately owned and never edited after assignment. Public snapshots still
            // copy it. Parcels, on the other hand, can change as soon as the checkpoint returns.
            t.put("Trip", forDisk ? shipment.trip : shipment.trip.copy());
            var item = shipment.type.save(lookup);
            t.put("Item", forDisk ? item.copy() : item);
            t.putInt("Quantity", shipment.quantity);
            t.put("Receiver", shipment.receiver.save());
            t.put("Inventory", shipment.inventory.save());
            if (shipment.receiverOwner != null) t.put("ReceiverOwner", shipment.receiverOwner.save());
            t.putBoolean("PackagingClaimed", shipment.packagingClaimed);
            if (shipment.rejectedBeforeDispatch) t.putBoolean("RejectedBeforeDispatch", true);
            t.putBoolean("CancellationRequested", shipment.cancellationRequested);
            t.putString("Stage", shipment.stage.name());
            t.putString("Problem", shipment.problem);
            var history = new ListTag();
            for (String event : shipment.history) history.add(StringTag.valueOf(event));
            t.put("History", history);
            var parcels = new ListTag();
            for (var parcel : shipment.parcels.values()) parcels.add(parcel.copy());
            t.put("Parcels", parcels);
            var route = new ListTag();
            for (var leg : shipment.route) {
                var v = new CompoundTag();
                v.putUUID("Line", leg.line());
                v.putUUID("From", leg.from());
                v.putUUID("Next", leg.next());
                v.putUUID("Train", leg.train());
                v.putLong("Tariff", leg.tariff());
                route.add(v);
            }
            t.put("Route", route);
            list.add(t);
        }
        root.put("Entries", list);
        return root;
    }
}
