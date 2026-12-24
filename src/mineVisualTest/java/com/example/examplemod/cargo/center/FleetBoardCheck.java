package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.CargoTrainRegistry.AccessMode;
import com.example.examplemod.cargo.center.PublicFleetRegistry.Service;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.*;

/** Headless checks of the policy shared by browsing and dispatch, and the card-to-command defaults. */
public final class FleetBoardCheck {
    private static int checks;
    private static void require(boolean value,String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void verifyCharterRecovery() {
        var train = UUID.randomUUID();
        var shipment = UUID.randomUUID();
        var previous = UUID.randomUUID();
        var from = UUID.randomUUID();
        var next = UUID.randomUUID();
        var line = UUID.randomUUID();
        var route = List.of(new CargoRoutePlanner.Leg(line, from, next, train, 0));
        require(CargoNavigation.charterLeg(route, line, train, next).isPresent(), "assigned legacy charter leg");
        require(CargoNavigation.charterLeg(route, line, UUID.randomUUID(), next).isEmpty(), "spare train has no charter");
        require(CargoNavigation.charterLeg(route, line, train, from).isEmpty(), "wrong charter stop");
        require(CargoNavigation.charterLeg(route, UUID.randomUUID(), train, next).isEmpty(), "wrong charter line");

        var root = new CompoundTag();
        root.putInt("Version", 1);
        var job = new CompoundTag();
        job.putUUID("Train", train);
        job.putUUID("Shipment", shipment);
        job.putString("Phase", "LOADING");
        job.putString("Problem", "charter_not_ready");
        var jobs = new ListTag();
        jobs.add(job);
        root.put("Jobs", jobs);
        require(PublicFleetRegistry.resumeLoading(job) && !job.contains("Problem"), "valid loading clears temporary failure");
        require(!PublicFleetRegistry.resumeLoading(job), "healthy loading does not trigger a repeat save");
        var loading = PublicFleetRegistry.load(root, null);
        require(loading.acceptsCargo(shipment, train), "current charter loads");
        require(!loading.acceptsCargo(previous, train), "previous charter can't board the same train again");
        require(!loading.acceptsCargo(null, train), "missing shipment cannot inherit a charter");
        require(!loading.acceptsCargo(shipment, UUID.randomUUID()), "wrong train cannot inherit a charter");

        job.putString("Phase", "RETURN");
        job.putString("Problem", "fleet_carrier_payment_unavailable");
        require(!PublicFleetRegistry.resumeLoading(job) && job.contains("Problem"), "return payment errors persist");
        var completed = new ListTag();
        completed.add(net.minecraft.nbt.NbtUtils.createUUID(previous));
        completed.add(net.minecraft.nbt.NbtUtils.createUUID(shipment));
        root.put("Completed", completed);
        var unpaid = PublicFleetRegistry.load(root, null);
        require(!unpaid.complete(shipment), "stale completion cannot settle a returning charter");
        require(unpaid.complete(previous), "previous completed charter remains in history");
        require(unpaid.assigned(shipment, train) && !unpaid.acceptsCargo(shipment, train), "return trip cannot take more freight");
        var reloaded = PublicFleetRegistry.load(unpaid.save(new CompoundTag(), null), null);
        require(!reloaded.complete(shipment) && reloaded.complete(previous), "corrected completion survives reload");
        job.putString("Phase", "DONE");
        completed.clear();
        var paid = PublicFleetRegistry.load(root, null);
        require(paid.complete(shipment) && !paid.acceptsCargo(shipment, train), "done charter settles and releases train");
    }

    private static void verifyFleetDirection() {
        var job = new CompoundTag();
        var trip = new CompoundTag();
        var phases = new CompoundTag();
        job.put("Trip", trip);
        trip.put("Phases", phases);
        var forward = new RailRoutes.Path(UUID.randomUUID(), false, List.of(), 0).save();
        var reverse = new RailRoutes.Path(UUID.randomUUID(), true, List.of(), 0).save();
        for (String phase : List.of("APPROACH", "DELIVERY0", "DELIVERY1", "REPOSITION1", "RETURN")) {
            var data = new CompoundTag();
            boolean backwards = phase.equals("DELIVERY1") || phase.equals("RETURN");
            data.put("Path", (backwards ? reverse : forward).copy());
            data.put("MeterPath", (backwards ? forward : reverse).copy());
            phases.put(phase, data);
        }
        job.putString("Phase", "DELIVERY");
        require(!PublicFleetRegistry.proofBackwards(job), "first delivery follows the physical path, not the meter");
        job.putInt("Cycle", 1);
        require(PublicFleetRegistry.proofBackwards(job), "next delivery can reverse direction");
        job.putString("Phase", "UNLOADING");
        require(PublicFleetRegistry.proofBackwards(job.copy()), "reload keeps the current delivery direction");
        job.putString("Phase", "REPOSITION");
        require(!PublicFleetRegistry.proofBackwards(job), "reposition uses its own path");
        job.putString("Phase", "RETURN");
        var home = phases.getCompound("RETURN");
        home.remove("MeterPath");
        require(PublicFleetRegistry.proofBackwards(job), "legacy return path has no separate meter");
        home.put("Path", forward.copy());
        home.getCompound("Path").remove("Backwards");
        require(!PublicFleetRegistry.proofBackwards(job), "replanning replaces the path, absent flag defaults to forward");
        home.remove("Path");
        boolean rejected = false;
        try { PublicFleetRegistry.proofBackwards(job); }
        catch (IllegalArgumentException invalid) { rejected = true; }
        require(rejected, "a missing path must not silently switch to forward travel");
    }

    private static void verifyRouteMetadata() {
        var empty = new CargoRoutePlanner.Route(List.of(), 0);
        require(!empty.fleet() && empty.preference() == CargoRoutePlanner.Preference.CHEAPEST
                && empty.carrierPhases().isEmpty() && CargoFulfillment.fees(null, empty).isEmpty(),
                "local route has no carrier or phases");
        var carrier = OwnerRef.player(UUID.randomUUID());
        var phases = new CompoundTag();
        phases.putLong("APPROACH", 7);
        phases.putLong("RETURN", 5);
        var plan = new CompoundTag();
        plan.putBoolean("Fleet", true);
        plan.putString("Preference", "FASTEST");
        plan.put("Carrier", carrier.save());
        plan.put("CarrierPhases", phases);
        var train = UUID.randomUUID();
        var a = new CargoRoutePlanner.Leg(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), train, 7);
        var b = new CargoRoutePlanner.Leg(UUID.randomUUID(), a.next(), UUID.randomUUID(), train, 5);
        var route = new CargoRoutePlanner.Route(List.of(a, b), 12, plan);
        phases.putLong("APPROACH", 100);
        plan.remove("Carrier");
        route.trip().getCompound("CarrierPhases").remove("RETURN");
        require(route.fleet() && route.fleetCarrier().equals(carrier)
                && route.preference() == CargoRoutePlanner.Preference.FASTEST, "frozen route terms");
        require(route.carrierPhases().equals(Map.of("APPROACH", 7L, "RETURN", 5L)), "frozen carrier payments");
        require(CargoFulfillment.fees(null, route).equals(List.of(
                new CargoCommerceBook.Fee(a.line(), 0, carrier, 7),
                new CargoCommerceBook.Fee(b.line(), 1, carrier, 5))), "one carrier and distinct leg tariffs");
    }

