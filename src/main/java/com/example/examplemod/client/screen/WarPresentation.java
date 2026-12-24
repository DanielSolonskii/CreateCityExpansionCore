package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarView.Action;
import com.example.examplemod.city.WarView.Battle;
import com.example.examplemod.city.WarView.Phase;
import com.example.examplemod.city.WarView.Side;
import com.example.examplemod.city.WarView.Quote;
import com.example.examplemod.city.CityPlot;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.UUID;

/** Pure projections for the war room. The server validates every order again. */
final class WarPresentation {
    private WarPresentation() {}

    static String clock(long deadline,long now) {
        long seconds = Math.max(0,Math.ceilDiv(deadline-now,1_000L));
        return (seconds>=3600 ? seconds/3600+":" : "")+two(seconds/60%60)+":"+two(seconds%60);
    }

    private static String two(long n) { return n<10 ? "0"+n : Long.toString(n); }

    static int controlled(Battle battle,UUID state) {
        if (!involved(battle,state)) return 0;
        return state.equals(battle.a()) ? battle.controlledA() : battle.controlledB();
    }

    static boolean timed(Phase phase) {
        return phase==Phase.OFFER || phase==Phase.PREPARE;
    }

    static boolean live(Battle b) { return b!=null && b.phase()!=Phase.FINISHED; }

    static boolean involved(Battle b, UUID id) { return b!=null && id!=null && b.involves(id); }

    static boolean hasFront(Battle b) { return live(b) && b.phase()!=Phase.OFFER; }

    /** A later border decision must not replace the original victory or its timestamp. */
    static WarView.Log outcomeLog(Battle b) {
        for (var entry:b.log()) {
            switch (entry.kind()) {
                case "ANNEX","WAIVE","LAPSED" -> {}
                default -> { return entry; }
            }
        }
        return null;
    }

    static boolean rally(Battle b) { return b.phase()==Phase.PAUSED && b.battleEnds()>0; }

    static ResourceLocation destination(ResourceLocation player,WarView view,CityPlot target) {
        return target!=null?target.dimension():view==null?player:view.dimension();
    }

    /** A specific selection never silently becomes another war on a later refresh. */
    static Battle focus(WarView view,UUID selected) {
        if (view==null) return null;
        if (selected!=null) {
            for (var b:view.battles()) if (selected.equals(b.id())) return hasFront(b)?b:null;
            return null;
        }
        var mine=view.mine();
        if (mine!=null) return hasFront(mine)?mine:null;
        for (var b:view.battles()) if (hasFront(b)) return b;
        return null;
    }

    static UUID absent(WarView view,Battle battle) {
        var a=view.side(battle.a());
        var b=view.side(battle.b());
        if (a==null || b==null || (a.online()==0)==(b.online()==0)) return null;
        return a.online()==0?a.id():b.id();
    }

    static boolean matches(Action action,Battle battle,UUID war,long revision,Quote quote) {
        if (action.challenge() || action.policy()) return true;
        if (battle==null || !battle.id().equals(war) || battle.revision()!=revision) return false;
        if (action==Action.PEACE_ACCEPT && battle.negotiated()) return false;
        return action!=Action.SURRENDER || Objects.equals(quote,battle.quote());
    }

    static int preserveLogPosition(int scroll,Battle old,Battle next) {
        if (scroll==0 || old==null || next==null || !old.id().equals(next.id())) return scroll;
        int offset=scroll;
        for (var log:old.log()) {
            int height=log.plot()==null?44:58;
            if (offset<height) {
                int top=0;
                for (var item:next.log()) {
                    if (item.equals(log)) return top+offset;
                    top+=item.plot()==null?44:58;
                }
                break;
            }
            offset-=height;
        }
        return scroll;
    }

    static String blocked(WarView view, Side opponent) {
        if (view==null) return "loading";
        var me=view.own()==null ? null : view.side(view.own());
        if (view.policy()!=null && view.policy().neutral()) return "neutral_city";
        if (me==null) return "spectator";
        if (opponent==null || opponent.id().equals(me.id())) return "pick";
        if (opponent.neutral()) return "neutral_state";
        if (opponent.truceUntil()>view.updated()) return "truce";
        if (Math.max(me.recoveryUntil(),opponent.recoveryUntil())>view.updated()) return "recovering";
        if (opponent.retryAt()>view.updated()) return "cooldown";
        if (me.busy() || opponent.busy()) return "occupied";
        if (me.plots()==0 || opponent.plots()==0) return "no_land";
        if (!opponent.neighbor()) return "no_border";
        if (!view.commander()) return "authority";
        return "";
    }

    static boolean canRespond(Battle battle, UUID own, boolean commander, Action action) {
        if (!commander || !live(battle) || !involved(battle,own)) return false;
        if (battle.phase()==Phase.OFFER)
            return own.equals(battle.a()) ? action==Action.WITHDRAW : action==Action.ACCEPT || action==Action.DECLINE;
        return switch(action) {
            case SURRENDER -> true;
            case PEACE_OFFER -> battle.peaceBy()==null;
            case PEACE_WITHDRAW -> own.equals(battle.peaceBy());
            case PEACE_ACCEPT, PEACE_REJECT -> battle.other(own).equals(battle.peaceBy());
            default -> false;
        };
    }

    static boolean permitted(WarView view,Battle battle,Side opponent,Action action) {
        if (action.policy()) {
            var p=view==null?null:view.policy();
            return p!=null && p.mayor() && p.neutral()==(action==Action.MOBILIZE);
        }
        if (action.challenge()) return blocked(view,opponent).isEmpty() && (action==Action.REPARATIONS
                || !opponent.forcedCash() && view.side(view.own()).marks()>2 && opponent.marks()>2);
        if (view==null || battle==null || view.own()==null || opponent==null
                || !opponent.id().equals(battle.other(view.own()))) return false;
        if (action==Action.ULTIMATUM) {
            var d=battle.dominance();
            return view.commander() && d!=null && d.canIssue(view.own(),battle.phase(),battle.turn())
                    && battle.field().status().isEmpty();
        }
        if (action==Action.REQUEST_END || action==Action.END_ABSENCE) {
            var f=battle.field();
            return view.commander() && live(battle) && f.canEnd(view.own(),view.updated())
                    && (action==Action.REQUEST_END?!f.requested():f.requested() && view.updated()-f.since()>=7L*86400000);
        }
        if (action==Action.ACCEPT && !acceptIssue(view,opponent).isEmpty()) return false;
        return canRespond(battle,view.own(),view.commander(),action);
    }

    static String acceptIssue(WarView view,Side opponent) {
        Side own=view.side(view.own());
        if (own==null || opponent==null || !opponent.neighbor()) return "no_border";
        if (opponent.truceUntil()>view.updated()) return "truce";
        if (Math.max(own.recoveryUntil(),opponent.recoveryUntil())>view.updated()) return "recovering";
        if (own.online()==0 || opponent.online()==0) return "offline";
        return "";
    }
}
