package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarChronicle.*;
import net.minecraft.client.Minecraft;
import java.util.*;

final class WarChronicleScenes {
    private WarChronicleScenes(){}
    static void open(String id){
        UUID a=new UUID(1,1),b=new UUID(1,2),war=new UUID(2,1),p=new UUID(3,1);
        String first="Медная республика",second="Северный союз";
        long end=1_798_000_000_000L;
        var events=List.of(new Entry(end-335000000L,"DECLARE",a),new Entry(end-318000000L,"FORCED",null),
                new Entry(end-315000000L,"CAPTURE",a),new Entry(end-25100000L,"REPULSE",b),
                new Entry(end,"SUPREMACY",a),new Entry(end+300000,"ANNEX",a));
        var members=List.of(new Member(p,a,"Mednik",9),new Member(new UUID(3,2),b,"Ferro",2),
                new Member(new UUID(3,3),a,"Vega",64),new Member(new UUID(3,4),b,"Margo",128),
                new Member(new UUID(3,5),a,"Tramvai",16));
        boolean live=id.equals("gazette-live");
        var issue=new Issue(war,a,b,first,second,live?0:end,18,4,live?0:3,live?null:b,
                live?events.subList(0,4):events,live?List.of():members);
        var awards=Arrays.stream(Medal.values()).filter(m->m!=Medal.WILL && m!=Medal.SUPPLY)
                .map(m->new Award(m,war,end,first,second)).toList();
        var screen=new WarChronicleScreen(null,p,id.equals("gazette-medals"));
        Minecraft.getInstance().setScreen(screen);
        screen.display(new Page(0,11,issue,true,p,"Mednik",5,awards));
    }
}
