package com.example.examplemod.city;

import com.example.examplemod.city.WarSettlement.Change;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

/** Public state marks immediately before a transfer. Never a source of title or access rights. */
public final class WarHeritage {
    private record Key(UUID war, ResourceLocation dimension) {}
    private record Survey(List<CityPlot> donor,List<CityPlot> recipient) {}
    private final Map<Key,Survey> surveys=new LinkedHashMap<>();
    private final Map<ResourceLocation,List<List<Change>>> timeline=new HashMap<>();

    public record Frame(int index,int total,Change event,List<CityPlot> moved,
                        List<CityPlot> donor,List<CityPlot> recipient,int returns) {
        public Frame {
            moved=List.copyOf(moved); donor=List.copyOf(donor); recipient=List.copyOf(recipient);
            if (index<0 || index>=total || moved.isEmpty() || moved.size()>WarSettlement.MAX_PLOTS
                    || !moved.contains(event.plot()) || returns<0 || returns>moved.size()
                    || donor.size()>StateLand.LIMIT || recipient.size()>StateLand.LIMIT
                    || !donor.isEmpty() && !donor.containsAll(moved))
                throw new IllegalArgumentException("Invalid border event");
        }
        public boolean complete() { return !donor.isEmpty(); }
        public UUID owner(CityPlot plot,boolean after) {
            if(moved.contains(plot)) return after?event.to():event.from();
            if(donor.contains(plot)) return event.from();
            return recipient.contains(plot)?event.to():null;
        }
        public CompoundTag write() {
            var t=WarSettlement.write(event);
            t.putInt("Index",index); t.putInt("Total",total); t.putInt("Restored",returns);
            t.putLongArray("Moved",packed(moved));
            t.putLongArray("Donor",packed(donor));
            t.putLongArray("Recipient",packed(recipient));
            return t;
        }
        public static Frame read(CompoundTag t) {
            var e=WarSettlement.readChange(t);
            var dim=e.plot().dimension();
            return new Frame(t.getInt("Index"),t.getInt("Total"),e,plots(t,"Moved",dim),
                    plots(t,"Donor",dim),plots(t,"Recipient",dim),t.getInt("Restored"));
        }
    }

    private static long[] packed(List<CityPlot> sites) {
        return sites.stream().mapToLong(CityPlot::packedXZ).toArray();
    }
    private static List<CityPlot> plots(CompoundTag tag,String name,ResourceLocation dimension) {
        var data=tag.getLongArray(name);
        if(data.length>StateLand.LIMIT) throw new IllegalArgumentException("Oversized border");
        return Arrays.stream(data).mapToObj(value->WarCodec.unpack(dimension,value)).toList();
    }

    void record(UUID war,List<WarView.Cell> closing,UUID from,UUID to,List<CityPlot> moved) {
        for(var dim:moved.stream().map(CityPlot::dimension).distinct().toList()) {
            timeline.remove(dim);
            var donor=new ArrayList<CityPlot>();
            var recipient=new ArrayList<CityPlot>();
            for(var cell:closing) {
                if(cell.kind()!=WarView.Kind.STATE || !cell.plot().dimension().equals(dim)) continue;
                if(cell.owner().equals(from)) donor.add(cell.plot());
                if(cell.owner().equals(to)) recipient.add(cell.plot());
            }
            if(!donor.isEmpty()) surveys.put(new Key(war,dim),new Survey(List.copyOf(donor),List.copyOf(recipient)));
        }
    }

    // Group an entire signature into one step, even when it moved several non-adjacent plots.
    Frame frame(Map<CityPlot,List<Change>> chains,ResourceLocation dim,CityPlot filter,int requested) {
        if(filter!=null && !filter.dimension().equals(dim)) return null;
        if(!timeline.containsKey(dim)) {
            var groups=new HashMap<UUID,List<Change>>();
            chains.forEach((p,chain)->{
                if(p.dimension().equals(dim)) for(var c:chain)
                    groups.computeIfAbsent(c.war(),key->new ArrayList<>()).add(c);
            });
            if(groups.isEmpty()) return null;
            var rows=new ArrayList<>(groups.values());
            for(var row:rows) row.sort(Comparator.comparing(Change::plot));
            rows.sort(Comparator.<List<Change>>comparingLong(row->row.getFirst().time()).reversed()
                    .thenComparing(row->row.getFirst().war()));
            timeline.put(dim,List.copyOf(rows));
        }
        var rows=timeline.get(dim);
        if(filter!=null) rows=rows.stream().filter(row->row.stream().anyMatch(c->filter.equals(c.plot()))).toList();
        if(rows.isEmpty()) return null;
        int index=Math.clamp(requested,0,rows.size()-1);
        var group=rows.get(index);
        var event=group.getFirst();
        var moved=group.stream().map(Change::plot).toList();
        var survey=surveys.get(new Key(event.war(),dim));
        // A pre-upgrade war may have aged out of the detailed campaign journal.
        // Never paint today's territory as a historical reconstruction.
        if(survey==null || !survey.donor().containsAll(moved)) survey=new Survey(List.of(),List.of());
        return new Frame(index,rows.size(),event,moved,survey.donor(),survey.recipient(),
                (int)group.stream().filter(Change::returned).count());
    }

    void save(CompoundTag data) {
        if(surveys.isEmpty()) return;
        var list=new ListTag();
        surveys.forEach((key,survey)->{
            var t=new CompoundTag();
            t.putUUID("War",key.war()); t.putString("Dim",key.dimension().toString());
            t.putLongArray("Donor",packed(survey.donor())); t.putLongArray("Recipient",packed(survey.recipient()));
            list.add(t);
        });
        data.put("HistoricBorders",list);
    }
    void restore(CompoundTag data) {
        clear();
        for(Tag item:data.getList("HistoricBorders",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)item;
            if(!row.hasUUID("War") || !row.contains("Dim",Tag.TAG_STRING)
                    || !row.contains("Donor",Tag.TAG_LONG_ARRAY) || !row.contains("Recipient",Tag.TAG_LONG_ARRAY)) continue;
            try {
                var dim=ResourceLocation.tryParse(row.getString("Dim"));
                if(dim==null) continue;
                var donor=plots(row,"Donor",dim);
                var recipient=plots(row,"Recipient",dim);
                var unique=new HashSet<>(donor);
                unique.addAll(recipient);
                if(!donor.isEmpty() && unique.size()==donor.size()+recipient.size())
                    surveys.put(new Key(row.getUUID("War"),dim),new Survey(donor,recipient));
            } catch(IllegalArgumentException | IllegalStateException ignored) {
                // Optional outlines can be recovered from closing maps. Title records are validated separately.
            }
        }
    }
    void clear() { timeline.clear(); surveys.clear(); }
}
