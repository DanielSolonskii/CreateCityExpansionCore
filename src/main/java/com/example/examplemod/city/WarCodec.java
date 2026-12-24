package com.example.examplemod.city;

import com.example.examplemod.city.WarView.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** Shared representation for the public portion of a saved war and the map snapshot. */
public final class WarCodec {
    private WarCodec() {}
    private static void id(CompoundTag t,String key,UUID value) {
        if (value!=null) t.putUUID(key,value);
    }
    private static UUID optional(CompoundTag t,String key) { return t.hasUUID(key)?t.getUUID(key):null; }
    private static void plot(CompoundTag t,CityPlot cell) {
        if (cell!=null) {
            t.putLong("Cell",cell.packedXZ());
            t.putString("World",cell.dimension().toString());
        }
    }
    private static CityPlot plot(ResourceLocation dim,CompoundTag t) {
        if (!t.contains("Cell",Tag.TAG_LONG)) return null;
        if (t.contains("World")) dim=ResourceLocation.parse(t.getString("World"));
        return unpack(dim,t.getLong("Cell"));
    }
    static CityPlot unpack(ResourceLocation dim,long key) {
        var cell=new CityPlot(dim,(int)(key>>32),(int)key);
        if (!cell.isValid()) throw new IllegalArgumentException("Invalid war cell");
        return cell;
    }
    // At most eight bytes per cell plus a header per uniform band, even on large maps.
    private record Band(ResourceLocation dim,UUID owner,UUID controller,Kind kind,boolean eligible) {}
    static ListTag layer(Collection<Cell> cells) {
        var groups=new LinkedHashMap<Band,List<Long>>();
        for (var c:cells) {
            var band=new Band(c.plot().dimension(),c.owner(),c.controller(),c.kind(),c.eligible());
            groups.computeIfAbsent(band,k->new ArrayList<>()).add(c.plot().packedXZ());
        }
        var out=new ListTag();
        groups.forEach((g,keys)->{
            var entry=new CompoundTag();
            entry.putString("World",g.dim.toString());
            entry.putUUID("Owner",g.owner);
            entry.putUUID("Controller",g.controller);
            entry.putString("Kind",g.kind.name());
            entry.putBoolean("Open",g.eligible);
            entry.putLongArray("Keys",keys);
            out.add(entry);
        });
        return out;
    }
    static List<Cell> layer(ListTag rows) {
        var cells=new ArrayList<Cell>();
        for (var raw:rows) {
            var row=(CompoundTag)raw;
            var dim=ResourceLocation.parse(row.getString("World"));
            var owner=row.getUUID("Owner");
            var controller=row.getUUID("Controller");
            var kind=Kind.valueOf(row.getString("Kind"));
            boolean eligible=row.getBoolean("Open");
            for (long key:row.getLongArray("Keys"))
                cells.add(new Cell(unpack(dim,key),owner,controller,kind,eligible));
        }
        // Natural CityPlot order covers only X/Z. Multi-world closing maps retain distinct layers.
        cells.sort(Comparator.comparing((Cell c)->c.plot().dimension()).thenComparing(Cell::plot));
        return cells;
    }
    static CompoundTag battle(Battle b) {
        var t=new CompoundTag();
        t.putUUID("Id",b.id());
        t.putUUID("A",b.a());
        t.putUUID("B",b.b());
        t.putString("Phase",b.phase().name());
        t.putLong("Revision",b.revision());
        t.putUUID("Turn",b.turn());
        plot(t,b.target());
        t.putLong("Held",b.heldMillis());
        t.putInt("Score",b.score());
        t.putLong("Deadline",b.deadline());
        t.putLong("Ends",b.battleEnds());
        t.putInt("Attackers",b.attackers());
        t.putInt("Defenders",b.defenders());
        id(t,"Winner",b.winner());
        id(t,"Peace",b.peaceBy());
        t.putInt("First",b.controlledA());
        t.putInt("Second",b.controlledB());
        t.putLong("Damages",b.damages());
        t.putLong("Fine",b.fine());
        t.putLong("Restoration",b.restoration());
        t.putLong("Debt",b.debt());
        if (b.reparations()) t.putBoolean("Reparations",true);
        if (b.dominance()!=null) t.put("Dominance",b.dominance().save());
        var f=b.field();
        if (!f.equals(Field.NONE)) {
            t.putString("FieldStatus",f.status());
            t.putLong("FieldRemaining",f.remaining());
            id(t,"Absent",f.absent());
            t.putLong("AbsentSince",f.since());
            t.putBoolean("EndRequested",f.requested());
        }
        if (b.negotiated()) t.putBoolean("Negotiated",true);
        if (b.quote()!=null) {
            t.putLong("Cost",b.quote().total());
            t.putLong("Tariff",b.quote().tariff());
            t.putLong("Funds",b.quote().available());
            t.putLong("Shortfall",b.quote().debt());
        }
        if (!b.cells().isEmpty()) t.put("Front",layer(b.cells()));
        var log=new ListTag();
        for (var item:b.log()) {
            var row=new CompoundTag();
            row.putLong("Time",item.time());
            row.putString("Kind",item.kind());
            id(row,"State",item.state());
            plot(row,item.plot());
            log.add(row);
        }
        t.put("Log",log);
        return t;
    }
    static Battle battle(ResourceLocation dimension,CompoundTag t) {
        var log=new ArrayList<Log>();
        for (Tag entry:t.getList("Log",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)entry;
            log.add(new Log(row.getLong("Time"),row.getString("Kind"),optional(row,"State"),plot(dimension,row)));
        }
        return new Battle(t.getUUID("Id"),t.getUUID("A"),t.getUUID("B"),Phase.valueOf(t.getString("Phase")),
                t.getLong("Revision"),t.getUUID("Turn"),plot(dimension,t),t.getLong("Held"),t.getInt("Score"),
                t.getLong("Deadline"),t.getLong("Ends"),t.getInt("Attackers"),t.getInt("Defenders"),log,optional(t,"Winner"),
                optional(t,"Peace"),t.getInt("First"),t.getInt("Second"),layer(t.getList("Front",Tag.TAG_COMPOUND)),
                t.getLong("Damages"),t.getLong("Fine"),t.getLong("Restoration"),t.getLong("Debt"),
                t.contains("Cost")?new Quote(t.getLong("Cost"),t.getLong("Funds"),t.getLong("Shortfall"),
                        t.contains("Tariff")?t.getLong("Tariff"):t.getLong("Cost")):null,
                t.getBoolean("Negotiated"),t.getBoolean("Reparations"),
                new Field(t.getString("FieldStatus"),t.getLong("FieldRemaining"),optional(t,"Absent"),
                        t.getLong("AbsentSince"),t.getBoolean("EndRequested")),WarDominance.load(t));
    }

