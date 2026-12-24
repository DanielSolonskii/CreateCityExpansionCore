package com.example.examplemod.city;

import com.example.examplemod.city.WarView.Cell;
import com.example.examplemod.city.WarView.Kind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** One signed direction per agreement. from gives both the named plots and the amount to the other party. */
public final class WarSettlement {
    private WarSettlement() {}
    public static final int MAX_PLOTS=32;
    public static final long MAX_AMOUNT=1_000_000_000L;
    public enum Command { VIEW, PROPOSE, ACCEPT, REJECT, WITHDRAW, ANNEX, WAIVE }
    public record Terms(UUID from,long amount,List<CityPlot> plots) {
        public Terms { plots=List.copyOf(plots); }
        public boolean white() { return amount==0 && plots.isEmpty(); }
    }
    public record Change(UUID war,CityPlot plot,UUID from,UUID to,long time,boolean peace,
                         String fromName,String toName,boolean relinquished,boolean returned) {
        public Change(UUID war,CityPlot plot,UUID from,UUID to,long time,boolean peace,String fromName,String toName) {
            this(war,plot,from,to,time,peace,fromName,toName,false,false);
        }
        public Change(UUID war,CityPlot plot,UUID from,UUID to,long time,boolean peace) {
            this(war,plot,from,to,time,peace,"","");
        }
        public Change {
            if (war==null || plot==null || !plot.isValid() || from==null || to==null || from.equals(to) || time<=0
                    || fromName==null || toName==null)
                throw new IllegalArgumentException("Invalid cession");
        }
    }

    /** Immutable pre-transfer titles, with military control as of the snapshot or the end of combat.
     * Limits apply to land ceded by that party. Only a commander's own available treasury is included. */
    public record View(UUID war,UUID a,UUID b,long revision,UUID winner,long until,UUID proposedBy,
                       Terms terms,int limitA,int limitB,List<Cell> cells,long treasury,long surrender,
                       Set<CityPlot> heritage) {
        public View { cells=List.copyOf(cells); heritage=Set.copyOf(heritage); }
        public View(UUID war,UUID a,UUID b,long revision,UUID winner,long until,UUID proposedBy,
                    Terms terms,int limitA,int limitB,List<Cell> cells,long treasury,long surrender) {
            this(war,a,b,revision,winner,until,proposedBy,terms,limitA,limitB,cells,treasury,surrender,Set.of());
        }
        /** A voluntary return is a single, free, bilateral peace term. No extra annexation quota. */
        public boolean restitution(Terms choice) {
            return winner==null && choice!=null && choice.amount()==0 && choice.plots().size()==1
                    && heritage.contains(choice.plots().getFirst());
        }
        public UUID other(UUID from) { return a.equals(from)?b:b.equals(from)?a:null; }
        public int limit(UUID from) { return a.equals(from)?limitA:b.equals(from)?limitB:0; }

        public Plan prepare() { return new Plan(this); }
        /** Shared preview. Server always rebuilds its own snapshot and repeats this check on commit. */
        public String check(Terms choice) {
            String invalid=basic(choice);
            return invalid!=null?invalid:prepare().checkLand(choice);
        }

        private String basic(Terms choice) {
            if (!validTerms(choice,a,b)) return "invalid";
            if (winner!=null && (!winner.equals(other(choice.from())) || choice.amount()!=0)) return "permission";
            return choice.plots().isEmpty()?"ok":null;
        }
    }

    static boolean validTerms(Terms choice,UUID a,UUID b) {
        return choice!=null && (a.equals(choice.from()) || b.equals(choice.from()))
                && choice.amount()>=0 && choice.amount()<=MAX_AMOUNT && choice.plots().size()<=MAX_PLOTS
                && new HashSet<>(choice.plots()).size()==choice.plots().size()
                && choice.plots().stream().allMatch(CityPlot::isValid);
    }