    public static void main(String[] args) {
        verifyRouteMetadata();
        verifyCharterRecovery();
        verifyFleetDirection();
        var loadingJob=new CompoundTag();
        require(!PublicFleetRegistry.canDepartLoaded(loadingJob,new MasterStoreConvoy.Load(0,0,19),false,100),"empty train stays at customs");
        require(!PublicFleetRegistry.canDepartLoaded(loadingJob,new MasterStoreConvoy.Load(4,0,19),true,100),"wait for basket after first parcel");
        require(!PublicFleetRegistry.canDepartLoaded(loadingJob,new MasterStoreConvoy.Load(16,0,19),true,200),"boarding at the old deadline extends the wait");
        require(!PublicFleetRegistry.canDepartLoaded(loadingJob.copy(),new MasterStoreConvoy.Load(16,0,19),true,280),"a saved loading job waits through a packaging gap");
        require(PublicFleetRegistry.canDepartLoaded(loadingJob.copy(),new MasterStoreConvoy.Load(16,0,19),true,300),"stalled partial load can still run another cycle");
        require(PublicFleetRegistry.canDepartLoaded(loadingJob.copy(),new MasterStoreConvoy.Load(16,0,19),false,220),"a full train can leave");
        require(PublicFleetRegistry.canDepartLoaded(loadingJob,new MasterStoreConvoy.Load(19,0,19),true,220),"all cargo on board permits immediate departure");
        require(!PublicFleetRegistry.canDepartLoaded(loadingJob,new MasterStoreConvoy.Load(16,16,19),true,400),"previously unloaded cargo cannot dispatch an empty second cycle");
        var owner=OwnerRef.player(UUID.randomUUID());
        var buyer=OwnerRef.player(UUID.randomUUID());
        var stranger=OwnerRef.player(UUID.randomUUID());
        var city=new OwnerRef(OwnerRef.Kind.CITY,UUID.randomUUID());
        var company=new OwnerRef(OwnerRef.Kind.COMPANY,UUID.randomUUID());
        var train=UUID.randomUUID();
        var home=UUID.randomUUID();
        var on=new Service(train,owner,home,"Восток",31,8,true);
        var off=new Service(train,owner,home,"Восток",31,8,false);
        var saved=new CompoundTag();
        saved.putInt("Version",1);
        var list=new ListTag();
        var item=new CompoundTag();
        item.putUUID("Train",train);
        item.put("Owner",owner.save());
        item.putUUID("Home",home);
        item.putString("Name",on.name());
        item.putLong("Rate",on.rate());
        item.putLong("Dispatch",on.dispatchFee());
        item.putBoolean("Enabled",true);
        list.add(item);
        saved.put("Services",list);
        var restored=PublicFleetRegistry.load(saved,null);
        require(restored.service(train).orElseThrow().equals(on),"existing fleet data is compatible");
        for (var mode:AccessMode.values()) {
            var access=new CargoOwners.Access(owner,mode,Set.of(buyer.id()),Set.of(city.id()),Set.of(company.id()));
            require(PublicFleetRegistry.offeredTo(null,owner,access,on),"owner can use own train");
            require(!PublicFleetRegistry.offeredTo(null,owner,access,null),"no implicit registration");
            require(!PublicFleetRegistry.offeredTo(null,owner,access,off),"paused service takes no new orders");
            require(PublicFleetRegistry.offeredTo(null,stranger,access,on)==(mode==AccessMode.PUBLIC),"outsider policy");
            for (var allowed:List.of(buyer,city,company))
                require(PublicFleetRegistry.offeredTo(null,allowed,access,on)==(mode!=AccessMode.PRIVATE),"allowlist policy");
            var sold=new CargoOwners.Access(stranger,mode,Set.of(),Set.of());
            require(!PublicFleetRegistry.offeredTo(null,stranger,sold,on),"old fare and payee no longer valid after sale");
            var row=new CompoundTag();
            row.putString("OwnerValue","PLAYER/"+owner.id());
            row.putString("Access",mode.name());
            row.putLong("Rate",on.rate());
            row.putLong("DispatchFee",on.dispatchFee());
            var forms=new ListTag();
            CenterForms.add(forms,"FLEET_DISABLE",true);
            FleetBoard.setupForm(forms,row,home);
            var setup=forms.getCompound(1);
            require(setup.getString("Action").equals("FLEET_PUBLISH") && setup.getBoolean("Selected"),
                    "configure selected train directly");
            var defaults=new HashMap<String,String>();
            for (var raw:setup.getList("Fields",10)) {
                var f=(CompoundTag)raw;
                defaults.put(f.getString("Key"),f.getString("Default"));
                if (f.getString("Kind").equals("number"))
                    require(f.getLong("Min")==0 && f.getLong("Max")==1_000_000_000L,"allow free rides, enforce fare bounds");
            }
            require(defaults.equals(Map.of("Owner","PLAYER/"+owner.id(),"Access",mode.name(),
                    "Rate","31","DispatchFee","8","HomeStation",home.toString())),"no train re-entry, no reset to free or public");
        }
        for (var reason:List.of(PublicFleetRegistry.Readiness.NO_SPACE,PublicFleetRegistry.Readiness.SCHEDULE,
                PublicFleetRegistry.Readiness.HOME,PublicFleetRegistry.Readiness.PARK,PublicFleetRegistry.Readiness.PASSENGER))
            require(reason.status().equals("NOT_READY"),"do not advertise a blocked train as available");
        var leg=new CargoRoutePlanner.Leg(train,UUID.randomUUID(),UUID.randomUUID(),train,5L);
        var trip=new CompoundTag();
        require(!ShipmentInspection.allowsService(trip,leg,id->false,id->true),"legacy line still needs line access");
        require(ShipmentInspection.allowsService(trip,leg,id->true,id->false),"legacy line access retained");
        trip.putBoolean("Fleet",true);
        require(!ShipmentInspection.allowsService(trip,leg,id->true,id->true),"missing fleet train is not a line");
        trip.putUUID("Train",train);
        require(ShipmentInspection.allowsService(trip,leg,id->false,train::equals),"world freight route without a line");
        require(!ShipmentInspection.allowsService(trip,leg,id->true,id->false),"revoked train access");
        trip.putUUID("Train",UUID.randomUUID());
        require(!ShipmentInspection.allowsService(trip,leg,id->true,id->true),"mismatched train cannot expose a route");
        var phases=new CompoundTag();
        for (String key:List.of("APPROACH","RETURN","REPOSITION0","DELIVERY","DELIVERYx","DELIVERY64","DELIVERY0","DELIVERY1")) {
            var phase=new CompoundTag();
            phase.putString("Path",key);
            phases.put(key,phase);
        }
        require(CargoMapView.deliveryPhases(phases).getAllKeys().equals(Set.of("DELIVERY0","DELIVERY1")),
                "numbered deliveries only, excluding approach, return, repositioning and invalid phases");
        phases.remove("DELIVERY0");
        phases.remove("DELIVERY1");
        require(CargoMapView.deliveryPhases(phases).getAllKeys().equals(Set.of("DELIVERY")),"legacy unnumbered delivery");
        System.out.println("PASS: "+checks+" fleet visibility, permissions, availability and setup checks");
    }
}
