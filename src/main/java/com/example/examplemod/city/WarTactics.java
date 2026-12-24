package com.example.examplemod.city;

import java.util.UUID;

/** Preview exactly one eligible change of control against the public, all-world totals.
 * Never a source of attack permissions or a substitute for the server recount. */
public final class WarTactics {
    private WarTactics() {}

    public static WarDominance after(WarDominance d,WarView.Cell c,UUID actor) {
        if(d==null || c==null || !c.eligible() || actor==null ||
                !d.own(actor).id().equals(actor) || !d.enemy(actor).id().equals(c.controller()) ||
                actor.equals(d.issuer())) return null;
        var s=d.own(c.owner());
        if(!s.id().equals(c.owner()))return null;
        boolean seat=c.plot().equals(s.capital());
        int delta=actor.equals(c.owner())?-1:1;
        int lost=s.lost()+delta,centers=s.lostCenters()+(s.centers().contains(c.plot())?delta:0);
        int value=s.value()+delta*WarDominance.points(c.kind(),seat);
        if(lost<0 || lost>s.size() || centers<0 || centers>s.centers().size() || value<0)return null;
        var projected=new WarDominance.Side(s.id(),s.size(),s.capital(),s.centers(),
                lost,value,centers,seat?delta>0:s.capitalLost());
        return new WarDominance(s==d.first()?projected:d.first(),s==d.second()?projected:d.second(),
                d.issuer(),d.elapsed());
    }
}