    /** One immutable adjacency index per visual preview. Only call check for a changed selection.
     * Each world is its own graph, including when plots share exactly the same X and Z. */
    public static final class Plan {
        private static final class Node {
            final Cell cell;
            final List<Node> neighbours=new ArrayList<>(4);
            Node(Cell cell) { this.cell=cell; }
        }
        private final View view;
        private final Map<CityPlot,Node> index;
        private int marksA,marksB;

        private Plan(View view) {
            this.view=view;
            index=HashMap.newHashMap(view.cells().size());
            for (Cell cell:view.cells()) {
                if (index.putIfAbsent(cell.plot(),new Node(cell))!=null)
                    throw new IllegalArgumentException("Duplicate settlement title");
                if (cell.kind()==Kind.STATE) {
                    if (cell.owner().equals(view.a())) marksA++;
                    else if (cell.owner().equals(view.b())) marksB++;
                }
            }
            for (var node:index.values()) for (var edge:node.cell.plot().neighbours()) {
                var neighbour=index.get(edge);
                if (neighbour!=null) node.neighbours.add(neighbour);
            }
        }

        public int count(UUID owner) { return view.a().equals(owner)?marksA:view.b().equals(owner)?marksB:0; }

        public String check(Terms choice) {
            String invalid=view.basic(choice);
            return invalid!=null?invalid:checkLand(choice);
        }

        private String checkLand(Terms choice) {
            UUID from=choice.from(),to=view.other(from);
            var give=new HashSet<Node>();
            for (var plot:choice.plots()) {
                var node=index.get(plot);
                if (node==null) return "owner";
                if (node.cell.kind()!=Kind.STATE) return "private";
                if (!from.equals(node.cell.owner())) return "owner";
                if (!to.equals(node.cell.controller()) && !(from.equals(node.cell.controller())
                        && view.restitution(choice) && count(from)>2)) return "control";
                give.add(node);
            }
            if (count(to)+give.size()>StateLand.LIMIT) return "capacity";
            if (give.size()>=count(from) || give.size()>view.limit(from)) return "limit";
            return boundary(give,from,to);
        }

        /** Each connected selection needs its own legal anchor. Surviving neighbours of a
         * selection must remain connected and cannot lose their last exit into third-party land.
         * Stop as soon as the local tests succeed, without flooding distant islands. */
        private static String boundary(Set<Node> give,UUID from,UUID to) {
            var rest=new HashSet<>(give);
            var queue=new ArrayDeque<Node>();
            while (!rest.isEmpty()) {
                var next=rest.iterator().next();
                rest.remove(next);
                queue.add(next);
                var border=new HashSet<Node>();
                boolean attached=false, lostExit=false;
                while (!queue.isEmpty()) {
                    var node=queue.remove();
                    if (node.neighbours.size()<4) lostExit=true;
                    for (var n:node.neighbours) {
                        if (rest.remove(n)) queue.add(n);
                        else if (to.equals(n.cell.owner())) attached=true;
                        else if (from.equals(n.cell.owner()) && !give.contains(n)) border.add(n);
                    }
                }
                if (!attached) return "detached";
                if (border.isEmpty() || border.size()==1 && !lostExit) continue;
                var seen=new HashSet<>(give);
                var start=border.iterator().next();
                seen.add(start);
                border.remove(start);
                queue.add(start);
                while (!queue.isEmpty() && (!border.isEmpty() || lostExit)) {
                    var node=queue.remove();
                    if (node.neighbours.size()<4) lostExit=false;
                    for (var n:node.neighbours) if (from.equals(n.cell.owner()) && seen.add(n)) {
                        queue.add(n);
                        border.remove(n);
                    }
                }
                if (!border.isEmpty() || lostExit) return "split";
                queue.clear();
            }
            return "ok";
        }
    }

