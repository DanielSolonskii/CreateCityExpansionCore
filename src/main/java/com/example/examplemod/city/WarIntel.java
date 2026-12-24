package com.example.examplemod.city;

import com.example.examplemod.city.WarView.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;

/** One side's anonymous, expiring report. Ages are seconds, never client/server clock offsets. */
public record WarIntel(int band,int sector,int heading,int age,int cannon,int cannonAge,int wall,int wallAge) {
    public static final int FRESH=8,LIFE=35;
    public static final WarIntel NONE=new WarIntel(0,-1,-1,LIFE,-1,LIFE,-1,LIFE);
    public boolean seen(){return band>0 && age<LIFE;}
    public boolean empty(){return !seen() && cannon<0 && wall<0;}
    public WarIntel older(int seconds) {
        if(seconds<=0 || empty())return this;
        if(seconds>=LIFE)return NONE;
        boolean people=age+seconds<LIFE,guns=cannonAge+seconds<LIFE,walls=wallAge+seconds<LIFE;
        return new WarIntel(people?band:0,people?sector:-1,people?heading:-1,people?age+seconds:LIFE,
                guns?cannon:-1,guns?cannonAge+seconds:LIFE,walls?wall:-1,walls?wallAge+seconds:LIFE);
    }
    public void write(RegistryFriendlyByteBuf buf) {
        buf.writeByte(band);buf.writeByte(sector);buf.writeByte(heading);buf.writeByte(age);
        buf.writeByte(cannon);buf.writeByte(cannonAge);buf.writeByte(wall);buf.writeByte(wallAge);
    }
    public static WarIntel read(RegistryFriendlyByteBuf buf) {
        return new WarIntel(buf.readByte(),buf.readByte(),buf.readByte(),buf.readByte(),
                buf.readByte(),buf.readByte(),buf.readByte(),buf.readByte());
    }
    /** The height of the battlefield and a breach outside a sealed city are public objectives.
     * For ordinary plots the point is the centre, not the first entrant's X/Z. */
    static BlockPos marker(CityPlot plot,BlockPos anchor){
        return plot!=null && anchor!=null && plot.contains(anchor.getX(),anchor.getZ())
                ?new BlockPos(plot.centerX(),anchor.getY(),plot.centerZ()):anchor;
    }
    public static boolean active(Battle b){return b.phase()!=Phase.OFFER && b.phase()!=Phase.FINISHED;}
    public static boolean hidden(WarView view,UUID state){
        return view!=null && state!=null && !state.equals(view.own())
                && view.battles().stream().anyMatch(b->active(b) && b.involves(state));
    }
    /** Preserve only the existence of an attack/contest for clocks and map effects.
     * Build the projection at the two outbound boundaries. Never pass it to scoring or saving. */
    public static WarView project(WarView v){
        var masked=new HashSet<UUID>();
        var battles=new ArrayList<Battle>();
        for(var b:v.battles()){
            if(!active(b)){battles.add(b);continue;}
            masked.add(b.a());masked.add(b.b());
            boolean ours=b.involves(v.own()),attacks=ours && v.own().equals(b.turn());
            battles.add(new Battle(b.id(),b.a(),b.b(),b.phase(),b.revision(),b.turn(),b.target(),b.heldMillis(),
                    b.score(),b.deadline(),b.battleEnds(),attacks?b.attackers():Math.min(1,b.attackers()),
                    ours&&!attacks?b.defenders():Math.min(1,b.defenders()),b.log(),b.winner(),b.peaceBy(),
                    b.controlledA(),b.controlledB(),b.cells(),b.damages(),b.fine(),b.restoration(),b.debt(),
                    b.quote(),b.negotiated(),b.reparations(),b.field(),b.dominance()));
        }
        masked.remove(v.own());
        if(masked.isEmpty())return v;
        var sides=v.sides().stream().map(s->!masked.contains(s.id())?s:
                new Side(s.id(),s.name(),s.color(),s.plots(),Math.min(1,s.online()),s.neighbor(),s.busy(),s.marks(),
                        s.neutral(),s.refusals(),s.received(),s.retryAt(),s.truceUntil(),s.recoveryUntil(),s.forcedCash(),s.city(),s.parent())).toList();
        return new WarView(v.dimension(),v.own(),v.commander(),sides,battles,v.landRevision(),v.result(),
                v.updated(),v.occupations(),v.debt(),v.policy());
    }
    public static WarCampaign.Page roster(WarCampaign.Page p,UUID own) {
        if(p==null || p.end()>0)return p;
        var members=p.soldiers().stream().filter(s->s.side().equals(own)).toList();
        return new WarCampaign.Page(p.start(),p.end(),p.captures(),p.returned(),p.repelled(),p.pages(),
                p.index(),p.events(),members,p.days(),p.moments());
    }
}
