package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.CargoPointRegistry;
import com.example.examplemod.cargo.CargoTrainRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
import java.util.function.Predicate;

/** Read model for the map. Observations are physical handoffs; a route describes a plan. */
public final class ShipmentInspection {
    private ShipmentInspection() {}

    public static boolean permits(ServerPlayer actor, CargoShipmentRegistry.Shipment shipment) {
        if(shipment==null) return false;
        var server=actor.getServer();
        UUID viewer=actor.getUUID();
        return actor.hasPermissions(2) || shipment.creator().equals(viewer) || shipment.owner().operates(server,viewer)
                || CargoWarehouseRegistry.get(server).find(shipment.sourceWarehouse())
                        .filter(w -> CargoWarehouseRegistry.access(server,w).owner().operates(server,viewer)).isPresent();
    }

    /** Resolve recorded coordinates against a currently authorized router or station. */
    public static CargoInfrastructure.Location location(ServerPlayer actor, CompoundTag observation, Predicate<UUID> visible) {
        if (!observation.contains("Location")) return null;
        var recorded=CargoInfrastructure.Location.load(observation.getCompound("Location"));
        var server=actor.getServer();
        if (observation.hasUUID("ObservedStation")) {
            UUID station=observation.getUUID("ObservedStation");
            UUID point=CargoLineRegistry.get(server).stations().get(station);
            if (point==null || !visible.test(point)) return null;
            var match=CargoRailConnections.station(server,station);
            return match!=null && recorded.dimension().equals(match.station().getBlockEntityDimension().location())
                    && recorded.pos().equals(match.station().getBlockEntityPos()) ? recorded : null;
        }
        if (!observation.hasUUID("Point")) return null;
        UUID id=observation.getUUID("Point");
        if (!visible.test(id)) return null;
        var point=CargoPointRegistry.find(server,id).orElse(null);
        return point!=null && point.routers().stream().anyMatch(r->r.dimension().equals(recorded.dimension())
                && r.pos().equals(recorded.pos())) ? recorded : null;
    }

    static boolean visibleLeg(CargoRoutePlanner.Leg leg, Set<UUID> points, Predicate<UUID> allowedLine) {
        return points.contains(leg.from()) && points.contains(leg.next()) && allowedLine.test(leg.line());
    }

    static boolean visibleLeg(ServerPlayer actor, CargoShipmentRegistry.Shipment shipment, CargoRoutePlanner.Leg leg,
                              Set<UUID> points, Predicate<UUID> allowedLine) {
        return visibleLeg(leg,points,id->allowsService(actor,shipment,leg,allowedLine));
    }

    private static boolean allowsService(ServerPlayer actor, CargoShipmentRegistry.Shipment shipment,
                                         CargoRoutePlanner.Leg leg, Predicate<UUID> allowedLine) {
        var trip=shipment.trip();
        return allowsService(trip,leg,allowedLine,train->{
            var server=actor.getServer();
            var registered=CargoTrainRegistry.find(server,train).orElse(null);
            if (registered==null || !CargoOwners.train(server,OwnerRef.player(actor.getUUID()),registered)) return false;
            var owner=CargoOwners.get(server).owner("train/"+train,registered.ownerId());
            return owner.save().equals(trip.getCompound("Carrier"));
        });
    }

    /** World fleet legs use the train ID instead of an entry in the legacy line registry. */
    static boolean allowsService(CompoundTag trip, CargoRoutePlanner.Leg leg, Predicate<UUID> line, Predicate<UUID> train) {
        if (!trip.getBoolean("Fleet")) return line.test(leg.line());
        return trip.hasUUID("Train") && leg.train().equals(leg.line()) && leg.train().equals(trip.getUUID("Train"))
                && train.test(leg.train());
    }

    /** Highlight only the next planned leg following a contiguous set of actual handoff receipts. */
    static int nextLeg(int[] completed,int count) {
        if (count<1 || count>32) return -1;
        var seen=new BitSet(count);
        for(int h:completed) if(h>=0 && h<count) seen.set(h);
        int next=seen.nextClearBit(0);
        return next<count?next:-1;
    }

