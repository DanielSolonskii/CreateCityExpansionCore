package com.example.examplemod.city;

import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/** Public, dimension-scoped view. Only own and commander depend on the viewer. */
public record WarView(ResourceLocation dimension, UUID own, boolean commander,
                      List<Side> sides, List<Battle> battles, long landRevision, String result, long updated,
                      List<Cell> occupations, long debt, CityPolicy policy) {
    public WarView(ResourceLocation dimension, UUID own, boolean commander, List<Side> sides, List<Battle> battles,
                   long landRevision, String result, long updated, List<Cell> occupations, long debt) {
        this(dimension,own,commander,sides,battles,landRevision,result,updated,occupations,debt,null);
    }
    public WarView {
        sides = List.copyOf(sides);
        battles = List.copyOf(battles);
        occupations = List.copyOf(occupations);
    }
    public WarView(ResourceLocation dimension, UUID own, boolean commander, List<Side> sides, List<Battle> battles,
                   long landRevision, String result, long updated) {
        this(dimension,own,commander,sides,battles,landRevision,result,updated,List.of(),0);
    }

    public enum Phase { OFFER, PREPARE, READY, ATTACK, PAUSED, FINISHED }
    public enum Action { VIEW, DECLARE, ACCEPT, DECLINE, WITHDRAW, SURRENDER,
        PEACE_OFFER, PEACE_ACCEPT, PEACE_REJECT, PEACE_WITHDRAW, REPARATIONS, NEUTRALIZE, MOBILIZE, REQUEST_END, END_ABSENCE,
        ULTIMATUM;
        public boolean challenge() { return this==DECLARE || this==REPARATIONS; }
        public boolean policy() { return this==NEUTRALIZE || this==MOBILIZE; }
    }
    public record CityPolicy(UUID city,String name,boolean mayor,boolean neutral,long until,boolean locked) {}
    public enum Kind { STATE, CITY, ESTATE }
    public record Cell(CityPlot plot, UUID owner, UUID controller, Kind kind, boolean eligible) {}
    public record Side(UUID id, String name, int color, int plots, int online, boolean neighbor, boolean busy,
                       int marks,boolean neutral,int refusals,int received,long retryAt,long truceUntil,long recoveryUntil,
                       boolean forcedCash,boolean city,UUID parent) {
        public Side(UUID id,String name,int color,int plots,int online,boolean neighbor,boolean busy,
                    int marks,boolean neutral,int refusals,int received,long retryAt,long truceUntil,long recoveryUntil,
                    boolean forcedCash){
            this(id,name,color,plots,online,neighbor,busy,marks,neutral,refusals,received,retryAt,truceUntil,recoveryUntil,
                    forcedCash,false,null);
        }
        public Side(UUID id,String name,int color,int plots,int online,boolean neighbor,boolean busy,
                    int marks,boolean neutral,int refusals,int received,long retryAt,long truceUntil,long recoveryUntil) {
            this(id,name,color,plots,online,neighbor,busy,marks,neutral,refusals,received,retryAt,truceUntil,recoveryUntil,false);
        }
        public Side(UUID id,String name,int color,int plots,int online,boolean neighbor,boolean busy,
                    int marks,boolean neutral,int refusals,int received,long retryAt) {
            this(id,name,color,plots,online,neighbor,busy,marks,neutral,refusals,received,retryAt,0,0);
        }
        public Side(UUID id,String name,int color,int plots,int online,boolean neighbor,boolean busy) {
            this(id,name,color,plots,online,neighbor,busy,plots,false,0,0,0);
        }
    }
    public record Log(long time, String kind, UUID state, CityPlot plot) {}
    public record Quote(long total,long available,long debt,long tariff) {
        public Quote(long total,long available,long debt) { this(total,available,debt,total); }
    }

    /** Public snapshot, never contains a player's combat tag or a country's treasury. */
    public record Field(String status,long remaining,UUID absent,long since,boolean requested) {
        public static final Field NONE=new Field("",0,null,0,false);
        public boolean waiting() { return status.equals("link") || status.equals("return"); }
        public boolean quiet() { return status.equals("quiet"); }
        public boolean canEnd(UUID own,long now) {
            return quiet() && absent!=null && !absent.equals(own) && now-since>=3L*86400000;
        }
    }

    /** A positive score favours A. During occupation turn identifies the attacking country. */
    public record Battle(UUID id, UUID a, UUID b, Phase phase, long revision, UUID turn, CityPlot target,
                         long heldMillis, int score, long deadline, long battleEnds, int attackers, int defenders,
                         List<Log> log, UUID winner, UUID peaceBy, int controlledA, int controlledB,
                         List<Cell> cells, long damages, long fine, long restoration, long debt,
                         Quote quote, boolean negotiated, boolean reparations, Field field, WarDominance dominance) {
        public Battle(UUID id,UUID a,UUID b,Phase phase,long revision,UUID turn,CityPlot target,
                      long heldMillis,int score,long deadline,long battleEnds,int attackers,int defenders,
                      List<Log> log,UUID winner,UUID peaceBy,int controlledA,int controlledB,List<Cell> cells,
                      long damages,long fine,long restoration,long debt,Quote quote,boolean negotiated,boolean reparations,Field field) {
            this(id,a,b,phase,revision,turn,target,heldMillis,score,deadline,battleEnds,attackers,defenders,
                    log,winner,peaceBy,controlledA,controlledB,cells,damages,fine,restoration,debt,quote,negotiated,reparations,field,null);
        }
        public Battle(UUID id,UUID a,UUID b,Phase phase,long revision,UUID turn,CityPlot target,
                      long heldMillis,int score,long deadline,long battleEnds,int attackers,int defenders,
                      List<Log> log,UUID winner,UUID peaceBy,int controlledA,int controlledB,List<Cell> cells,
                      long damages,long fine,long restoration,long debt,Quote quote,boolean negotiated,boolean reparations) {
            this(id,a,b,phase,revision,turn,target,heldMillis,score,deadline,battleEnds,attackers,defenders,
                    log,winner,peaceBy,controlledA,controlledB,cells,damages,fine,restoration,debt,quote,negotiated,reparations,Field.NONE);
        }
        public Battle(UUID id,UUID a,UUID b,Phase phase,long revision,UUID turn,CityPlot target,
                      long heldMillis,int score,long deadline,long battleEnds,int attackers,int defenders,
                      List<Log> log,UUID winner,UUID peaceBy,int controlledA,int controlledB,List<Cell> cells,
                      long damages,long fine,long restoration,long debt,Quote quote,boolean negotiated) {
            this(id,a,b,phase,revision,turn,target,heldMillis,score,deadline,battleEnds,attackers,defenders,
                    log,winner,peaceBy,controlledA,controlledB,cells,damages,fine,restoration,debt,quote,negotiated,false);
        }
        public Battle { log = List.copyOf(log); cells = List.copyOf(cells); }
        public Battle(UUID id,UUID a,UUID b,Phase phase,long revision,UUID turn,CityPlot target,
                      long heldMillis,int score,long deadline,long battleEnds,int attackers,int defenders,
                      List<Log> log,UUID winner,UUID peaceBy,int controlledA,int controlledB,List<Cell> cells,
                      long damages,long fine,long restoration,long debt) {
            this(id,a,b,phase,revision,turn,target,heldMillis,score,deadline,battleEnds,attackers,defenders,
                    log,winner,peaceBy,controlledA,controlledB,cells,damages,fine,restoration,debt,null,false);
        }
        public Battle withQuote(Quote value,boolean hasTerms) {
            return new Battle(id,a,b,phase,revision,turn,target,heldMillis,score,deadline,battleEnds,attackers,defenders,
                    log,winner,peaceBy,controlledA,controlledB,cells,damages,fine,restoration,debt,value,hasTerms,reparations,field,dominance);
        }
        public Battle(UUID id, UUID a, UUID b, Phase phase, long revision, UUID turn, CityPlot target,
                      long heldMillis, int score, long deadline, long battleEnds, int attackers, int defenders,
                      List<Log> log, UUID winner) {
            this(id,a,b,phase,revision,turn,target,heldMillis,score,deadline,battleEnds,attackers,defenders,
                    log,winner,null,0,0,List.of(),0,0,0,0);
        }
        public boolean involves(UUID state) { return a.equals(state) || b.equals(state); }
        public UUID other(UUID state) { return a.equals(state) ? b : b.equals(state) ? a : null; }
    }

    public Battle mine() {
        Battle recent = null;
        for (Battle battle : battles) if (battle.involves(own)) {
            if (battle.phase != Phase.FINISHED) return battle;
            if (recent == null) recent = battle;
        }
        return recent;
    }

    public Side side(UUID id) {
        for (var side : sides) if (side.id.equals(id)) return side;
        return null;
    }
}
