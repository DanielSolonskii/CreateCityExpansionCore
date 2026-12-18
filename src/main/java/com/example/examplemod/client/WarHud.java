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
    /** Let optional tips wait during close combat without counting them as read. */
    public static boolean deferTips() {
        var mc=Minecraft.getInstance();
        if (!visible(mc)) return false;
        if (Util.getMillis()<briefUntil || Util.getMillis()<reminder) return true;
        return current.target()!=null && (mc.getWindow().getGuiScaledHeight()<280
                || current.seconds()>=165 || current.target().dimension().equals(mc.level.dimension().location())
                && mc.player.blockPosition().closerThan(current.anchor(),90));
    }
    public static void clear() {
        current=null;
        heartbeat=reminder=briefUntil=nextSound=0;
        notice="";
    }

    private static boolean present(WarSignal signal) {
        return switch (signal.directive()) {
            case "defend","hold","last","fight" -> true;
            default -> false;
        };
    }

    public static void accept(WarSignal signal) {
        if (signal.cue().equals("OPEN")) {
            if (current!=null) PolishedWorldMapScreen.showWarFront(null,current.war(),current.target());
            return;
        }
        long now=Util.getMillis();
        boolean same=current!=null && current.war().equals(signal.war());
        boolean urgent=same && current.seconds()<165 && signal.seconds()>=165;
        if (MinimapClient.settings().battleSounds && Minecraft.getInstance().screen==null) {
            var sound=switch(signal.cue()) {
                case "TRIUMPH","VICTORY","END_ABSENCE","CAPTURE","PEACE","ANNEX" -> BattleSound.CAPTURE;
                case "TARGET","PREPARE","RALLY","RESUME","PEACE_OFFER","ACCEPT" -> BattleSound.ATTACK;
                case "CONTEST","PAUSE" -> BattleSound.CONTEST;
                case "RESET","CLEAR" -> BattleSound.RESET;
                default -> urgent?BattleSound.CONTEST:null;
            };
            if (sound!=null && (sound==BattleSound.CAPTURE || now>=nextSound)) {
                if (sound.play()) nextSound=now+3000;
            }
        }
        if (signal.phase()==Phase.FINISHED) { clear(); return; }
        if (!same) { notice=""; briefUntil=0; }
        if (signal.gained()>=0) {
            gained=signal.gained();
            lost=signal.lost();
            briefUntil=now+12_000;
        }
        if (same) {
            boolean tactical=switch(signal.directive()) {
                case "link","alone","return","combat","joining","quiet" -> true;
                default -> false;
            };
            boolean left=!tactical && present(current) && !present(signal) && (signal.target()!=null || signal.cue().equals("RESET"));
            boolean joined=present(signal) && !present(current);
            String change=urgent?"urgent":left?"left":joined?signal.attacking()?"joined":"stopped"
                    :signal.allies()>current.allies() && signal.allies()>1?"support"
                    :current.foes()==0 && signal.foes()>0 && signal.attacking()?"contested":"";
            if (!change.isEmpty() && (urgent || now>=reminder)) {
                notice=change;
                reminder=now+2800;
            }
        }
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
        if (point==null || !mc.level.dimension().location().equals(point.dimension())
                || !mc.player.blockPosition().closerThan(origin,112)) return;
        boolean gate=!point.contains(origin.getX(),origin.getZ());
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
                double d=Math.min(width,i+1.9);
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
