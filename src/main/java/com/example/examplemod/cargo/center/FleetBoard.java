package com.example.examplemod.cargo.center;

import com.example.examplemod.cargo.CargoTrainRegistry;
import com.example.examplemod.cargo.CargoTrainRegistry.AccessMode;
import com.example.examplemod.cargo.center.PublicFleetRegistry.Readiness;
import com.example.examplemod.cargo.center.PublicFleetRegistry.Service;
import com.example.examplemod.passenger.PassengerService;
import com.simibubi.create.content.trains.RailwaySavedData;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/** One entry per Create train. Unpublished rolling stock is visible only to its managers. */
final class FleetBoard {
    private FleetBoard() {}

    private record Entry(UUID id, String name, String ownerName, CargoOwners.Access access,
                         boolean manage, Service service, Train train) {}

    static CompoundTag snapshot(ServerPlayer actor, CompoundTag request) {
        var server=actor.getServer();
        var fleet=PublicFleetRegistry.get(server);
        var live=RailwaySavedData.load(server).getTrains();
        var owners=CargoOwners.get(server);
        var requester=OwnerRef.player(actor.getUUID());
        var ids=new HashSet<>(live.keySet());
        for (var service : fleet.services()) ids.add(service.train());
        var entries=new ArrayList<Entry>();
        String query=request.getString("Search").strip().toLowerCase(Locale.ROOT);
        for (UUID id : ids) {
            var train=live.get(id);
            var service=fleet.service(id).orElse(null);
            var registration=CargoTrainRegistry.find(server,id).orElse(null);
            CargoOwners.Access access;
            if (registration!=null) {
                access=owners.access("train/"+id,registration.ownerId(),registration.accessMode());
            } else {
                if (service==null && (train==null || !actor.getUUID().equals(train.owner))) continue;
                access=new CargoOwners.Access(service==null ? requester : service.owner(),AccessMode.PRIVATE,Set.of(),Set.of());
            }
            boolean manage=access.owner().manages(server,actor.getUUID());
            if (!manage && (registration==null || !PublicFleetRegistry.offeredTo(server,requester,access,service))) continue;
            String name=registration!=null ? registration.displayName() : train!=null ? train.name.getString() : service.name();
            String owner=access.owner().name(server);
            String station=manage && train!=null && train.getCurrentStation()!=null ? train.getCurrentStation().name : "";
            if (!(name+" "+owner+" "+station).toLowerCase(Locale.ROOT).contains(query)) continue;
            entries.add(new Entry(id,name,owner,access,manage,service,train));
        }
        entries.sort(Comparator.comparing(Entry::manage).reversed()
                .thenComparing(Entry::name,String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id));

        int pages=Math.max(1,(entries.size()+31)/32), page=Math.clamp(request.getInt("Page"),0,pages-1);
        var data=new CompoundTag();
        var rows=new ListTag();
        var choices=new CompoundTag();
        var forms=new ListTag();
        UUID selected=request.hasUUID("Selected") ? request.getUUID("Selected") : null;
        var reserved=PublicFleetRegistry.reservedTrains(server,null);
        // Inspect real wagon contents only for the visible page and current selection.
        for (int i=0;i<entries.size();i++) {
            var e=entries.get(i);
            boolean visible=i/32==page;
            if (!visible && !e.id().equals(selected)) continue;
            var row=card(actor,fleet,e,selected,choices,forms,reserved.contains(e.id()));
            if (visible) rows.add(row);
            if (e.id().equals(selected)) data.put("SelectedRow",row.copy());
        }
        data.put("Rows",rows);
        data.putInt("Total",entries.size());
        data.putInt("Page",page);
        data.putInt("Pages",pages);
        data.put("Choices",choices);
        data.put("Forms",forms);
        var guide=new CompoundTag();
        guide.putString("TitleKey","ccec.rail.guide.fleet");
        guide.putString("BodyKey","ccec.rail.guide.fleet.body");
        data.put("Guide",guide);
        data.put("Map",CargoMapView.snapshot(actor,new CompoundTag(),new ListTag()));
        return data;
    }