    /** Legacy history stores mutable train and point names as plain text without an access identity. */
    static String historyLabel(String event) {
        int space=event.indexOf(' ');
        if(space<0) return event;
        String kind=event.substring(0,space);
        return switch(kind) {
            case "IN_TRANSIT","UNLOADED","WAITING_POINT","WAITING_ROUTE","WAITING_TRAIN","READY","ARRIVED","ORDINARY" -> kind;
            default -> event;
        };
    }
    static String waitReason(CargoShipmentRegistry.Stage stage,String observation,String recorded) {
        if (stage==CargoShipmentRegistry.Stage.BLOCKED || stage==CargoShipmentRegistry.Stage.FAILED) {
            return switch(recorded) {
                case "charter_dispatch_blocked" -> "dispatch";
                case "Receiving warehouse ownership changed","Warehouse ownership changed before packaging" -> "ownership";
                case "Physical quantity mismatch","Unexpected parcel contents","Parcel contents changed","Unexpected first parcel observation" -> "parcel";
                case "Create request interrupted; no automatic retry" -> "interrupted";
                case "NO_VALID_NEXT_POINT" -> "route";
                case "DENIED" -> "denied";
                case "INSUFFICIENT_STOCK" -> "stock";
                case "CREATE_REJECTED","INVALID_REQUEST" -> "rejected";
                case "master_import_reconciliation_required","master_buffer_unavailable" -> "reconcile";
                default -> "recorded_block";
            };
        }
        if (stage==CargoShipmentRegistry.Stage.DELIVERED) return "received";
        if (stage==CargoShipmentRegistry.Stage.COMPLETED || stage==CargoShipmentRegistry.Stage.CANCELLED) return "finished";
        return switch(observation) {
            case "WAITING_POINT" -> "point";
            case "WAITING_ROUTE" -> "route";
            case "WAITING_TRAIN" -> "train";
            default -> "unreported";
        };
    }

    static String reason(ServerPlayer actor, CargoShipmentRegistry.Shipment shipment, CompoundTag parcel, CargoCommerceBook.Order order) {
        var stage = shipment.stage();
        String observed = waitReason(stage, parcel.getString("Observation"), shipment.problem());
        if (stage == CargoShipmentRegistry.Stage.COMPLETED || stage == CargoShipmentRegistry.Stage.CANCELLED) return observed;
        if (order == null) return "order_missing";
        if (!com.example.examplemod.cargo.CargoDeliveryReceipts.get(actor.getServer()).available()) return "receipts_unavailable";
        if (shipment.pendingPhysicalEvidence() || "unpack_unconfirmed".equals(shipment.problem())) return "transfer_uncertain";
        if ("CHECKPOINT_FAILED".equals(shipment.problem())) return "checkpoint_failed";
        if (shipment.cancellationRequested() && com.example.examplemod.economy.EconomyManager.get(actor.serverLevel()).cargo().payoutBackupFailed())
            return "payout_backup";
        if (!shipment.recordedReceiverOwner()) return "legacy_receiver";
        if (shipment.cancellationRequested() && shipment.packagingClaimed() && shipment.packaged() < shipment.quantity())
            return "partial_unaccounted";
        if (shipment.cancellationRequested()) return "cancelling";
        if (stage == CargoShipmentRegistry.Stage.DELIVERED) return "received";
        if (!"unreported".equals(observed)) return observed;
        if (stage == CargoShipmentRegistry.Stage.ARRIVED) return "intake";
        if (stage == CargoShipmentRegistry.Stage.IN_TRANSIT) return "in_transit";
        if (stage != CargoShipmentRegistry.Stage.REQUESTED) return "transfer_check";
        if (shipment.packagingClaimed() || order.state() == CargoCommerceBook.State.ATTEMPTED) return "await_box";

        var server = actor.getServer();
        var source = CargoWarehouseRegistry.get(server).find(shipment.sourceWarehouse()).orElse(null);
        if (source != null && CargoWarehouseRegistry.permits(actor, source)) {
            var ticker = CargoWarehouseRegistry.ticker(server, source);
            if (ticker == null) return "source_unavailable";
            if (!CargoWarehouseRegistry.nativeAuthorized(server, source)) return "denied";
            if (ticker.behaviour.mayInteract(actor)
                    && ticker.shipmentStock(server, source.id(), shipment.id()) < shipment.quantity()) return "stock";
        }
        return "preparing";
    }

