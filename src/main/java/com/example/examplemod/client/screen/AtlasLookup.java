package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.GeologyWideScanOverlay;
import com.example.examplemod.client.map.StateLandLayer;
import com.example.examplemod.client.screen.AtlasSearch.Entry;
import com.example.examplemod.client.screen.AtlasSearch.Type;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Rebuild from the currently authorised snapshots. Saved searches contain only opaque keys. */
final class AtlasLookup {
    private AtlasLookup() {}

    static List<Entry> catalog(CityMapPanel map, StateLandLayer borders, String cityName) {
        var dim=map.dimensionId();
        var results=new ArrayList<>(AtlasSearch.catalog(map,dim,cityName));
        if (CityPublicDirectory.worldId(dim)!=null) {
            borders.sync(map,true);
            political(results,borders,dim);
        }
        for (var deposit:GeologyWideScanOverlay.deposits(dim)) {
            var resource=deposit.resourceId();
            var pos=new BlockPos(deposit.centerX(),0,deposit.centerZ());
            var title=Component.translatableWithFallback("resource.createcityexpansioncore."+resource.getPath(),
                    resource.getPath()).getString();
            // A saved favourite may outlive the scan. Its key must not persist the location.
            var token=UUID.nameUUIDFromBytes((dim+"/"+resource+"/"+pos.asLong()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            results.add(new Entry(Type.DEPOSIT,resource+"/"+token,title,"",dim,pos,false,false,null));
        }
        return results;
    }

    private static void political(List<Entry> results,StateLandLayer borders,ResourceLocation dim) {
        var snap=borders.snapshot();
        var states=new HashMap<UUID,UUID>();
        var anchors=new HashMap<UUID,BlockPos>();
        var names=new HashMap<UUID,String>();
        if (snap!=null && snap.dimension().equals(dim)) {
            for (var area:snap.cities()) {
                if (area.stateId()==null) continue;
                states.put(area.cityId(),area.stateId());
                if (!area.plots().isEmpty()) anchors.putIfAbsent(area.stateId(),center(area.plots().getFirst()));
            }
            for (var country:snap.states()) {
                names.put(country.id(),country.name());
                if (!country.plots().isEmpty()) anchors.putIfAbsent(country.id(),center(country.plots().getFirst()));
            }
        }
        for (var owner:CityPublicDirectory.estateCities(dim)) {
            var country=states.get(owner.id());
            var parent=owner.name();
            if (names.containsKey(country)) parent+=" · "+names.get(country);
            for (var estate:owner.estates()) if (dim.equals(estate.dimension())) {
                if (country!=null) anchors.putIfAbsent(country,estate.office());
                results.add(new Entry(Type.ESTATE,estate.id().toString(),estate.name(),parent,
                        dim,estate.office(),owner.own(),false,null));
            }
        }
        if (snap!=null) {
            for (var country:snap.states()) {
                var pos=anchors.get(country.id());
                if (pos!=null) results.add(new Entry(Type.STATE,country.id().toString(),country.name(),"",
                        dim,pos,country.id().equals(snap.ownState()),false,null));
            }
            for (int i=0;i<results.size();i++) {
                var e=results.get(i);
                if (e.type()!=Type.CITY || e.selection()==null) continue;
                var name=names.get(states.get(e.selection().id()));
                if (name!=null) results.set(i,new Entry(e.type(),e.id(),e.name(),name,e.dimension(),
                        e.pos(),e.own(),e.warning(),e.selection()));
            }
        }
        var front=borders.front();
        var view=front.view();
        if (view==null || !view.dimension().equals(dim)) return;
        for (var side:view.sides()) names.put(side.id(),side.name());
        for (var battle:front.live()) {
            var target=battle.target();
            if (target==null) target=front.contact(battle).stream().findFirst().orElse(null);
            String title=AtlasSearch.tr("type.front").getString()+" · "+names.getOrDefault(battle.a(),"—")
                    +" / "+names.getOrDefault(battle.b(),"—");
            results.add(new Entry(Type.FRONT,battle.id().toString(),title,"",
                    target==null?dim:target.dimension(),target==null?null:center(target),
                    battle.involves(view.own()),false,null));
        }
    }

    private static BlockPos center(CityPlot plot) {
        return new BlockPos(plot.centerX(),0,plot.centerZ());
    }
}
