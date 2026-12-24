package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarEpilogue.Tone;
import com.example.examplemod.client.CommunityFeedbackSettings.Option;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.WarHud;
import com.example.examplemod.client.map.MinimapClient;
import com.example.examplemod.mixin.BossHealthOverlayAccessor;
import com.example.examplemod.network.CampaignNetwork.Bulletin;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import static com.example.examplemod.client.screen.CommunityStyle.*;

/** A short public ribbon. Never steals the mouse or interrupts another battle. */
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class WarCeremony {
    private WarCeremony() {}
    private record Entry(Bulletin news,long expires) {}
    private record Key(UUID id,boolean border) {}
    private static final ArrayDeque<Entry> queue=new ArrayDeque<>();
    private static final LinkedHashSet<Key> seen=new LinkedHashSet<>();
    private static final int HOLD=6200;
    private static long start;
    private static int played;
    private static final long PRESENT=2200;
    private static boolean awarded;

    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) {
        queue.clear();seen.clear();start=0;
    }
    public static void accept(Bulletin b) {
        if(!seen.add(new Key(b.war(),b.tone()==Tone.BORDERS)))return;
        if(seen.size()>64)seen.removeFirst();
        CommunityFx.load();
        if(queue.size()<4 && CommunityFx.feedback.banners(false,System.currentTimeMillis()))
            queue.addLast(new Entry(b,Util.getMillis()+30_000));
    }
    static void read(UUID war) {
        if(!queue.isEmpty() && queue.getFirst().news().war().equals(war))start=0;
        queue.removeIf(e->e.news().war().equals(war));
    }
    static Component tr(String key,Object... values) {
        return WarCampaignScreen.tr("finale."+key,values);
    }
    static int ink(Tone tone) {
        return switch(tone) {
            case DEFEAT -> 0xffff947b;
            case PEACE -> 0xff89dfbb;
            case BORDERS -> 0xffe6b278;
            default -> 0xffffce75;
        };
    }
    static void symbol(GuiGraphics g,Tone tone,int x,int y) {
        if(tone==Tone.PEACE) {
            // Folded parchment with a jade seal.
            g.fill(x-6,y-7,x+6,y+7,0xffcb9752);
            g.fill(x-5,y-6,x+5,y+5,0xffffe7b0);
            g.fill(x-7,y-7,x+7,y-5,0xfff3bd72);
            g.fill(x-3,y-3,x+4,y-2,0xff905d3b);
            g.fill(x-3,y-1,x+2,y,0xff905d3b);
            g.fill(x+2,y+4,x+4,y+9,0xff377865);
            g.fill(x+5,y+4,x+7,y+8,0xff377865);
            g.fill(x+1,y+2,x+8,y+6,0xff53a986);
            g.fill(x+2,y+1,x+7,y+7,0xff64c29e);
            g.fill(x+3,y+2,x+5,y+4,0xffceffdf);
        } else if(tone==Tone.DEFEAT) {
            for(int i=-7;i<=7;i++){
                int depth=8-Math.abs(i)*2/3;
                g.fill(x+i,y-7,x+i+1,y+depth,0xffbc6552);
                if(Math.abs(i)<6)g.fill(x+i,y-5,x+i+1,y+depth-2,0xff5d342e);
            }
            for(int i=-4;i<=4;i++)g.fill(x+i,y+1-Math.abs(i),x+i+1,y+4-Math.abs(i),ink(tone));
        } else WarMotion.draw(g,tone==Tone.VICTORY?WarMotion.Mark.MEDAL:WarMotion.Mark.FLAG,x,y);
    }
    static Component title(Tone tone) {
        return tr("title."+tone.name().toLowerCase(Locale.ROOT));
    }
    private static void sound(Tone tone,long elapsed) {
        if(played>=3 || elapsed<played*220L)return;
        int n=(int)Math.min(2,elapsed/220);
        played=n+1;
        var prefs=CommunityFx.feedback;
        if(elapsed>690 || !MinimapClient.settings().battleSounds || CommunityFx.volume<=0
                || !prefs.enabled(Option.EVENTS) || prefs.enabled(Option.DO_NOT_DISTURB)
                || prefs.snoozed(System.currentTimeMillis()))return;
        if(tone==Tone.PEACE || tone==Tone.BORDERS){
            played=3;
            com.example.examplemod.client.map.BattleSound.SEAL.play();
            return;
        }
        float pitch=switch(tone) {
            case VICTORY -> n==0?.75f:n==1?1.12f:1.5f;
            case DEFEAT -> n==0?1f:n==1?.75f:.63f;
            case PEACE -> n==0?.84f:n==1?1.06f:1.26f;
            case RESULT -> n==0?.75f:n==1?1f:1.12f;
            case BORDERS -> n==0?1f:n==1?1.25f:1.5f;
        };
        var instrument=tone==Tone.PEACE || tone==Tone.BORDERS?SoundEvents.NOTE_BLOCK_CHIME:SoundEvents.NOTE_BLOCK_BELL;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                instrument.value(),pitch,CommunityFx.volume*(tone==Tone.RESULT?.40f:.65f)));
    }
    public static boolean deferTips() {
        if(queue.isEmpty() || WarHud.current()!=null)return false;
        long now=Util.getMillis();
        return now<queue.getFirst().expires() && (start==0 || now-start<HOLD)
                && CommunityFx.feedback.banners(false,System.currentTimeMillis());
    }
    @SubscribeEvent public static void render(RenderGuiEvent.Post event) {
        if(queue.isEmpty())return;
        var mc=Minecraft.getInstance();
        long now=Util.getMillis();
        while(!queue.isEmpty() && (queue.getFirst().expires()<now || start!=0 && now-start>=HOLD)) {
            queue.removeFirst();start=0;
        }
        if(queue.isEmpty() || mc.player==null || !mc.player.isAlive() || mc.screen!=null || mc.options.hideGui
                || mc.getDebugOverlay().showDebugScreen() || WarHud.current()!=null
                || !CommunityFx.feedback.banners(false,System.currentTimeMillis()))return;
        if(start==0){start=now;played=0;awarded=false;}
        var b=queue.getFirst().news();
        sound(b.tone(),now-start);
        if(!awarded && b.honors()!=0 && now-start>=PRESENT){
            awarded=true;
            if(now-start<PRESENT+650)com.example.examplemod.client.map.BattleSound.HONOR.play();
        }
        ribbon(event.getGuiGraphics(),b,now-start);
    }
    static void ribbon(GuiGraphics g,Bulletin b,long elapsed) {
        var mc=Minecraft.getInstance();
        var font=mc.font;
        int w=Math.min(g.guiWidth()-16,326),x=(g.guiWidth()-w)/2;
        if(w<150)return;
        double motion=CommunityFx.reduced || MinimapClient.settings().reducedMotion?1:
                Math.clamp(Math.min(elapsed,HOLD-elapsed)/350.0,0,1);
        int bars=((BossHealthOverlayAccessor)mc.gui.getBossOverlay()).ccec$events().size();
        int top=bars==0?9:Math.min(g.guiHeight()/3+9,6+19*bars);
        int y=top-(int)((bars==0?56:4)*Math.pow(1-motion,3)),color=ink(b.tone());
        panel(g,x,y,w,45);
        int lead=(int)((w-24)*Math.clamp(1-elapsed/(double)HOLD,0,1));
        g.fill(x+12,y+42,x+12+lead,y+43,color);
        boolean honor=b.honors()!=0 && elapsed>=PRESENT;
        if(honor){
            int lift=WarFeedback.motion()?(int)Math.clamp((elapsed-PRESENT)/16,0,10):10;
            WarMotion.draw(g,WarMotion.Mark.MEDAL,x+20,y+31-lift);
        }else {
            symbol(g,b.tone(),x+20,y+21);
            if(b.tone()==Tone.PEACE || b.tone()==Tone.BORDERS)
                WarFeedback.stamp(g,x+25,y+27,elapsed-220,color);
        }
        if(w>245)WarMotion.banner(g,x+w-33,y+10,color,true);
        int room=w-(w>245?80:47),mid=x+36+room/2;
        var line=b.tone()==Tone.PEACE?tr("pair",b.first(),b.second()):
                b.tone()==Tone.BORDERS?tr("gain",b.first(),b.plots()):tr("winner",b.first());
        var sub=b.pending()?tr("pending"):b.plots()>0?tr("moved",b.plots()):tr("chat");
        if(honor){
            for(var medal:com.example.examplemod.city.WarChronicle.Medal.values()){
                if((b.honors()&medal.bit)==0)continue;
                int extra=Integer.bitCount(b.honors())-1;
                line=Component.translatable("gui.createcityexpansioncore.chronicle.medal."+medal.key())
                        .append(extra>0?"  +"+extra:"");
                break;
            }
        }
        var heading=honor?WarFeedback.tr("honor"):title(b.tone());
        g.drawCenteredString(font,WorldMapChrome.fit(font,heading,room),mid,y+6,honor?WarFeedback.GOLD:color);
        g.drawCenteredString(font,WorldMapChrome.fit(font,line,room),mid,y+18,TEXT);
        g.drawCenteredString(font,WorldMapChrome.fit(font,sub,room),mid,y+30,MUTED);
    }
}