    private static CompoundTag card(ServerPlayer actor, PublicFleetRegistry fleet, Entry e,
                                    UUID selected, CompoundTag choices, ListTag forms, boolean reserved) {
        var s=actor.getServer();
        var service=e.service();
        var train=e.train();
        boolean enabled=service!=null && service.enabled();
        var current=train==null ? null : train.getCurrentStation();
        boolean passenger=train!=null && PassengerService.assigned(s,e.id());
        var home=service==null ? null : CargoRailConnections.station(s,service.home());
        if (home!=null && (home.station().assembling || train!=null && home.graph()!=train.graph)) home=null;
        var readiness=service==null ? Readiness.FLEET_IDLE : fleet.readiness(s,service,reserved);
        if (passenger) readiness=Readiness.PASSENGER;
        else if (train==null) readiness=Readiness.MISSING;
        else if (reserved && !fleet.hasJob(e.id())) readiness=Readiness.RESERVED;
        else if (!enabled && train.graph==null) readiness=Readiness.TRACK;
        else if (!enabled && home==null && current==null) readiness=Readiness.PARK;
        var row=CenterService.row(e.id(),e.name(),e.ownerName(),readiness.status());
        row.putString("Kind","fleet");
        row.putBoolean("Manage",e.manage());
        row.putBoolean("Enabled",enabled);
        row.putString("OwnerName",e.ownerName());
        row.putString("OwnerValue",e.access().owner().kind()+"/"+e.access().owner().id());
        row.putString("Access",e.access().mode().name());
        var facts=new ListTag();
        row.put("Facts",facts);
        String hint=e.manage() ? readiness.name() : readiness==Readiness.AVAILABLE ? "OFFER" : "WAIT";
        row.putString("FleetHint","ccec.rail.fleet."+hint);
        fact(facts,"next",row.getString("FleetHint"),true);
        if (e.manage() && current!=null) row.putString("CurrentStation",current.name);
        if (service!=null) {
            row.putLong("Rate",service.rate());
            row.putLong("DispatchFee",service.dispatchFee());
            row.putUUID("Home",service.home());
            row.putString("HomeName",home==null ? "—" : home.station().name);
            fact(facts,"home",row.getString("HomeName"),false);
            fact(facts,"rate",service.rate()+" CR / 1000",false);
            fact(facts,"dispatch",service.dispatchFee()+" CR",false);
            if (e.manage() || actor.hasPermissions(2)) fleet.shipment(e.id()).ifPresent(shipment->{
                row.putString("Dispatch",fleet.progress(shipment));
                if (!fleet.warning(shipment).isBlank()) fact(facts,"warning","ccec.center.value."+fleet.warning(shipment),true);
            });
        }
        if (e.manage() && e.id().equals(selected)) {
            if (enabled) CenterForms.add(forms,"FLEET_DISABLE",true);
            if (train!=null && train.graph!=null && !passenger && !fleet.hasJob(e.id()) && !reserved) {
                var preferred=home==null ? current : home.station();
                if (preferred!=null && !preferred.assembling) {
                    var stations=new ListTag();
                    train.graph.getPoints(EdgePointType.STATION).stream().filter(st->!st.assembling)
                            .sorted(Comparator.comparingInt((com.simibubi.create.content.trains.station.GlobalStation st)->
                                            st.id.equals(preferred.id) ? 0 : current!=null && st.id.equals(current.id) ? 1 : 2)
                                    .thenComparing(st->st.name,String.CASE_INSENSITIVE_ORDER).thenComparing(st->st.id))
                            .limit(256).forEach(st->{
                                var option=new CompoundTag();
                                option.putString("Value",st.id.toString());
                                option.putString("Name",st.name);
                                stations.add(option);
                            });
                    choices.put("RailStations",stations);
                    setupForm(forms,row,preferred.id);
                }
            }
        }
        return row;
    }

    static void setupForm(ListTag forms, CompoundTag row, UUID home) {
        CenterForms.add(forms,"FLEET_PUBLISH",true,"Access=PRIVATE|PUBLIC|RESTRICTED","HomeStation@RailStations",
                "Owner@Owners","Rate#"+row.getLong("Rate"),"DispatchFee#"+row.getLong("DispatchFee"));
        var form=forms.getCompound(forms.size()-1);
        for (var raw : form.getList("Fields",10)) {
            var field=(CompoundTag)raw;
            String key=field.getString("Key");
            field.putString("LabelKey","ccec.rail.field."+key);
            field.putString("HintKey","ccec.rail.hint."+key);
            field.putString("Default",switch(key){
                case "Owner" -> row.getString("OwnerValue");
                case "Access" -> row.getString("Access");
                case "HomeStation" -> home.toString();
                default -> Long.toString(row.getLong(key));
            });
            if (field.getString("Kind").equals("number")) {
                field.putLong("Min",0);
                field.putLong("Max",1_000_000_000L);
            }
        }
    }

    private static void fact(ListTag facts, String label, String value, boolean translate) {
        var fact=new CompoundTag();
        fact.putString("LabelKey","ccec.rail."+label);
        fact.putString(translate ? "ValueKey" : "Value",value);
        fact.putString("Icon","rail");
        facts.add(fact);
    }
}
