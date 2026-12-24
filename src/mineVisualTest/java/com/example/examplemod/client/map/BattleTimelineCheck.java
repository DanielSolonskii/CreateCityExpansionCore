package com.example.examplemod.client.map;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView.Battle;
import com.example.examplemod.city.WarView.Log;
import com.example.examplemod.city.WarView.Phase;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

final class BattleTimelineCheck {
    private static final UUID A=new UUID(1,1),B=new UUID(2,2);
    private static final ResourceLocation WORLD=ResourceLocation.withDefaultNamespace("overworld");
    private static final CityPlot P=new CityPlot(WORLD,-4,2);
    private static int checks;

    private static void require(boolean value,String key) {
        if (!value) throw new AssertionError(key);
        checks++;
    }

    private static Battle battle(Phase phase,int defenders,Log... events) {
        return new Battle(A,A,B,phase,1,A,P,113000,0,0,0,2,defenders,List.of(events),null);
    }

    static void run() throws IOException {
        var clock=new BattleTimeline();
        var disputed=battle(Phase.ATTACK,1);
        require(BattleTimeline.disputed(disputed),"contested target");
        require(!BattleTimeline.disputed(battle(Phase.ATTACK,0)),"unopposed");
        require(!BattleTimeline.disputed(battle(Phase.PAUSED,1)),"paused");
        // Neither the presence of defenders nor the passage of time is a shot.
        for(long time:new long[]{3000,6060,6070,2999,9001,9030,21000,24400})
            require(clock.consume(disputed,WORLD,time)==null,"no invented gunfire at "+time);
        var a=new Log(5500,"TARGET",A,P);
        var b=new Log(5500,"CONTEST",B,P);
        var combat=battle(Phase.ATTACK,1,b,a);
        require(clock.consume(combat,WORLD,5600)==b,"contest wins over simultaneous start");
        require(clock.consume(combat,WORLD,5700)==null,"no duplicate snapshots");
        var c=new Log(6000,"CAPTURE",A,P);
        var triumph=battle(Phase.FINISHED,0,new Log(6000,"TRIUMPH",A,null),c,b,a);
        require(clock.consume(triumph,WORLD,6100)==c,"capture before triumph");
        require(clock.consume(combat,WORLD,6200)==null,"old sample discarded");
        require(new BattleTimeline().consume(triumph,WORLD,9000)==null,"no stale effects");
        require(new BattleTimeline().consume(combat,ResourceLocation.withDefaultNamespace("the_end"),5600)==null,"dimension filter");
        require(BattleTimeline.cue(new Log(7000,"RESET",A,P))==BattleTimeline.Cue.RESET,"lost hold");
        require(BattleTimeline.cue(new Log(7010,"CLEAR",A,P))==BattleTimeline.Cue.RELEASE,"hold resumed");
        require(BattleTimeline.cue(new Log(7020,"PEACE",A,null))==null,"no battle sound for unrelated messages");
        for (int r:new int[]{6,10,24,44,75,160}) for (int y=0;y<240;y+=5) {
            int top=BattleTimeline.badgeTop(y,r,20,220);
            require(top>=21 && top+14<220,"timer in viewport");
            if (y-r>=41 || y+r+22<220)
                require(top+14<y-r || top>y+r,"timer clear of cell");
        }
        var path=Files.createTempFile("ccec-battle-prefs", ".properties");
        try {
            Files.writeString(path,"reducedMotion=true\n");
            var old=new MinimapPreferences(path);
            require(old.reducedMotion && old.battleSounds,"legacy settings");
            old.battleSounds=false;
            old.save();
            var saved=new MinimapPreferences(path);
            require(!saved.battleSounds && saved.reducedMotion,"sound toggle survives reopening");
        } finally { Files.deleteIfExists(path); }
        System.out.println("PASS: "+checks+" battle signals, cue timing, map badges and preferences");
    }
}