    static long ageSeconds(long observed,long now) {
        return observed>0 && now>=observed ? (now-observed)/1000 : -1;
    }

    static CompoundTag describe(ServerPlayer actor,CargoShipmentRegistry.Shipment shipment,CompoundTag parcel,
                                Set<UUID> visible, long now) {
        var result=new CompoundTag();
        result.putInt("Version",1);
        result.putUUID("Shipment",shipment.id());
        if (parcel.hasUUID("Id")) result.putUUID("Parcel",parcel.getUUID("Id"));
        result.putInt("Quantity",shipment.quantity());
        result.putInt("Packaged",shipment.packaged());
        result.putInt("Delivered",shipment.delivered());
        result.putString("Status",shipment.stage().name());
        var order = com.example.examplemod.economy.EconomyManager.get(actor.serverLevel()).cargo().order(shipment.id()).orElse(null);
        result.putString("Reason",reason(actor,shipment,parcel,order));
        result.putString("Observation",parcel.getString("Observation"));
        result.putLong("Age",ageSeconds(parcel.getLong("ObservedAt"),now));
        String from=endpoint(actor,visible,shipment.sourceWarehouse(),shipment.source());
        String to=endpoint(actor,visible,shipment.destinationWarehouse(),shipment.finalPoint());
        result.putString("Sender",from); result.putString("Recipient",to);
        var rows=new ListTag();
        var legs=shipment.route();
        for(int i=0;i<Math.min(32,legs.size());i++) {
            var leg=legs.get(i);
            if (!visibleLeg(actor,shipment,leg,visible,id->permitsLine(actor,id))) continue;
            var row=new CompoundTag();
            row.putString("From",name(actor,visible,leg.from()));
            row.putString("To",name(actor,visible,leg.next()));
            row.putInt("Units",shipment.inspectionUnits(i));
            rows.add(row);
        }
        result.put("Legs",rows);
        return result;
    }

    public static boolean mayShowProgress(ServerPlayer actor,CargoShipmentRegistry.Shipment shipment) {
        if (shipment.route().size()>32 || !CenterView.visiblePoint(actor,shipment.source())
                || !CenterView.visiblePoint(actor,shipment.finalPoint())) return false;
        for(var leg:shipment.route()) {
            if (!allowsService(actor,shipment,leg,id->permitsLine(actor,id))
                    || !CenterView.visiblePoint(actor,leg.from()) || !CenterView.visiblePoint(actor,leg.next())) return false;
        }
        return true;
    }

    static boolean permitsLine(ServerPlayer actor,UUID id) {
        var s=actor.getServer();
        var line=CargoLineRegistry.get(s).find(id).orElse(null);
        return line!=null && CargoOwners.permits(s,OwnerRef.player(actor.getUUID()),CargoLineRegistry.access(s,line));
    }
    private static String name(ServerPlayer actor,Set<UUID> visible,UUID id) {
        return visible.contains(id) ? CargoPointRegistry.find(actor.getServer(),id).map(CargoPointRegistry.Point::name).orElse("") : "";
    }
    private static String endpoint(ServerPlayer actor,Set<UUID> visible,UUID warehouse,UUID point) {
        String terminal=name(actor,visible,point);
        return CargoWarehouseRegistry.get(actor.getServer()).find(warehouse).filter(w->CargoWarehouseRegistry.permits(actor,w))
                .map(w->terminal.isBlank() || w.name().equals(terminal)? w.name() : w.name()+" / "+terminal).orElse(terminal);
    }
}
