package com.example.examplemod.client;

import com.example.examplemod.city.WarView;
import com.example.examplemod.client.screen.WarScreen;
import com.example.examplemod.network.WarNetwork;
import com.example.examplemod.network.NewsNetwork;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class WarClient {
    private WarClient() {}
    private static WarView data;
    private static ResourceLocation dimension;
    private static UUID requestedCity;
    private static long token, refresh, timeout, received;
    private static long acknowledged;
    private static String outcome;
    private static boolean changing;
    public static WarView view() { return data; }
    public static long now() { return data==null ? System.currentTimeMillis() : data.updated()+Util.getMillis()-received; }
    public static boolean pending() { return changing && Util.getMillis()<timeout; }
    /** A later VIEW, dimension change or /war reopen must not impersonate an order reply. */
    public static String result(long request) { return request==acknowledged ? outcome : null; }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        data=null;
        dimension=null;
        requestedCity=null;
        token++;
        acknowledged=0;
        outcome=null;
        timeout=refresh=0;
        changing=false;
    }

    /** Polled only while a map or command screen is drawn. Shared by both views. */
    public static void watch(ResourceLocation dim) { watch(dim,null); }
    public static void watch(ResourceLocation dim,UUID city) {
        if (dim==null || Minecraft.getInstance().player==null) return;
        if (pending()) return;
        if (!dim.equals(dimension) || !java.util.Objects.equals(requestedCity,city)) {
            requestedCity=city;
            dimension=dim;
            data=null;
            changing=false;
            refresh=timeout=0;
        }
        long time=Util.getMillis();
        if (time>=refresh && time>=timeout) send(WarView.Action.VIEW,requestedCity,0,null);
    }

    public static long send(WarView.Action action,UUID war,long revision,UUID opponent) {
        return send(action,war,revision,opponent,null);
    }

    public static long send(WarView.Action action,UUID war,long revision,UUID opponent,WarView.Quote quote) {
        return send(action,war,revision,opponent,quote,"");
    }

    public static boolean canPublish() {
        var link = Minecraft.getInstance().getConnection();
        return link != null && link.hasChannel(NewsNetwork.Declaration.TYPE);
    }

    public static long send(WarView.Action action,UUID war,long revision,UUID opponent,WarView.Quote quote,String address) {
        if (dimension==null || Minecraft.getInstance().player==null || pending()) return 0;
        if (!address.isBlank() && (!action.challenge() || !canPublish())) return 0;
        changing=action!=WarView.Action.VIEW;
        timeout=Util.getMillis()+(changing?7_000:3_000);
        var order = new WarNetwork.Request(++token,dimension,action,war,revision,opponent,
                quote==null?-1:quote.total(),quote==null?-1:quote.available());
        if (action.challenge() && canPublish()) PacketDistributor.sendToServer(new NewsNetwork.Declaration(order,address));
        else PacketDistributor.sendToServer(order);
        return token;
    }

    public static void accept(WarNetwork.State packet) {
        var mc=Minecraft.getInstance();
        if (mc.player==null) return;
        if (!packet.open() && (packet.token()!=token || !packet.view().dimension().equals(dimension))) return;
        if (packet.open()) {
            requestedCity=null;
            if (pending()) return;
            token++;
        } else if (changing) {
            acknowledged=packet.token();
            outcome=packet.view().result();
        }
        data=packet.view();
        dimension=data.dimension();
        received=Util.getMillis();
        timeout=0;
        changing=false;
        refresh=received+(data.battles().stream().anyMatch(b->b.phase()!=WarView.Phase.FINISHED)?1_000:3_000);
        if (packet.open() && !(mc.screen instanceof WarScreen)) mc.setScreen(new WarScreen(null));
    }
}
