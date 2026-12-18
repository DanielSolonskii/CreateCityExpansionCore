package com.example.examplemod.client.map;

import com.example.examplemod.city.CityColors;
import com.example.examplemod.city.WarView;
import java.util.UUID;

/** Leave distinctive flags intact. Similar combatants receive a local pair of contrasting inks. */
public final class WarPalette {
    private WarPalette() {}
    private static final int JADE=0xff62bd9e, VERMILION=0xffef865c;

    public static int color(WarView view,WarView.Battle war,UUID state) {
        var side=view==null || state==null?null:view.side(state);
        if (side==null) return 0xffffe7ae;
        int base=CityColors.lift(side.color(),105);
        var other=war==null || !war.involves(state)?null:view.side(war.other(state));
        if (other!=null && similar(base,CityColors.lift(other.color(),105))) {
            UUID first=war.involves(view.own())?view.own():war.a();
            return state.equals(first)?JADE:VERMILION;
        }
        return CityColors.argb(base,255);
    }

    private static boolean similar(int a,int b) {
        int dr=(a>>16&255)-(b>>16&255),dg=(a>>8&255)-(b>>8&255),db=(a&255)-(b&255);
        return dr*dr+dg*dg+db*db<90*90;
    }
}
