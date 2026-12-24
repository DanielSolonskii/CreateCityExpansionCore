package com.example.examplemod.client.screen;

import com.example.examplemod.city.*;
import com.example.examplemod.city.WarSettlement.*;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.network.CampaignNetwork.Reply;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Rendering fixture only. Never registers in the shipping client. */
final class CampaignScreens {
    static void open(String id,WarView v,CityPlot p) throws Exception {
        var b=v.battles().getFirst();var a=b.a();var rival=b.b();
        var war=b.id();
        var cells=new ArrayList<Cell>();
        boolean end=b.phase()==Phase.FINISHED;
        boolean annex=id.equals("campaign-choose") || id.equals("campaign-review");
        boolean proposal=id.equals("campaign-offer") || id.equals("campaign-counter");
        boolean returning=id.startsWith("campaign-return");
        long now=v.updated();
        for(int x=-9;x<10;x++)for(int z=-5;z<=5;z++) {
            if(x*x+z*z*2>103 || z==-4 && x<-4 || x>4 && z==4 || x==8 && z<1)continue;
            UUID title=x<(z>2?-1:z<-2?2:0)?a:rival;
            UUID controller=title.equals(rival) && (x<=0 || x<=2 && Math.abs(z)<=2)?a:title;
            if(returning && x==0 && z==0)controller=title;
            Kind kind=x==-4 && Math.abs(z)<=1 || x>3 && x<=6 && z==2?Kind.CITY:
                    x==-5 && z==-2 || x==2 && z==2?Kind.ESTATE:Kind.STATE;
            cells.add(new Cell(p.offset(x,z),title,controller,kind,false));
        }
        boolean pending=annex || id.equals("campaign-final-pending");
        var offer=new Terms(rival,end && b.winner()!=null?0:4500,List.of(p,p.offset(1,0)));
        var s=new View(war,a,rival,b.revision(),b.winner(),pending?now+83_000_000:0,proposal?rival:null,
                proposal || end && !pending?offer:null,3,4,cells,24500,17000,returning?Set.of(p):Set.of());
        if(!returning && !s.check(offer).equals("ok"))throw new AssertionError("Bad QA frontier "+s.check(offer));
        var events=List.of(new Log(now-15_000,end?b.winner()==null?"PEACE":"SUPREMACY":"PEACE_OFFER",a,null),
                new Log(now-215000,"CAPTURE",a,p.offset(1,0)),new Log(now-620000,"REPEL",rival,p.offset(2,1)),
                new Log(now-840000,"CAPTURE",a,p),new Log(now-86500000,"LIBERATE",rival,p.offset(1,2)),
                new Log(now-161500000,"CAPTURE",a,p.offset(1,2)),new Log(now-360000000,"ACCEPT",rival,null));
        var people=List.of(
                new WarCampaign.Soldier(UUID.randomUUID(),a,"Mednik",3100000,1630000,6,2,4,1,7,5,2,1),
                new WarCampaign.Soldier(UUID.randomUUID(),rival,"Ferro",2411000,1234000,5,1,3,0,6,4,4,0),
                new WarCampaign.Soldier(UUID.randomUUID(),a,"Vega",1120000,930000,3,0,3,0,4,3,1,2));
        var page=new WarCampaign.Page(now-360000000,end?now-15000:0,18,4,7,1,0,events,people);
        var changes=List.of(new Change(war,p,rival,a,now-30000,false),
                new Change(UUID.randomUUID(),p,a,rival,now-4300000000L,true));
        int tab=switch(id) {
            case "campaign-final","campaign-final-loss","campaign-final-neutral","campaign-final-pending","campaign-final-peace"->0;
            case "campaign-journal"->1;
            case "campaign-stats"->2;
            case "campaign-land"->4;
            default->3;
        };
        var constructor=WarCampaignScreen.class.getDeclaredConstructor(Screen.class,UUID.class,CityPlot.class,int.class);
        constructor.setAccessible(true);
        var screen=constructor.newInstance(null,war,tab==4?p:null,tab);
        var mc=Minecraft.getInstance();
        mc.setScreen(screen);
        var apply=WarCampaignScreen.class.getDeclaredMethod("apply",Reply.class);
        apply.setAccessible(true);
        apply.invoke(screen,new Reply(0,"view",v,page,s,changes,1));
        if(returning && !id.equals("campaign-return")) {
            var pick=WarCampaignScreen.class.getDeclaredMethod("selectReturn");
            pick.setAccessible(true);pick.invoke(screen);
            var draft=WarCampaignScreen.class.getDeclaredField("draft");
            draft.setAccessible(true);
            if(!new Terms(rival,0,List.of(p)).equals(draft.get(screen)))
                throw new AssertionError("Return shortcut did not select the historical plot");
            if(id.equals("campaign-return-sign")){
                var review=WarCampaignScreen.class.getDeclaredMethod("review",Command.class);
                review.setAccessible(true);review.invoke(screen,Command.PROPOSE);
            }
        }
        if(annex || id.equals("campaign-counter")){
            var edit=WarCampaignScreen.class.getDeclaredField("editing");edit.setAccessible(true);edit.set(screen,true);
            var update=WarCampaignScreen.class.getDeclaredMethod("update",Terms.class);
            update.setAccessible(true);
            update.invoke(screen,annex?offer:new Terms(rival,2800,List.of(p)));
        }
        if(id.equals("campaign-review")){
            var review=WarCampaignScreen.class.getDeclaredMethod("review",Command.class);
            review.setAccessible(true);review.invoke(screen,Command.ANNEX);
        }
        WarMapProbe.pointer(mc,2,2);
    }
    static void verify(WarCampaignScreen screen,String id)throws Exception {
        var current=WarCampaignScreen.class.getDeclaredField("finale");
        current.setAccessible(true);
        if(current.get(screen)==null)throw new AssertionError("Missing final report for "+id);
        int tab=id.endsWith("pending")?3:id.endsWith("peace")?2:1;
        int width=Math.min(815,screen.width-12),height=Math.min(476,screen.height-12);
        int x=(screen.width-width)/2+9+(width-18)*(2*tab-1)/6;
        int y=(screen.height-height)/2+height-41;
        var selected=WarCampaignScreen.class.getDeclaredField("tab");
        selected.setAccessible(true);
        if(!screen.mouseClicked(x,y,0) || selected.getInt(screen)!=tab)
            throw new AssertionError("Report button failed for "+id);
    }
}
