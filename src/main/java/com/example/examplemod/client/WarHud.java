package com.example.examplemod.client;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView.Phase;
import com.example.examplemod.client.map.BattleSound;
import com.example.examplemod.client.map.MinimapClient;
import com.example.examplemod.client.screen.PolishedWorldMapScreen;
import com.example.examplemod.network.WarSignal;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class WarHud {
    private WarHud() {}
    private static WarSignal current;
    private static long heartbeat, reminder, briefUntil, nextSound;
    private static int gained,lost;
    private static String notice="";

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }
    /** Map screens may be open, but never disclose a stale or disconnected objective. */
    public static WarSignal current() {
        return Util.getMillis()<heartbeat?current:null;
    }
    /** Reports keep ageing between heartbeats, including while the map is open. */
    public static com.example.examplemod.city.WarIntel intelligence(WarSignal signal){
        if(signal==null || signal!=current() || signal.phase()!=Phase.ATTACK || signal.target()==null)
            return com.example.examplemod.city.WarIntel.NONE;
        return signal.intel().older((int)Math.clamp((Util.getMillis()+12_000-heartbeat)/1000,0,35));
    }
    /** Let optional tips wait during close combat or a result banner without counting them as read. */
    public static boolean deferTips() {
        if (com.example.examplemod.client.screen.WarCeremony.deferTips()) return true;
        var mc=Minecraft.getInstance();
        if (!visible(mc)) return false;
        if (Util.getMillis()<briefUntil || Util.getMillis()<reminder) return true;
        return current.target()!=null && (mc.getWindow().getGuiScaledHeight()<280
                || current.seconds()>=165 || current.target().dimension().equals(mc.level.dimension().location())
                && mc.player.blockPosition().closerThan(current.anchor(),90));
    }
    private static boolean civilian;
    private static long changedAt;
    private static String effect="";
    private static int before;
    public static long transitionAge(){return Util.getMillis()-changedAt;}
    public static String transition(){return effect;}
    public static int previousSeconds(){return before;}

    public static void clear() {
        current=null;
        civilian=false;
        heartbeat=reminder=briefUntil=nextSound=changedAt=0;
        notice=effect="";
        before=0;
    }
    private static void hint(String key){
        var player=Minecraft.getInstance().player;
        if(player!=null)player.displayClientMessage(com.example.examplemod.client.screen.WarFeedback.tr(key),true);
    }
    @SubscribeEvent public static void inventory(ScreenEvent.Render.Post e){
        if(!(e.getScreen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen))return;
        var s=current();
        if(s==null && !civilian)return;
        var g=e.getGuiGraphics();
        if(g.guiHeight()<205)return;
        var f=Minecraft.getInstance().font;
        boolean covered=s!=null && s.status().insured();
        var label=com.example.examplemod.client.screen.WarFeedback.tr(covered?"gear":"ordinary");
        int x=(g.guiWidth()-f.width(label))/2;
        if(x<8)return;
        g.fill(x-6,1,g.guiWidth()-x+6,15,0xee25211d);
        g.drawString(f,label,x,4,covered?0xff86d9b3:0xffffbf72,false);
    }

    public static void accept(WarSignal signal) {
        if (signal.cue().equals("OPEN")) {
            var active=current();
            if (active!=null) PolishedWorldMapScreen.showWarFront(null,active.war(),active.target());
            return;
        }
        if (signal.phase()==Phase.FINISHED) {
            boolean neutral=signal.cue().equals("CIVIL");
            if(neutral && !civilian)hint("civil");
            else if(current()!=null && current.status().insured())hint("ordinary");
            clear();
            civilian=neutral;
            return;
        }
        civilian=false;
        long now=Util.getMillis();
        var old=current();
        boolean same=old!=null && old.war().equals(signal.war());
        boolean here=signal.samePoint(old);
        boolean urgent=here && signal.urgent() && old.seconds()<165;
        if(!same){notice=effect="";briefUntil=reminder=0;before=0;}
        if(!same || signal.status().insured()!=old.status().insured())
            hint(signal.status().insured()?"gear":"ordinary");
        if(signal.gained()>=0){
            gained=signal.gained();
            lost=signal.lost();
            briefUntil=now+12_000;
        }
        String change=signal.cue();
        if("CAPTURE".equals(change) && same)change=old.attacking()?"CAPTURE":"LOST";
        if(change.isEmpty() || "READY".equals(change)){
            change=here && !old.disputed() && signal.disputed()?"CONTEST":
                    here && old.disputed() && signal.running()?"CLEAR":
                    signal.status().counted() && (!here || !old.status().counted())?"JOIN":
                    here && old.status().counted() && !signal.status().counted() && !signal.status().delayed()?"LEFT":
                    here && signal.allies()>1 && old.allies()<2?"SUPPORT":
                    here && signal.intel().seen() && !old.intel().seen()?"SIGHT":urgent?"URGENT":"";
        }
        if(!change.isEmpty()){
            before=same?old.seconds():0;
            effect=change;
            changedAt=now;
            notice=switch(change){
                case "JOIN" -> signal.attacking()?"joined":"stopped";
                case "LEFT" -> "left";
                case "SUPPORT" -> "support";
                case "CONTEST" -> signal.attacking()?"contested":"stopped";
                case "URGENT" -> "urgent";
                case "RESET","CLEAR","CAPTURE","LOST","SIGHT","ULTIMATUM","REPULSE","PREPARE" ->
                        change.toLowerCase(java.util.Locale.ROOT);
                default -> "";
            };
            reminder=now+2450;
            if(Minecraft.getInstance().screen==null){
                var sound=switch(change){
                    case "CAPTURE" -> BattleSound.CAPTURE;
                    case "LOST" -> BattleSound.LOST;
                    case "TARGET","PREPARE","RALLY","RESUME","ACCEPT" -> BattleSound.ATTACK;
                    case "ULTIMATUM" -> BattleSound.EDICT;
                    case "CONTEST" -> BattleSound.CONTEST;
                    case "CLEAR" -> BattleSound.RELEASE;
                    case "JOIN","SUPPORT" -> BattleSound.JOIN;
                    case "SIGHT" -> BattleSound.SIGHT;
                    case "RESET","REPULSE" -> BattleSound.RESET;
                    default -> null;
                };
                if(sound!=null) sound.play();
            }
        }
        if(!signal.urgent() && notice.equals("urgent"))notice="";
        current=signal;
        heartbeat=now+12_000;
    }

    private static boolean visible(Minecraft mc) {
        return current!=null && mc.player!=null && mc.level!=null && mc.screen==null
                && !mc.options.hideGui && !mc.getDebugOverlay().showDebugScreen()
                && Util.getMillis()<heartbeat && mc.player.isAlive();
    }

    @SubscribeEvent public static void draw(RenderGuiEvent.Post event) {
        var mc=Minecraft.getInstance();
        if (!visible(mc)) return;
        long now=Util.getMillis();
        com.example.examplemod.client.screen.WarHudPanel.draw(event.getGuiGraphics(),current,
                now<briefUntil?gained:-1,lost,now<reminder?notice:"");
    }

    /** Depth-tested dashes and four corner flags. No level particles, blocks or collider changes. */
    @SubscribeEvent public static void boundary(RenderLevelStageEvent event) {
        if (event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var mc=Minecraft.getInstance();
        if (!visible(mc)) return;
        var point=current.target();
        var origin=current.anchor();
        boolean preview=point==null && current.status().task().equals("wall") && current.status().joining()==0;
        if(preview)origin=mc.player.blockPosition();
        else if(point==null || !mc.level.dimension().location().equals(point.dimension())
                || !mc.player.blockPosition().closerThan(origin,112))return;
        boolean gate=preview || !point.contains(origin.getX(),origin.getZ());
        int x=gate?origin.getX()-8:point.minX(),z=gate?origin.getZ()-8:point.minZ();
        int width=gate?17:CityPlot.PLOT_SIZE;
        int min=origin.getY()-6,max=origin.getY()+6;
        double y=Math.clamp(mc.player.getY(),min,max)+.08;
        var pose=event.getPoseStack();
        var camera=event.getCamera().getPosition();
        pose.pushPose();
        pose.translate(-camera.x,-camera.y,-camera.z);
        var source=mc.renderBuffers().bufferSource();
        var lines=source.getBuffer(RenderType.lines());
        float amber=current.attacking()?.69f:.40f;
        float alpha=MinimapClient.settings().reducedMotion?.68f:(float)(.66+.18*Math.sin(Util.getMillis()/410d));
        for (int side=0;side<2;side++) {
            int edge=side*width;
            for (int i=0;i<width;i+=3) {
                double d=Math.min(width,i+(gate&&!preview?3:preview?1.2:1.9));
                LevelRenderer.renderLineBox(pose,lines,x+i,y,z+edge,x+d,y+.05,z+edge+.03,1f,amber,.29f,alpha);
                LevelRenderer.renderLineBox(pose,lines,x+edge,y,z+i,x+edge+.03,y+.05,z+d,1f,amber,.29f,alpha);
            }
            for (int k=0;k<2;k++) {
                int px=x+edge,pz=z+k*width;
                LevelRenderer.renderLineBox(pose,lines,px,min,pz,px+.06,max+1,pz+.06,1f,.79f,.46f,alpha);
                LevelRenderer.renderLineBox(pose,lines,px,max,pz,px+1.45,max+.9,pz+.03,1f,amber,.29f,alpha);
            }
        }
        var a=origin.getX()+.5;
        var b=origin.getZ()+.5;
        LevelRenderer.renderLineBox(pose,lines,a-.38,origin.getY()+.05,b-.38,a+.38,origin.getY()+.09,b+.38,
                1f,.86f,.55f,alpha);
        pose.popPose();
        source.endBatch(RenderType.lines());
    }

}
