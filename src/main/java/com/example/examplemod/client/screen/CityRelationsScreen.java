package com.example.examplemod.client.screen;

import com.example.examplemod.menu.CityPylonMenu;
import com.example.examplemod.network.CityRelationSnapshot;
import com.example.examplemod.network.CityRelationsCommandPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Locale;

public final class CityRelationsScreen extends CityPylonPageScreen {
    private final CityPylonScreen parent;
    private final CityPylonMenu menu;
    private EditBox search;
    private int scroll;
    private final CommunityControlFace faces = new CommunityControlFace();
    private static final int ROW_TOP=84, ROW_HEIGHT=64;
    private record ActionBounds(int x,int y,int width,int height){boolean contains(double px,double py){return px>=x&&px<x+width&&py>=y&&py<y+height;}}
    private ActionBounds actionBounds(int rowY, boolean access) {
        String key = (access ? "access[" : "trust[") + (rowY - ROW_TOP) / ROW_HEIGHT + "]";
        return CityPylonWorkspace.pageControl(this, key, width/2+50, rowY+(access?34:6), 108, 22,
                ActionBounds::new);
    }

    public CityRelationsScreen(CityPylonScreen parent) {
        super(Component.translatable("gui.createcityexpansioncore.relations.title"));
        this.parent = parent;
        this.menu = parent.getMenu();
    }

    @Override protected void init() {
        search = AtlasFormStyle.field(font, width / 2 - 150, 42, 122, 20,
                Component.translatable("gui.createcityexpansioncore.relations.search"));
        search.setHint(Component.translatable("gui.createcityexpansioncore.relations.search"));
        search.setResponder(ignored -> scroll = 0); addRenderableWidget(search);
        addRenderableWidget(Button.builder(DiplomacyScreen.tr("title"),
                ignored -> com.example.examplemod.diplomacy.DiplomacyClient.open(null))
                .bounds(width / 2 - 22, 42, 96, 20).build(CommunityButton::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.createcityexpansioncore.common.back"),
                ignored -> onClose()).bounds(width / 2 + 80, 42, 70, 20).build(CommunityButton::new));
        request(CityRelationsCommandPayload.Action.REQUEST_STATE, null);
    }

    private void request(CityRelationsCommandPayload.Action action, java.util.UUID target) {
        PacketDistributor.sendToServer(new CityRelationsCommandPayload(menu.getPylonPos(), action, target));
    }

