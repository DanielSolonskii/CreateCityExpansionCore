package com.example.examplemod.client.screen;

import com.example.examplemod.network.ReputationPayload;
import net.minecraft.client.Minecraft;
import java.util.List;

final class ReputationScenes {
    private static final List<String> LOG=List.of(
        "23.12 14:32 Патроны ×320 · Aleksandr −8.00",
        "23.12 13:15 Стрелковое оружие ×1 · Nord −2.50",
        "23.12 12:08 Убийство на земле жертвы · Captain_Mayakov −35.00",
        "22.12 21:40 Мирный договор +30.00",
        "22.12 18:25 Захват клетки −5.00",
        "22.12 17:12 Артиллерийский боеприпас ×128 · Автокрафт −64.00",
        "22.12 16:00 Принудительная война −100.00",
        "21.12 19:45 Дробовик ×1 · Nord −1.50",
        "21.12 16:14 Стрелы ×64 · Aleksandr −0.32");

    static void open(Minecraft mc,String id) {
        if (id.startsWith("ui-pylon-rate-live")) {
            var server=java.util.Objects.requireNonNull(mc.getSingleplayerServer());
            var uuid=mc.player.getUUID();
            server.execute(()->com.example.examplemod.city.ReputationLiveScene.open(
                    server.getPlayerList().getPlayer(uuid),id.endsWith("bench")?List.of():LOG));
            return;
        }
        if (id.endsWith("community")) {
            CommunityDashboard.open(null);
            return;
        }
        boolean paused=id.contains("paused"), empty=id.contains("empty");
        ReputationScreen.receive(new ReputationPayload(33,empty?1000:paused?286:742.35,
                empty?"Миролюбивый":paused?"Агрессивный":"Вооружённый",empty?0:paused?302:112.65,
                empty?0:paused?182:75,empty?0:paused?230:70,paused?0:25,paused,!id.contains("private"),empty?List.of():LOG));
        if (id.endsWith("overview")) return;
        click(mc,id);
    }

    private static void click(Minecraft mc,String id) {
        try {
            var field=CityPylonWorkspace.class.getDeclaredField("geometry");
            field.setAccessible(true);
            var layout=(CityPylonWorkspaceLayout)field.get(mc.screen);
            var tile=new CityCenterLayout(layout.virtualWidth(),layout.virtualHeight()).details();
            if (!mc.screen.mouseClicked(layout.originX()+(tile.x()+tile.width()/2)*layout.scale(),
                    layout.originY()+(tile.y()+tile.height()/2)*layout.scale(),0)) throw new AssertionError("rating shortcut");
            if (id.endsWith("next")) {
                layout=(CityPylonWorkspaceLayout)field.get(mc.screen);
                if (!mc.screen.mouseScrolled(layout.originX()+240*layout.scale(),layout.originY()+230*layout.scale(),0,-1))
                    throw new AssertionError("history scroll");
            }
        } catch (ReflectiveOperationException e) {throw new AssertionError(e);}
    }

    static boolean verify(Minecraft mc,String id) throws Exception {
        if (id.endsWith("community")) return SocialHubScreen.active(CommunityDashboard.class)!=null;
        if (id.startsWith("ui-pylon-rate-live")) {
            if (!(mc.screen instanceof CityPylonWorkspace)) return false;
            var views=ReputationScreen.class.getDeclaredField("views");
            views.setAccessible(true);
            var packet=(ReputationPayload)((java.util.Map<?,?>)views.get(null)).get(mc.player.containerMenu);
            if (packet==null) return false;
            boolean bench=id.endsWith("bench");
            boolean artifice=bench && net.neoforged.fml.ModList.get().isLoaded("irons_artifice");
            int expectedEntries=artifice?11:bench?6:LOG.size();
            double expectedTotal=bench?956.5:742.35;
            if (bench && net.neoforged.fml.ModList.get().isLoaded("create_radar")) {
                expectedEntries++;
            }
            if (!packet.privileged() || packet.events().size()!=expectedEntries || Math.abs(packet.total()-expectedTotal)>.02)
                throw new AssertionError("Server rating did not reach the mayor: "+packet);
        }
        var field=CityPylonWorkspace.class.getDeclaredField("page");
        field.setAccessible(true);
        var page=field.get(mc.screen);
        if (id.startsWith("ui-pylon-rate-live") && !id.endsWith("overview")
                && page instanceof CityPylonOverviewScreen center && !center.detailsOpen()) {
            click(mc,id);
            return false;
        }
        if (!(page instanceof CityPylonOverviewScreen home) || home.detailsOpen()==id.endsWith("overview"))
            throw new AssertionError("Wrong page "+page);
        return true;
    }
}
