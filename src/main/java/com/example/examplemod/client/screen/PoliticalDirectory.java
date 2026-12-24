package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.AllianceClient;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.network.StateLandSnapshotPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Index of visible, same-dimension cells. A capital can be in a different dimension. */
final class PoliticalDirectory {
    record Seat(String name,CityPlot plot) {}
    record Country(StateLandSnapshotPayload.Entry state,List<CityPlot> land,List<Seat> towns,int estates,
                   int left,int top,int right,int bottom,CityPlot anchor,UUID sampleCity) {
        UUID id() { return state.id(); }
        String name() { return state.name(); }
        String key() { return "STATE/"+anchor.dimension()+"/"+id(); }

        Seat capital() {
            if (sampleCity==null) return null;
            var summary=AllianceClient.forCity(sampleCity);
            if (summary==null || !summary.hasUUID("Id") || !summary.getUUID("Id").equals(id())
                    || !summary.hasUUID("Capital")) return null;
            UUID capital=summary.getUUID("Capital");
            var list=summary.getList("Cities",10);
            for (int i=0;i<list.size();i++) {
                var city=list.getCompound(i);
                if (!city.hasUUID("Id") || !capital.equals(city.getUUID("Id"))) continue;
                var dim=ResourceLocation.tryParse(city.getString("SeatDimension"));
                return new Seat(city.getString("Name"),dim==null?null:new CityPlot(dim,city.getInt("SeatX"),city.getInt("SeatZ")));
            }
            return null;
        }

        void fit(CityMapPanel map) {
            double sx=Math.max(1,map.viewportRight()-map.viewportLeft()-26)/(double)(right-left+1);
            double sy=Math.max(1,map.viewportBottom()-map.viewportTop()-26)/(double)(bottom-top+1);
            map.restoreView((left+right+1)*.5,(top+bottom+1)*.5,Math.min(.6,Math.min(sx,sy)));
        }

        int distance(BlockPos from) {
            if (from==null) return Integer.MAX_VALUE;
            long min=Long.MAX_VALUE;
            for (var p:land) {
                long dx=Math.clamp(from.getX(),p.minX(),p.maxX())-from.getX();
                long dz=Math.clamp(from.getZ(),p.minZ(),p.maxZ())-from.getZ();
                min=Math.min(min,dx*dx+dz*dz);
            }
            return (int)Math.round(Math.sqrt(min));
        }
    }

    private static final class Builder {
        final List<CityPlot> cells=new ArrayList<>();
        final List<Seat> towns=new ArrayList<>();
        int estates;
        UUID sample;

        Country build(StateLandSnapshotPayload.Entry state) {
            cells.addAll(state.plots());
            if (cells.isEmpty()) return null;
            int left=Integer.MAX_VALUE,top=Integer.MAX_VALUE,right=Integer.MIN_VALUE,bottom=Integer.MIN_VALUE;
            for (var p:cells) {
                left=Math.min(left,p.minX()); top=Math.min(top,p.minZ());
                right=Math.max(right,p.maxX()); bottom=Math.max(bottom,p.maxZ());
            }
            double x=(left+right+1)*.5,z=(top+bottom+1)*.5;
            CityPlot anchor=cells.stream().min(Comparator.comparingDouble(p->Math.hypot(p.centerX()-x,p.centerZ()-z))).orElseThrow();
            towns.sort(Comparator.comparing(Seat::name,String.CASE_INSENSITIVE_ORDER));
            return new Country(state,List.copyOf(cells),List.copyOf(towns),estates,left,top,right,bottom,anchor,sample);
        }
    }

    static BlockPos player(ResourceLocation dim) {
        var player=Minecraft.getInstance().player;
        return player!=null && player.level().dimension().location().equals(dim)?player.blockPosition():null;
    }

    static List<Country> build(StateLandSnapshotPayload data) {
        var byState=new HashMap<UUID,Builder>();
        for (var area:data.cities()) {
            if (area.stateId()==null) continue;
            var b=byState.computeIfAbsent(area.stateId(),id->new Builder());
            b.sample=area.cityId();
            b.cells.addAll(area.plots());
            if (!area.plots().isEmpty()) {
                var profile=CityPublicDirectory.profile(area.cityId());
                var anchor=profile==null || !profile.dimension().equals(data.dimension())?area.plots().getFirst()
                        :CityPlot.at(data.dimension(),profile.pos());
                b.towns.add(new Seat(profile==null?"—":profile.name(),anchor));
            }
            var owner=CityPublicDirectory.estateCity(area.cityId());
            if (owner!=null) for (var estate:owner.estates()) if (estate.dimension().equals(data.dimension())) {
                b.estates++;
                b.cells.addAll(estate.plots());
            }
        }
        var entries=new ArrayList<Country>();
        for (var state:data.states()) {
            var country=byState.computeIfAbsent(state.id(),id->new Builder()).build(state);
            if (country!=null) entries.add(country);
        }
        entries.sort(Comparator.comparing(Country::name,String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }
}
