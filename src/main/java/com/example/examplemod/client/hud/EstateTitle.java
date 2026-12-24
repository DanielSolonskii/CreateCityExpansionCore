package com.example.examplemod.client.hud;

import com.example.examplemod.hud.WorldAffiliation;
import java.util.function.ToIntFunction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Reserve room for every identity before shortening the longest one. */
public final class EstateTitle {
    private EstateTitle() {}

    public static boolean matches(Component title) {
        return title.getContents() instanceof TranslatableContents t
                && (WorldAffiliation.ESTATE.equals(t.getKey()) || WorldAffiliation.STATE_ESTATE.equals(t.getKey()));
    }

    public static Component fit(Component title, int width, ToIntFunction<Component> measure) {
        if (!matches(title) || measure.applyAsInt(title)<=width) return title;
        var args=((TranslatableContents)title.getContents()).getArgs();
        if (args.length<2 || args.length>3) return title;
        var names=new Component[args.length];
        for (int i=0;i<args.length;i++) {
            if (!(args[i] instanceof Component name)) return title;
            names[i]=name;
        }
        var separator=Component.literal(" · ").withColor(0xDBCFB9);
        var labelled=Component.translatableWithFallback("gui.createcityexpansioncore.territory.estate_short",
                "Estate %s",names[0]).withColor(0xE2D9CA);
        for(int i=1;i<names.length;i++) labelled.append(separator).append(names[i]);
        if(measure.applyAsInt(labelled)<=width)return labelled;
        int room=width-(names.length-1)*measure.applyAsInt(separator);
        var sizes=new int[names.length];
        // Redistribute unused space from short names before fitting longer city or estate names.
        for(int remaining=names.length;remaining>0;remaining--){
            int shortest=-1;
            for(int i=0;i<names.length;i++)if(sizes[i]==0 && (shortest<0 ||
                    measure.applyAsInt(names[i])<measure.applyAsInt(names[shortest])))shortest=i;
            int granted=Math.min(Math.max(1,room/remaining),Math.max(1,measure.applyAsInt(names[shortest])));
            sizes[shortest]=granted;
            room-=granted;
        }
        var result=Component.empty();
        for(int i=0;i<names.length;i++){
            if(i!=0)result.append(separator);
            var name=names[i];
            String raw=name.getString();
            for(int n=raw.codePointCount(0,raw.length());n>0 && measure.applyAsInt(name)>sizes[i];n--)
                name=Component.literal(WorldAffiliation.shorten(raw,n)).setStyle(names[i].getStyle());
            result.append(name);
        }
        return result;
    }
}
