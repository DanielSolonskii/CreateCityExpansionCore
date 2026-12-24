package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/** Plans new Cargo orders on the charter fleet and retains the legacy route representation. */
public final class CargoRoutePlanner {
    public enum Preference { CHEAPEST, FEWEST_TRANSFERS, NO_TOLLS, FASTEST }
    public record Leg(UUID line,UUID from,UUID next,UUID train,long tariff) {}
    public record Route(List<Leg> legs, long price, CompoundTag trip) {
        public Route {
            legs = List.copyOf(legs);
            trip = trip.copy();
        }
        public Route(List<Leg> legs, long price) { this(legs, price, new CompoundTag()); }
        @Override public CompoundTag trip() { return trip.copy(); }

        // Inspect the frozen quote without duplicating all rail segments or leaking a mutable tag.
        boolean fleet() { return trip.getBoolean("Fleet"); }
        OwnerRef fleetCarrier() { return OwnerRef.load(trip.getCompound("Carrier")); }
        Preference preference() {
            return trip.contains("Preference") ? Preference.valueOf(trip.getString("Preference")) : Preference.CHEAPEST;
        }
        Map<String, Long> carrierPhases() {
            var phases = trip.getCompound("CarrierPhases");
            if (phases.isEmpty()) return Map.of();
            var amounts = new LinkedHashMap<String, Long>();
            for (String phase : phases.getAllKeys()) amounts.put(phase, phases.getLong(phase));
            return amounts;
        }
    }
    private CargoRoutePlanner() {}
    public static boolean equipment(MinecraftServer s,UUID point,UUID station){var p=CargoPointRegistry.find(s,point).orElse(null);var real=CargoRailConnections.station(s,station);if(p==null||real==null)return false;
        for(var ref:p.routers()){
            var box=CargoInfrastructure.stationPostbox(s,ref,real.station());
            if(box!=null&&box.acceptsPackages&&CargoAddress.postboxFilter(point).equals(box.getFilterString()))return true;}
        return false;
    }
    public static Optional<Route> plan(MinecraftServer s,OwnerRef requester,UUID from,UUID destination,Preference preference){
        if(from.equals(destination))return Optional.of(new Route(List.of(),0));
        return plan(s,requester,from,destination,preference,"ANY");
    }
    public static Optional<Route> plan(MinecraftServer s,OwnerRef requester,UUID from,UUID destination,Preference preference,String service){
        return plan(s,requester,from,destination,preference,service,1,net.minecraft.world.item.ItemStack.EMPTY);
    }
    public static Optional<Route> plan(MinecraftServer s,OwnerRef requester,UUID from,UUID destination,Preference preference,String service,int quantity,net.minecraft.world.item.ItemStack item){
        if(from.equals(destination))return Optional.of(new Route(List.of(),0));
        if (!Set.of("ANY", "CHARTER").contains(service)) return Optional.empty();
        String policy = preference == Preference.FEWEST_TRANSFERS ? "CHEAPEST" : preference.name();
        return PublicFleetRegistry.get(s).plan(s, requester, from, destination, quantity, item, policy);
    }

    /** Bounded Dijkstra. A transfer means changing service/train, not passing another station. */
    public static Optional<Route> shortest(List<Leg> edges,UUID from,UUID destination,Preference preference){
        record Candidate(UUID point,List<Leg> path,long price,int transfers) {}
        record Key(UUID point,UUID line,UUID train,int hops) {}
        Comparator<Candidate> order=preference==Preference.CHEAPEST?Comparator.comparingLong(Candidate::price).thenComparingInt(c->c.path().size()):Comparator.<Candidate>comparingInt(Candidate::transfers).thenComparingLong(Candidate::price).thenComparingInt(c->c.path().size());
        var outgoing=new HashMap<UUID,List<Leg>>();for(var edge:edges)if(edge.tariff()>=0)outgoing.computeIfAbsent(edge.from(),p->new ArrayList<>()).add(edge);
        // The state is Markov: no path-specific visited-set is discarded by best[]. With
        // nonnegative costs/transfers and hops as final tie-break, a cycle cannot improve a winner.
        var queue=new PriorityQueue<>(order);queue.add(new Candidate(from,List.of(),0,0));var best=new HashMap<Key,Candidate>();int scanned=0;
        while(!queue.isEmpty()&&scanned++<12000){var current=queue.remove();if(current.point().equals(destination))return Optional.of(new Route(current.path(),current.price()));if(current.path().size()>=32)continue;
            var last=current.path().isEmpty()?null:current.path().getLast();var key=new Key(current.point(),last==null?null:last.line(),last==null?null:last.train(),current.path().size());
            var previous=best.get(key);if(previous!=null&&order.compare(previous,current)<=0)continue;best.put(key,current);
            for(var edge:outgoing.getOrDefault(current.point(),List.of())){long cost;try{cost=Math.addExact(current.price(),edge.tariff());}catch(ArithmeticException overflow){continue;}
                int transfers=current.transfers()+(last!=null&&(!last.line().equals(edge.line())||!last.train().equals(edge.train()))?1:0);
                var path=new ArrayList<>(current.path());path.add(edge);queue.add(new Candidate(edge.next(),path,cost,transfers));}}
        return Optional.empty();
    }
}
