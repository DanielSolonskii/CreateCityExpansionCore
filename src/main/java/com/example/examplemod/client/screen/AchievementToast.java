package com.example.examplemod.client.screen;

import com.example.examplemod.auth.AchievementNetwork.Notice;
import com.example.examplemod.auth.AchievementNetwork.Shown;
import com.example.examplemod.client.CityPublicDirectory;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.example.examplemod.client.screen.WorldMapChrome.*;

/** Vanilla toast animation and sounds, with the same medal and text as the profile. */
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class AchievementToast implements Toast {
    private static final Deque<AchievementToast> queue = new ArrayDeque<>();
    private static final Set<UUID> received = new HashSet<>();
    private static final String PREFIX = "gui.createcityexpansioncore.profile.";
    private final Connection connection;
    private final Notice notice;
    private final Component heading = Component.translatable(PREFIX+"award_unlocked");
    private final Component title;
    private final Component description;
    private boolean acknowledged;
    private long visible, previous = -1;

    private AchievementToast(Connection connection,Notice notice) {
        this.connection = connection;
        this.notice = notice;
        String key = PREFIX+"award."+notice.award();
        title = Component.translatableWithFallback(key+".title",notice.award().replace('_',' '));
        description = Component.translatableWithFallback(key+".description","");
    }

    public static void enqueue(Connection connection,Notice notice) {
        if (received.add(notice.ticket())) queue.addLast(new AchievementToast(connection,notice));
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        queue.clear();
        received.clear();
    }

    private static boolean ready(Minecraft mc) {
        return mc.player!=null && mc.level!=null && mc.player.tickCount>=80 && !mc.player.isDeadOrDying()
                && mc.screen==null && mc.getOverlay()==null && !mc.options.hideGui;
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var next = queue.peekFirst();
        if (next==null) return;
        if (!CityPublicDirectory.currentConnection(next.connection)) {
            queue.removeFirst();
            return;
        }
        var mc = Minecraft.getInstance();
        if (ready(mc) && mc.getToasts().getToast(AchievementToast.class,next.getToken())==null)
            mc.getToasts().addToast(next);
    }

    @Override public Object getToken() { return notice.ticket(); }
    @Override public int width() { return 240; }
    @Override public int height() { return 64; }

    @Override public Visibility render(GuiGraphics g,ToastComponent manager,long elapsed) {
        if (!CityPublicDirectory.currentConnection(connection)) return Visibility.HIDE;
        var mc = manager.getMinecraft();
        if (!ready(mc)) {
            previous = -1;
            return Visibility.SHOW;
        }
        // Minecraft reports zero until the slide-in completes. Never consume a queued or hidden medal.
        if (previous>=0) visible += Math.clamp(elapsed-previous,0L,250L);
        previous = elapsed;
        rounded(g,0,1,width(),height()-2,5,0xFF916A40);
        rounded(g,1,2,width()-2,height()-4,4,SURFACE);
        g.pose().pushPose();
        try {
            g.pose().translate(9,16,0);
            g.pose().scale(2,2,1);
            SocialHubIcons.Icon.MEDAL.draw(g,0,0,true,0);
        } finally { g.pose().popPose(); }
        int textWidth = width()-58;
        g.drawString(mc.font,fit(mc.font,heading,textWidth),48,9,ACCENT,false);
        g.drawString(mc.font,fit(mc.font,title,textWidth),48,23,TEXT,false);
        var lines = mc.font.split(description,textWidth);
        for (int i=0;i<Math.min(lines.size(),2);i++)
            g.drawString(mc.font,lines.get(i),48,37+10*i,MUTED,false);
        if (!acknowledged && visible>=400) {
            PacketDistributor.sendToServer(new Shown(notice.ticket()));
            acknowledged=true;
        }
        if (visible < 5000*manager.getNotificationDisplayTimeMultiplier()) return Visibility.SHOW;
        if (queue.peekFirst()==this) queue.removeFirst();
        return Visibility.HIDE;
    }
}