    public static CompoundTag encode(WarView view) {
        var data=new CompoundTag();
        data.putString("Dimension",view.dimension().toString());
        id(data,"Own",view.own());
        data.putBoolean("Commander",view.commander());
        data.putLong("Land",view.landRevision());
        data.putString("Result",view.result());
        data.putLong("Now",view.updated());
        data.put("Occupation",layer(view.occupations()));
        data.putLong("Debt",view.debt());
        var policy=view.policy();
        if (policy!=null) {
            data.putUUID("City",policy.city());
            data.putString("CityName",policy.name());
            data.putBoolean("Mayor",policy.mayor());
            data.putBoolean("Neutral",policy.neutral());
            data.putLong("ChangeAt",policy.until());
            data.putBoolean("Locked",policy.locked());
        }
        var sides=new ListTag();
        for (var s:view.sides()) {
            var t=new CompoundTag();
            t.putUUID("Id",s.id());
            t.putString("Name",s.name());
            t.putInt("Color",s.color());
            t.putInt("Plots",s.plots());
            t.putInt("Online",s.online());
            t.putBoolean("Neighbour",s.neighbor());
            t.putBoolean("Busy",s.busy());
            t.putInt("Marks",s.marks());
            t.putBoolean("Neutral",s.neutral());
            t.putInt("Refused",s.refusals());
            t.putInt("Received",s.received());
            t.putLong("Retry",s.retryAt());
            t.putLong("Truce",s.truceUntil());
            t.putLong("Recovery",s.recoveryUntil());
            if (s.forcedCash()) t.putBoolean("ForcedCash",true);
            if(s.city())t.putBoolean("CitySide",true);
            if(s.parent()!=null)t.putUUID("ParentState",s.parent());
            sides.add(t);
        }
        data.put("Sides",sides);
        var wars=new ListTag();
        for (var b:view.battles()) wars.add(battle(b));
        data.put("Battles",wars);
        return data;
    }
    public static WarView decode(CompoundTag data) {
        var dim=ResourceLocation.parse(data.getString("Dimension"));
        var sides=new ArrayList<Side>();
        for (Tag entry:data.getList("Sides",Tag.TAG_COMPOUND)) {
            var t=(CompoundTag)entry;
            sides.add(new Side(t.getUUID("Id"),t.getString("Name"),t.getInt("Color"),t.getInt("Plots"),
                    t.getInt("Online"),t.getBoolean("Neighbour"),t.getBoolean("Busy"),
                    t.getInt("Marks"),t.getBoolean("Neutral"),t.getInt("Refused"),t.getInt("Received"),t.getLong("Retry"),
                    t.getLong("Truce"),t.getLong("Recovery"),t.getBoolean("ForcedCash"),
                    t.getBoolean("CitySide"),optional(t,"ParentState")));
        }
        var wars=new ArrayList<Battle>();
        for (Tag entry:data.getList("Battles",Tag.TAG_COMPOUND)) wars.add(battle(dim,(CompoundTag)entry));
        return new WarView(dim,optional(data,"Own"),data.getBoolean("Commander"),sides,wars,
                data.getLong("Land"),data.getString("Result"),data.getLong("Now"),
                layer(data.getList("Occupation",Tag.TAG_COMPOUND)),data.getLong("Debt"),
                data.hasUUID("City") ? new CityPolicy(data.getUUID("City"),data.getString("CityName"),data.getBoolean("Mayor"),
                        data.getBoolean("Neutral"),data.getLong("ChangeAt"),data.getBoolean("Locked")) : null);
    }
}