    public static CompoundTag write(View view) {
        var t=new CompoundTag();
        t.putUUID("War",view.war());
        t.putUUID("A",view.a());
        t.putUUID("B",view.b());
        t.putLong("Revision",view.revision());
        if (view.winner()!=null) t.putUUID("Winner",view.winner());
        t.putLong("Until",view.until());
        if (view.proposedBy()!=null) t.putUUID("By",view.proposedBy());
        if (view.terms()!=null) t.put("Terms",write(view.terms()));
        t.putInt("LimitA",view.limitA());
        t.putInt("LimitB",view.limitB());
        t.put("Cells",WarCodec.layer(view.cells()));
        t.putLong("Treasury",view.treasury());
        t.putLong("Surrender",view.surrender());
        if (!view.heritage().isEmpty()) {
            var sites=new ListTag();
            view.heritage().forEach(p->sites.add(plot(p)));
            t.put("Heritage",sites);
        }
        return t;
    }

    public static View read(CompoundTag t) {
        var sites=new HashSet<CityPlot>();
        for(var site:t.getList("Heritage",Tag.TAG_COMPOUND)) sites.add(plot((CompoundTag)site));
        return new View(t.getUUID("War"),t.getUUID("A"),t.getUUID("B"),t.getLong("Revision"),
                t.hasUUID("Winner")?t.getUUID("Winner"):null,t.getLong("Until"),
                t.hasUUID("By")?t.getUUID("By"):null,t.contains("Terms")?readTerms(t.getCompound("Terms")):null,
                t.getInt("LimitA"),t.getInt("LimitB"),WarCodec.layer(t.getList("Cells",Tag.TAG_COMPOUND)),
                t.getLong("Treasury"),t.getLong("Surrender"),sites);
    }

    private static CompoundTag plot(CityPlot plot) {
        var t=new CompoundTag();
        t.putString("Dim",plot.dimension().toString());
        t.putLong("Pos",plot.packedXZ());
        return t;
    }
    private static CityPlot plot(CompoundTag t) {
        if (!t.contains("Pos",Tag.TAG_LONG)) throw new IllegalArgumentException("Missing settlement plot");
        return WarCodec.unpack(ResourceLocation.parse(t.getString("Dim")),t.getLong("Pos"));
    }
    public static CompoundTag write(Terms terms) {
        var t=new CompoundTag();
        t.putUUID("From",terms.from());
        t.putLong("Amount",terms.amount());
        var plots=new ListTag();
        for (var p:terms.plots()) plots.add(plot(p));
        t.put("Plots",plots);
        return t;
    }
    public static Terms readTerms(CompoundTag t) {
        if (!(t.get("Plots") instanceof ListTag plots) || plots.size()>MAX_PLOTS || !t.contains("Amount",Tag.TAG_LONG))
            throw new IllegalArgumentException("Invalid peace terms");
        var cells=new ArrayList<CityPlot>();
        for (var row:plots) cells.add(plot((CompoundTag)row));
        var terms=new Terms(t.getUUID("From"),t.getLong("Amount"),cells);
        if (!validTerms(terms,terms.from(),terms.from())) throw new IllegalArgumentException("Invalid peace terms");
        return terms;
    }
    public static CompoundTag write(Change change) {
        var t=plot(change.plot());
        t.putUUID("War",change.war());
        t.putUUID("From",change.from());
        t.putUUID("To",change.to());
        t.putLong("Time",change.time());
        t.putBoolean("Peace",change.peace());
        if(change.relinquished()) t.putBoolean("Released",true);
        if(change.returned()) t.putBoolean("Reclaimed",true);
        t.putString("FromName",change.fromName());
        t.putString("ToName",change.toName());
        return t;
    }
    public static Change readChange(CompoundTag t) {
        return new Change(t.getUUID("War"),plot(t),t.getUUID("From"),t.getUUID("To"),t.getLong("Time"),t.getBoolean("Peace"),
                t.getString("FromName"),t.getString("ToName"),t.getBoolean("Released"),t.getBoolean("Reclaimed"));
    }
}
