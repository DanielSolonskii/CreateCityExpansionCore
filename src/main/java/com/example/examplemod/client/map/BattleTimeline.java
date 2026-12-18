package com.example.examplemod.client.map;

import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarView.Battle;
import com.example.examplemod.city.WarView.Phase;
import net.minecraft.resources.ResourceLocation;

/** Timing for the atlas only. Progress always comes from the authoritative heldMillis. */
final class BattleTimeline {
    static final int CYCLE=3000;
    static final int STALE=15_000;
    private static final int EVENT_WINDOW=2400;
    enum Cue { ATTACK, CONTEST, CAPTURE, RESET, VOLLEY }

    private long eventThrough=Long.MIN_VALUE, volleyThrough=Long.MIN_VALUE;

    static boolean disputed(Battle b) {
        return b.phase()==Phase.ATTACK && b.target()!=null && b.attackers()>0 && b.defenders()>0;
    }

    /** Test for a *new* impact crossing, never for a frame number. Skip missed beats on resume. */
    boolean volley(Battle b,long now,boolean eligible) {
        long beat=Math.floorDiv(now,CYCLE);
        if (beat<=volleyThrough) return false;
        boolean continuous=volleyThrough==beat-1;
        volleyThrough=beat;
        return continuous && eligible && disputed(b) && Math.floorMod(now,CYCLE)<230;
    }

    static int badgeTop(int y,int radius,int top,int bottom) {
        int above=y-Math.max(33,radius+20);
        int below=Math.max(top+1,y+Math.max(19,radius+6));
        if (above<top+1 && below+16<bottom) return below;
        return Math.clamp(above,top+1,Math.max(top+1,bottom-16));
    }

    /** Newest entries first. READY/TRIUMPH may share a timestamp with a capture.
     * Consume hidden and muted events too, so panning or unmuting never plays a backlog. */
    WarView.Log consume(Battle battle,ResourceLocation dimension,long now) {
        long previous=eventThrough;
        WarView.Log result=null;
        for (var event:battle.log()) {
            if (event.time()<=previous || now-event.time()>EVENT_WINDOW) break;
            if (event.time()>now) continue;
            eventThrough=Math.max(eventThrough,event.time());
            if (event.plot()==null || !dimension.equals(event.plot().dimension())) continue;
            if (result==null && cue(event)!=null) result=event;
        }
        return result;
    }

    static Cue cue(WarView.Log event) {
        return switch(event.kind()) {
            case "TARGET","CLEAR" -> Cue.ATTACK;
            case "CONTEST" -> Cue.CONTEST;
            case "CAPTURE" -> Cue.CAPTURE;
            case "RESET" -> Cue.RESET;
            default -> null;
        };
    }
}
