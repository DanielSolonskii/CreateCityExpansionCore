package com.example.examplemod.client;

import com.example.examplemod.city.*;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.network.WarSignal;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import java.util.UUID;

/** Match the personal signal to the displayed war, faction and objective before drawing. */
public final class WarIntelClient {
    private WarIntelClient(){}
    public static MutableComponent tr(String key,Object... values){
        return Component.translatable("gui.createcityexpansioncore.recon."+key,values);
    }
    public static WarIntel get(WarView view,Battle b){
        var s=WarHud.current();
        if(s==null || view==null || b==null || !b.involves(view.own()) || b.phase()!=Phase.ATTACK
                || !b.id().equals(s.war()) || b.target()==null || !b.target().equals(s.target())
                || s.attacking()!=view.own().equals(b.turn()))return WarIntel.NONE;
        return WarHud.intelligence(s);
    }
    public static String estimate(WarIntel intel){
        if(!intel.seen() || intel.age()>=WarIntel.FRESH)return "?";
        return switch(intel.band()){case 1->"~1";case 2->"2–3";case 3->"4+";default->"?";};
    }
    public static String forces(WarView view,Battle b,boolean attack) {
        UUID side=attack?b.turn():b.other(b.turn());
        if(!WarIntel.active(b) || side!=null && view!=null && side.equals(view.own()))
            return Integer.toString(attack?b.attackers():b.defenders());
        return estimate(get(view,b));
    }
    public static String roster(WarView view,Side s) {
        return WarIntel.hidden(view,s.id())?"?":Integer.toString(s.online());
    }
    public static Component where(int sector){
        return sector<9?tr("sector."+sector):tr("near",tr("sector."+(sector-9)));
    }
    public static Component line(WarIntel i){
        if(!i.seen())return tr("unknown");
        if(i.age()>=WarIntel.FRESH)return tr("old",tr("band."+i.band()),where(i.sector()),i.age());
        var result=tr("fresh",where(i.sector()),i.age());
        if(i.heading()>=0)result.append(" · ").append(tr("move."+i.heading()));
        return result;
    }
    public static Component detail(WarIntel i){
        var text=tr("tip");
        if(i.seen())text.append("\n").append(tr("contact",where(i.sector()),i.age()));
        if(i.cannon()>=0)text.append("\n").append(tr("gun",where(i.cannon()),i.cannonAge()));
        if(i.wall()>=0)text.append("\n").append(tr("wall",where(i.wall()),i.wallAge()));
        return text;
    }
}