    private List<CityRelationSnapshot> visible() {
        var state = menu.getRelationsState(); if (state == null) return List.of();
        String query = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        return state.cities().stream().filter(city -> query.isEmpty()
                || city.cityName().toLowerCase(Locale.ROOT).contains(query)).toList();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        faces.beginFrame();
        renderBackground(graphics, mouseX, mouseY, partialTick);
        int left = width / 2 - 170, top = 20, right = width / 2 + 170;
        CommunityStyle.panel(graphics, left, top, right - left, height - top - 20);
        graphics.drawCenteredString(font, title, width / 2, 26, CommunityStyle.ACCENT);
        var state = menu.getRelationsState();
        if (state == null) {
            graphics.drawCenteredString(font, Component.translatable("gui.createcityexpansioncore.relations.loading"),
                    width / 2, 90, CommunityStyle.MUTED);
        } else {
            List<CityRelationSnapshot> cities = visible();
            if (cities.isEmpty()) graphics.drawCenteredString(font,
                    Component.translatable("gui.createcityexpansioncore.relations.empty"), width / 2, 90, CommunityStyle.MUTED);
            int y = ROW_TOP; for (int i = scroll; i < cities.size() && y + ROW_HEIGHT < height - 22; i++, y += ROW_HEIGHT) {
                CityRelationSnapshot city = cities.get(i);
                WorldMapChrome.rounded(graphics, left + 12, y, right - left - 24, ROW_HEIGHT - 4, 4,
                        CommunityStyle.INSET);
                graphics.drawString(font, font.plainSubstrByWidth(city.cityName(),190), left + 20, y + 7, CommunityStyle.TEXT, false);
                graphics.drawString(font, Component.translatable("gui.createcityexpansioncore.relations.status."
                        + city.status().name().toLowerCase(Locale.ROOT)), left + 20, y + 21, statusColor(city.status()), false);
                Component action = Component.translatable(city.status() == CityRelationSnapshot.Status.TRUSTED
                        || city.status() == CityRelationSnapshot.Status.PARTNER
                        ? "gui.createcityexpansioncore.relations.remove" : "gui.createcityexpansioncore.relations.add");
                ActionBounds trustBounds=actionBounds(y,false);
                drawRowAction(graphics,trustBounds,action,mouseX,mouseY,false,state.canManage());
                drawRowAction(graphics,actionBounds(y,true),Component.translatable("gui.createcityexpansioncore.relations.access."+
                        (city.territoryAccess()?"on":"off")),mouseX,mouseY,city.territoryAccess(),state.canManage());
                boolean shared = city.stateAccess() || city.incomingStateAccess();
                if (shared) {
                    String direction = city.stateAccess() ? city.incomingStateAccess() ? "both" : "out" : "in";
                    var viaState = Component.translatable("gui.createcityexpansioncore.relations.access.state_" + direction);
                    graphics.drawString(font, WorldMapChrome.fit(font, viaState, 185), left+20, y+33, CommunityStyle.ACCENT, false);
                }
                if(city.incomingTerritoryAccess())graphics.drawString(font,font.plainSubstrByWidth(Component.translatable("gui.createcityexpansioncore.relations.access.incoming").getString(),185),left+20,y+46,0xFFAFCA91,false);

            }
        }
        graphics.drawCenteredString(font,Component.translatable("gui.createcityexpansioncore.relations.access.note"),width/2,69,CommunityStyle.MUTED);
        for (var widget : this.renderables) widget.render(graphics, mouseX, mouseY, partialTick);
        if (state != null) {
            int y = ROW_TOP;
            var rows = visible();
            for (int i = scroll; i < rows.size() && y + ROW_HEIGHT < height - 22; i++, y += ROW_HEIGHT) {
                var row = rows.get(i);
                if (actionBounds(y,true).contains(mouseX,mouseY)) {
                    var hint = Component.translatable("gui.createcityexpansioncore.relations.access.hint");
                    if (row.stateAccess()) hint.append("\n").append(Component.translatable("gui.createcityexpansioncore.relations.access.state_hint"));
                    graphics.renderTooltip(font,font.split(hint,240),mouseX,mouseY);
                } else if ((row.stateAccess() || row.incomingStateAccess()) && mouseX >= left + 20
                        && mouseX < left + 205 && mouseY >= y + 31 && mouseY < y + 45) {
                    graphics.renderTooltip(font,font.split(Component.translatable("gui.createcityexpansioncore.relations.access.state_hint"),240),mouseX,mouseY);
                }
            }
        }

    }

    private void drawRowAction(GuiGraphics g, ActionBounds a, Component label, int mx, int my, boolean selected, boolean enabled) {
        faces.draw(g,new WorldMapUiLayout.Rect(a.x(),a.y(),a.width(),a.height()),a.contains(mx,my),selected,enabled);
        g.drawCenteredString(font,WorldMapChrome.fit(font,label,a.width()-6),a.x()+a.width()/2,
                a.y()+(a.height()-font.lineHeight)/2,enabled ? WorldMapChrome.TEXT : WorldMapChrome.MUTED);
    }

    private static int statusColor(CityRelationSnapshot.Status status) {
        return switch (status) { case PARTNER -> 0xFFAFCA91; case TRUSTED -> CommunityStyle.ACCENT;
            case TRUSTS_US -> CommunityStyle.TEXT; case NONE -> CommunityStyle.MUTED; };
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        var state = menu.getRelationsState(); if (button == 0 && state != null && state.canManage()) {
            int left = width / 2 - 170, right = width / 2 + 170, y = ROW_TOP;
            List<CityRelationSnapshot> cities = visible();
            for (int i = scroll; i < cities.size() && y + ROW_HEIGHT < height - 22; i++, y += ROW_HEIGHT) {
                CityRelationSnapshot row=cities.get(i);
                if(actionBounds(y,true).contains(mouseX,mouseY)){
                    request(row.territoryAccess()?CityRelationsCommandPayload.Action.DENY_TERRITORY:CityRelationsCommandPayload.Action.ALLOW_TERRITORY,row.cityId());return true;
                }
                if (actionBounds(y,false).contains(mouseX,mouseY)) {
                    CityRelationSnapshot city = cities.get(i); boolean remove = city.status() == CityRelationSnapshot.Status.TRUSTED
                            || city.status() == CityRelationSnapshot.Status.PARTNER;
                    request(remove ? CityRelationsCommandPayload.Action.REMOVE_TRUST
                            : CityRelationsCommandPayload.Action.ADD_TRUST, city.cityId()); return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        int max = Math.max(0, visible().size() - Math.max(1, (height - ROW_TOP - 22) / ROW_HEIGHT));
        scroll = Math.max(0, Math.min(max, scroll + (vertical < 0 ? 1 : -1))); return true;
    }
    @Override public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }
}
