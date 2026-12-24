package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarDominance;
import com.example.examplemod.city.WarView.Action;
import com.example.examplemod.city.WarView.Phase;
import com.example.examplemod.city.WarView.Side;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.map.WarPalette;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.level.Level;

import static com.example.examplemod.client.screen.WarPresentation.*;

public final class WarPresentationCheck {
    private static int checks;
    private static void check(boolean pass,String reason) {
        if (!pass) throw new AssertionError(reason);
        checks++;
    }

    private static WarView.Battle snapshot(UUID a,UUID b,Phase phase,UUID peaceBy) {
        return new WarView.Battle(UUID.randomUUID(),a,b,phase,1,a,null,0,9,0,0,0,0,List.of(),null,
                peaceBy,127,411,List.of(),0,0,0,0);
    }

    public static void run() {
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        var me=new Side(a,"A",0,300,1,true,false);
        var foe=new Side(b,"B",1,15,1,true,false);
        var field=Level.OVERWORLD.location();
        var view=new WarView(field,a,true,List.of(me,foe),List.of(),3,"view",10);
        check(permitted(view,null,foe,Action.DECLARE),"one full side can still challenge");
        var forced=new Side(b,"B",1,15,1,true,false,15,false,2,0,10,0,0,true);
        check(!permitted(view,null,forced,Action.DECLARE) && permitted(view,null,forced,Action.REPARATIONS),
                "a forced financial challenge never offers territorial seizure");
        check(!permitted(view,null,me,Action.DECLARE),"cannot challenge own country");
        var full=new Side(b,"B",1,490,1,true,false);
        check(permitted(view,null,full,Action.DECLARE),"claim cap does not limit military control");
        check(!permitted(view,null,new Side(b,"B",1,3,1,false,false),Action.DECLARE),"no border");
        check(!permitted(view,null,new Side(b,"B",1,3,1,true,true),Action.DECLARE),"opponent is busy");
        var spectator=new WarView(field,null,false,view.sides(),List.of(),3,"view",10);
        check(!permitted(spectator,null,foe,Action.DECLARE),"observer cannot declare");
        var balance=new WarDominance(
                new WarDominance.Side(a,300,null,java.util.Set.of(),0,0,0,false),
                new WarDominance.Side(b,15,null,java.util.Set.of(),8,16,0,false),null,0);
        var advantage=new WarView.Battle(UUID.randomUUID(),a,b,Phase.READY,3,a,null,0,8,0,0,0,0,
                List.of(),null,null,308,7,List.of(),0,0,0,0,null,false,false,WarView.Field.NONE,balance);
        check(permitted(view,advantage,foe,Action.ULTIMATUM),"commanders can claim the threshold exactly");
        check(!permitted(spectator,advantage,foe,Action.ULTIMATUM)
                && !permitted(new WarView(field,a,false,view.sides(),List.of(),3,"view",10),advantage,foe,Action.ULTIMATUM)
                && !permitted(view,snapshot(a,b,Phase.READY,null),foe,Action.ULTIMATUM),
                "residents, observers and legacy views cannot issue ultimatums");
        check(clock(WarDominance.DURATION,0).equals("08:00") && clock(1,0).equals("00:01"),"honest countdown");
        var offer=new WarView.Battle(UUID.randomUUID(),b,a,Phase.OFFER,1,b,null,0,0,
                86_400_000,0,0,0,List.of(),null);
        check(permitted(view,offer,foe,Action.ACCEPT),"one participant on each side");
        check(permitted(view,offer,full,Action.ACCEPT),"two full states may start a war");
        var offline=new Side(b,"B",1,15,0,true,true);
        check(!permitted(view,offer,offline,Action.ACCEPT),"cannot accept offline challenge");
        check(permitted(view,offer,offline,Action.DECLINE),"decline remains available offline");
        check(!permitted(view,offer,me,Action.ACCEPT),"identity must still match selected row");
        check(canRespond(offer,b,true,Action.WITHDRAW),"sender can recall");
        check(!canRespond(offer,b,true,Action.ACCEPT),"sender cannot sign twice");
        check(canRespond(offer,a,true,Action.ACCEPT),"recipient can accept");
        check(canRespond(offer,a,true,Action.DECLINE),"recipient can refuse");
        var outsider=UUID.randomUUID();
        for (var phase:Phase.values()) {
            var war=snapshot(a,b,phase,null);
            var outgoing=snapshot(a,b,phase,a);
            var incoming=snapshot(a,b,phase,b);
            boolean active=phase!=Phase.OFFER && phase!=Phase.FINISHED;
            check(timed(phase)==(phase==Phase.OFFER || phase==Phase.PREPARE),"only challenge and muster count down");
            check(permitted(view,war,foe,Action.SURRENDER)==active,"surrender includes paused and preparing wars");
            check(permitted(view,incoming,foe,Action.SURRENDER)==active,"peace offer does not lock surrender");
            check(permitted(view,war,foe,Action.PEACE_OFFER)==active,"propose peace during a war");
            check(!permitted(view,incoming,foe,Action.PEACE_OFFER),"one offer at a time");
            check(!permitted(view,war,foe,Action.PEACE_ACCEPT),"no peace signature without proposal");
            check(!permitted(view,outgoing,foe,Action.PEACE_ACCEPT),"no peace with oneself");
            check(!permitted(view,outgoing,foe,Action.PEACE_REJECT),"sender cannot reject own offer");
            check(!permitted(view,incoming,foe,Action.PEACE_WITHDRAW),"cannot withdraw opponent's proposal");
            check(permitted(view,outgoing,foe,Action.PEACE_WITHDRAW)==active,"recall own offer");
            check(permitted(view,incoming,foe,Action.PEACE_ACCEPT)==active,"accept incoming offer");
            check(permitted(view,incoming,offline,Action.PEACE_REJECT)==active,"reject even when opponent offline");
            check(!permitted(view,incoming,me,Action.PEACE_ACCEPT),"no stale selection");
            for (var action:Action.values()) {
                check(!canRespond(incoming,a,false,action),"resident cannot command");
                check(!canRespond(incoming,outsider,true,action),"third party cannot command");
                check(!canRespond(incoming,null,true,action),"spectator cannot command");
            }
        }
        check(clock(10001,10000).equals("00:01"),"fractional second");
        check(clock(180000,0).equals("03:00"),"three-minute threshold");
        check(clock(10000,10001).equals("00:00"),"late packet");
        check(clock(86400000,0).equals("24:00:00"),"day-long offer");
        var active=snapshot(a,b,Phase.ATTACK,null);
        check(controlled(active,b)==411 && controlled(active,a)==127,"global control mirrors for opponent");
        check(controlled(active,outsider)==0 && controlled(active,null)==0,"neutral observers own no war cells");
        var elsewhere=new CityPlot(Level.NETHER.location(),87,-23);
        var clocked=new WarView.Battle(active.id(),a,b,Phase.PAUSED,3,a,elsewhere,179000,0,0,
                121000,2,1,List.of(),null);
        var awaitingView=new WarView(field,a,true,List.of(me,offline),List.of(clocked),3,"view",10);
        check(absent(awaitingView,clocked).equals(b),"only one missing side");
        check(absent(view,clocked)==null,"both present");
        check(rally(clocked) && !rally(active),"rally recognized by paused clock");
        check(clock(clocked.battleEnds(),1000).equals("02:00"),"two-minute common rally countdown");
        check(destination(field,awaitingView,clocked.target()).equals(Level.NETHER.location()),"explicit target wins over map and actor dimension");
        check(destination(Level.NETHER.location(),view,null).equals(field),"retain viewed map without explicit point");
        check(destination(field,null,elsewhere).equals(Level.NETHER.location()),"HUD route without cached map");
        check(elsewhere.centerX()==4375 && elsewhere.centerZ()==-1125,"remote objective exact coordinate regression");
        var finished=snapshot(a,b,Phase.FINISHED,null);
        var won=new WarView.Log(123,"TRIUMPH",a,elsewhere);
        for (var kind:List.of("ANNEX","WAIVE","LAPSED")) {
            var decided=new WarView.Battle(active.id(),a,b,Phase.FINISHED,4,null,null,0,0,123,0,0,0,
                    List.of(new WarView.Log(500,kind,a,null),won),a);
            check(won.equals(outcomeLog(decided)),"border decision preserves victory and time");
        }
        var stranger=snapshot(outsider,UUID.randomUUID(),Phase.ATTACK,null);
        for (var dormant:List.of(offer,finished)) {
            var split=new WarView(field,a,true,List.of(me,foe),List.of(dormant,stranger),3,"view",10);
            check(focus(split,dormant.id())==null,"inactive selection cannot redirect");
            check(focus(split,null)==null,"offer or archive has no current target");
            check(focus(split,stranger.id())==stranger,"explicit spectator choice followed");
            check(focus(split,UUID.randomUUID())==null,"missing selection cannot redirect");
        }
        check(focus(awaitingView,null)==clocked,"paused objective remains visible");
        var quote=new WarView.Quote(17000,6000,11000);
        var ordered=clocked.withQuote(quote,false);
        check(matches(Action.SURRENDER,ordered,ordered.id(),ordered.revision(),quote),"confirmed server quote");
        check(!matches(Action.SURRENDER,ordered,ordered.id(),ordered.revision(),new WarView.Quote(17000,5000,12000)),
                "changed treasury invalidates quote");
        check(!matches(Action.SURRENDER,ordered,ordered.id(),ordered.revision()-1,quote),"changed control invalidates review");
        check(!matches(Action.PEACE_ACCEPT,clocked.withQuote(null,true),clocked.id(),clocked.revision(),null),
                "a conditional treaty cannot be accepted as white peace");
        var captured=new WarView.Log(12,"CAPTURE",a,elsewhere);
        var queued=new WarView.Battle(active.id(),a,b,Phase.ATTACK,3,a,elsewhere,179000,0,0,
                0,1,0,List.of(captured),null).withQuote(quote,false);
        var changed=new WarView.Battle(active.id(),a,b,Phase.ATTACK,3,a,elsewhere,179000,0,0,
                0,2,1,List.of(new WarView.Log(15,"CONTEST",b,elsewhere),captured),null).withQuote(quote,false);
        check(matches(Action.SURRENDER,changed,queued.id(),queued.revision(),queued.quote()),"defender movement keeps confirmation");
        check(preserveLogPosition(13,queued,changed)==71,"scroll follows event when new row arrives");
        check(preserveLogPosition(0,queued,changed)==0,"live feed stays on latest");
        check(WarPalette.color(view,active,a)!=WarPalette.color(view,active,b),"similar colours still distinct");
        var same=new WarView(field,b,false,List.of(me,new Side(b,"B",me.color(),5,1,true,true)),List.of(active),1,"view",0);
        check(WarPalette.color(same,active,b)!=WarPalette.color(same,active,a),"identical flags separated");
        check(WarPalette.color(same,active,b)==WarPalette.color(view,active,a),"allies consistently keyed when roles reverse");
        for (int w:new int[]{320,427,640,854,1280,1920})
            for (int h:new int[]{180,240,360,480,720,1080}) {
                var layout=AllianceLayout.calculate(w,h);
                var body=layout.body();
                check(body.height()>=258 && body.width()>=374,"front fits");
                for (int i=0;i<4;i++) {
                    var r=layout.tab(i);
                    var mapped=layout.screen(r,0);
                    check(r.contains(layout.localX(mapped.x()+mapped.width()/2.0),
                            layout.localY(mapped.y()+mapped.height()/2.0)),"scaled tab hit");
                }
            }
        System.out.println("PASS: "+checks+" war desk timing, peace permissions, control and responsive controls");
    }
}
