package com.example.examplemod.city;

import com.example.examplemod.city.WarSettlement.Terms;
import com.example.examplemod.city.WarSettlement.View;
import com.example.examplemod.city.WarView.Cell;
import com.example.examplemod.city.WarView.Kind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/** Owned by a single Match. The saved closing map is independent of every later war. */
final class WarSettlementData {
    int limitA=-1,limitB=-1;
    long until;
    Terms terms;
    UUID returnedFrom;
    List<Cell> closing=List.of();

    void begin(StateLand land,UUID a,UUID b) {
        if (limitA>=0) return;
        int first=land.marks(a).size(), second=land.marks(b).size();
        limitA=WarSettlementRules.limit(first,second);
        limitB=WarSettlementRules.limit(second,first);
    }

    boolean negotiated() { return until>0 || terms!=null && !terms.white(); }

    /** Do not lock either state for a day if not even one legal selection exists. */
    boolean hasChoice(UUID winner,UUID loser,int quota) {
        if (quota<=0 || closing.isEmpty()) return false;
        var plan=new View(null,loser,winner,0,winner,0,null,null,quota,0,closing,0,0).prepare();
        for (var c:closing) {
            if (c.kind()!=Kind.STATE || !loser.equals(c.owner()) || !winner.equals(c.controller())) continue;
            if ("ok".equals(plan.check(new Terms(loser,0,List.of(c.plot()))))) return true;
        }
        return false;
    }

    void save(CompoundTag t) {
        if (limitA<0) return;
        t.putInt("CedeA",limitA);
        t.putInt("CedeB",limitB);
        if (until>0) t.putLong("SettleUntil",until);
        if (terms!=null) t.put("Terms",WarSettlement.write(terms));
        if (returnedFrom!=null) t.putUUID("ReturnedFrom",returnedFrom);
        if (!closing.isEmpty()) t.put("Closing",WarCodec.layer(closing));
    }

    void load(CompoundTag t,UUID a,UUID b,UUID winner,UUID proposer,boolean finished) {
        if (!t.contains("CedeA") && !t.contains("CedeB") && !t.contains("SettleUntil")
                && !t.contains("Terms") && !t.contains("Closing")) return; // Existing world
        limitA=t.getInt("CedeA");
        limitB=t.getInt("CedeB");
        until=t.getLong("SettleUntil");
        if (t.contains("Terms")) terms=WarSettlement.readTerms(t.getCompound("Terms"));
        if (t.contains("ReturnedFrom")) {
            returnedFrom=t.getUUID("ReturnedFrom");
            if (!finished || winner!=null || terms==null || terms.amount()!=0 || terms.plots().size()!=1)
                throw new IllegalArgumentException("Invalid return agreement");
        }
        closing=List.copyOf(WarCodec.layer(t.getList("Closing",Tag.TAG_COMPOUND)));
        if (!t.contains("CedeA",Tag.TAG_INT) || !t.contains("CedeB",Tag.TAG_INT)
                || limitA<0 || limitB<0 || limitA>WarSettlement.MAX_PLOTS || limitB>WarSettlement.MAX_PLOTS
                || until<0 || until>0 && (!finished || winner==null || terms!=null || closing.isEmpty()
                        || t.getLong("Deadline")<=0 || until<=t.getLong("Deadline")
                        || until-t.getLong("Deadline")>WarSettlementRules.MAX_HOURS*3_600_000L)
                || terms!=null && (!WarSettlement.validTerms(terms,a,b) || (!finished && proposer==null))
                || !finished && !closing.isEmpty())
            throw new IllegalArgumentException("Invalid settlement");
        var seen=new HashSet<CityPlot>();
        for (Cell c:closing) if (!seen.add(c.plot()) || !(c.owner().equals(a) || c.owner().equals(b))
                || !(c.controller().equals(a) || c.controller().equals(b)))
            throw new IllegalArgumentException("Invalid closing map");
        if (finished && terms!=null && (closing.isEmpty() || !"ok".equals(
                new View(null,a,b,0,winner,until,null,null,limitA,limitB,closing,0,0,
                        returnedFrom==null?Set.of():Set.copyOf(terms.plots())).check(terms))))
            throw new IllegalArgumentException("Invalid final terms");
    }
}
