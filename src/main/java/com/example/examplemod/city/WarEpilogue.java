package com.example.examplemod.city;

import com.example.examplemod.city.WarCampaign.Soldier;
import com.example.examplemod.city.WarView.*;
import java.util.*;

/** Read-only projection. Settlement, treasury and participation rules remain authoritative. */
public final class WarEpilogue {
    private WarEpilogue() {}
    public enum Tone { VICTORY, DEFEAT, PEACE, RESULT, BORDERS }
    private static final Set<String> DECISIONS=Set.of("TRIUMPH","VICTORY","SUPREMACY","BLOCKADE","END_ABSENCE","PEACE");
    private static final Set<String> SETTLEMENTS=Set.of("ANNEX","WAIVE","LAPSED");

    public static boolean decision(String kind) {return DECISIONS.contains(kind);}
    public static Tone perspective(UUID a,UUID b,UUID winner,UUID viewer) {
        if(winner==null) return Tone.PEACE;
        if(!a.equals(viewer) && !b.equals(viewer)) return Tone.RESULT;
        return winner.equals(viewer)?Tone.VICTORY:Tone.DEFEAT;
    }

    /** At most five events from the full, oldest-first log. A different journal page must
     * not change the highlights, and settlement time never extends the combat clock. */
    static List<Log> moments(List<Log> journal) {
        Log start=null,first=null,turn=null,end=null,borders=null;
        int priority=0;
        for(var e:journal) {
            String key=e.kind();
            if("ACCEPT".equals(key) || "FORCED".equals(key)) start=e;
            else if(decision(key)) end=e;
            else if(SETTLEMENTS.contains(key)) borders=e;
            else if(first==null && ("CAPTURE".equals(key) || "LIBERATE".equals(key))) first=e;
            else {
                int value=switch(key) {
                    case "ULTIMATUM","REPULSE" -> 4;
                    case "LIBERATE" -> 3;
                    case "REPEL" -> 2;
                    case "CAPTURE" -> 1;
                    default -> 0;
                };
                if(value>0 && value>=priority) {turn=e;priority=value;}
            }
        }
        var result=new ArrayList<Log>(5);
        if(start!=null)result.add(start);
        if(first!=null)result.add(first);
        if(turn!=null)result.add(turn);
        result.sort(Comparator.comparingLong(Log::time));
        if(end!=null)result.add(end);
        if(borders!=null)result.add(borders);
        return List.copyOf(result);
    }

    // One commendation per side. No reward for raw kills, deaths or AFK time.
    static long merit(Soldier s) {
        long activeMinutes=Math.clamp((s.attack()+s.defence())/60_000,0,20);
        return 10L*(s.captures()+(long)s.stops())+4L*s.returns()+6L*s.saves()+2L*s.assists()+activeMinutes;
    }
    private static Soldier honour(List<Soldier> soldiers,UUID side) {
        return soldiers.stream().filter(s->side.equals(s.side()) && merit(s)>0)
                .max(Comparator.comparingLong(WarEpilogue::merit).thenComparing(Soldier::player)).orElse(null);
    }
    public record Summary(Tone tone,String reason,long duration,long assessed,long debt,int transfers,
                          boolean pending,String disposition,Soldier first,Soldier second,List<Log> moments) {
        public long area(){return (long)transfers*CityPlot.PLOT_SIZE*CityPlot.PLOT_SIZE;}
    }
    public static Summary describe(Battle b,WarCampaign.Page page,WarSettlement.View map,UUID viewer) {
        if(b==null || b.phase()!=Phase.FINISHED || page==null)return null;
        String reason=null,disposition="";
        for(var e:page.moments()) {
            if(decision(e.kind()))reason=e.kind();
            if(SETTLEMENTS.contains(e.kind()))disposition=e.kind();
        }
        // A refused, expired or withdrawn challenge is not a peace ceremony.
        if(reason==null) return null;
        var terms=map==null?null:map.terms();
        boolean peace=b.winner()==null;
        long charge=peace?(terms==null?0:terms.amount()):b.damages()+b.fine()+b.restoration();
        long length=page.start()>0?Math.max(0,page.end()-page.start()):0;
        return new Summary(perspective(b.a(),b.b(),b.winner(),viewer),reason,length,charge,b.debt(),
                terms==null?0:terms.plots().size(),map!=null && map.until()>0,disposition,
                honour(page.soldiers(),b.a()),honour(page.soldiers(),b.b()),page.moments());
    }
}
