package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/** Opt-in automatic routing supplements, rather than replaces, manual Router rules. */
public final class CargoNavigation {
    public record Dispatch(UUID train,OwnerRef carrier,OwnerRef customer,UUID line,UUID next) {}
    private CargoNavigation() {}
    public static boolean charterOrder(MinecraftServer server, CargoAddress address) {
        return address != null && address.shipment() != null && CargoShipmentRegistry.get(server).find(address.shipment())
                .filter(CargoShipmentRegistry.Shipment::fleet).isPresent();
    }

    public static Dispatch dispatch(MinecraftServer s,CargoRouterBlockEntity router,CargoAddress address){
        if(address==null||(!router.automaticRouting()&&!charterOrder(s,address)))return null;var point=router.pointId().orElse(null);if(point==null||point.equals(address.finalPoint()))return null;
        var shipment=address.shipment()==null?null:CargoShipmentRegistry.get(s).find(address.shipment()).orElse(null);
        if (!dispatchable(shipment, address)) return null;
        OwnerRef customer = shipment.owner();
        CargoRoutePlanner.Leg leg = null;
        for (var candidate : shipment.route()) {
            if (candidate.from().equals(point)) { leg = candidate; break; }
        }
        if (leg == null) return null;
        if (shipment.fleet()) {
            UUID train=shipment.fleetTrain();
            return PublicFleetRegistry.get(s).acceptsCargo(shipment.id(),train)
                    ? new Dispatch(train,shipment.fleetCarrier(),customer,train,leg.next()) : null;
        }
        var line=CargoLineRegistry.get(s).find(leg.line()).orElse(null);if(line==null)return null;
        var order=com.example.examplemod.economy.EconomyManager.get(s.overworld()).cargo().order(shipment.id()).orElse(null);
        var planned=leg;
        if(order!=null&&order.fees().stream().filter(f->f.line().equals(planned.line())).anyMatch(f->!f.recipient().equals(CargoLineRegistry.access(s,line).owner())))return null;
        UUID train;
        if (line.mode() == CargoLineRegistry.Mode.CHARTER) {
            // A spare train on this line has no dispatch schedule for this order.
            if (!CargoCharters.get(s).assigned(s, shipment, leg)) return null;
            train = leg.train();
        } else {
            train = CargoLineRegistry.get(s).availableTrain(s, line, customer, point, leg.next());
        }
        if (train == null) return null;
        return new Dispatch(train,CargoLineRegistry.access(s,line).owner(),customer,line.id(),leg.next());
    }

    private static boolean dispatchable(CargoShipmentRegistry.Shipment shipment, CargoAddress address) {
        return shipment != null && shipment.finalPoint().equals(address.finalPoint())
                && shipment.stage() != CargoShipmentRegistry.Stage.FAILED
                && shipment.stage() != CargoShipmentRegistry.Stage.COMPLETED
                && shipment.stage() != CargoShipmentRegistry.Stage.CANCELLED;
    }

    static Optional<CargoRoutePlanner.Leg> charterLeg(List<CargoRoutePlanner.Leg> route, UUID line, UUID train, UUID next) {
        return route.stream().filter(leg -> leg.line().equals(line) && leg.train().equals(train)
                && leg.next().equals(next)).findFirst();
    }

    public static boolean serviceAllowed(MinecraftServer s, UUID lineId, OwnerRef customer, OwnerRef carrier,
                                         UUID train, CargoAddress address) {
        if (address == null || address.shipment() == null) return false;
        var shipment = CargoShipmentRegistry.get(s).find(address.shipment()).orElse(null);
        if (!dispatchable(shipment, address) || !shipment.owner().equals(customer)) return false;
        if (shipment.fleet()) {
            // A train can take a second order from the same customer while an older box
            // still waits in a postbox. Only the exact active charter may board it.
            return lineId.equals(train) && shipment.fleetTrain().equals(train)
                    && shipment.fleetCarrier().equals(carrier) && address.finalPoint().equals(address.nextPoint())
                    && PublicFleetRegistry.get(s).acceptsCargo(shipment.id(), train);
        }
        var line = CargoLineRegistry.get(s).find(lineId).orElse(null);
        if (line == null || !line.enabled() || !line.trains().contains(train)
                || !CargoLineRegistry.access(s,line).owner().equals(carrier)
                || !CargoOwners.permits(s, customer, CargoLineRegistry.access(s,line))) return false;
        return line.mode() != CargoLineRegistry.Mode.CHARTER
                || charterLeg(shipment.route(), lineId, train, address.nextPoint())
                    .filter(leg -> CargoCharters.get(s).assigned(s, shipment, leg)).isPresent();
    }
}
