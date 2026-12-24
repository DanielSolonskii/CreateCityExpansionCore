package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityPublicProfile;
import com.example.examplemod.city.EstatePublicProfile;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.map.CityMapPanel;
import com.example.examplemod.client.map.EstateMapLayer;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.client.screen.WorldMapUiLayout.Rect;
import com.example.examplemod.network.LandActionPayload;
import com.example.examplemod.network.LandViewPayload;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Estate inspection lives in the city atlas sidebar. The atlas never issues a purchase itself. */
final class EstateAtlas {
    enum Scope { ALL, MINE, CITY }
    record Row(CityPublicProfile city, EstatePublicProfile estate) {
        String name() { return estate == null ? city.name() : estate.name(); }
        int plots() { return estate == null ? city.plots() : estate.plots().size(); }
    }
    record Control(Rect bounds, Runnable action) {}
    private final EstateMapLayer layer = new EstateMapLayer();
    com.example.examplemod.client.map.StateLandLayer borders() { return layer.borders(); }
    private final List<Control> controls = new ArrayList<>();
    private List<CityPublicProfile> source;
    private List<Row> rows = List.of();
    private List<EstatePublicProfile> shown = List.of();
    private Row selected;
    private Scope scope = Scope.ALL;
    private UUID cityId, pressed, awaiting;
    private double pressX, pressY;
    private boolean open, hidden, enabled;
    private boolean outlineOnly;
    private int first, pageSize, totalPlots;
    private long deadline;
    private String notice = "";
    private Rect panel, entry, borderEntry;
    private ResourceLocation dimension;
    private UUID world;
    private CityMapPanel map;
    private PolishedWorldMapScreen atlas;
    private AtlasFocus keyboard;
    private int mx, my;

    static List<Row> catalog(List<CityPublicProfile> owners, List<CityPublicProfile> local, ResourceLocation dim,
                             Scope scope, UUID cityId) {
        List<Row> result = new ArrayList<>();
        if (scope == Scope.MINE) {
            for (var city : local) if (city.own() && city.dimension().equals(dim)) result.add(new Row(city, null));
        }
        for (var city : owners) {
            if (scope == Scope.MINE && !city.own() || scope == Scope.CITY && !city.id().equals(cityId)) continue;
            for (var estate : city.estates()) if (estate.dimension().equals(dim)) result.add(new Row(city, estate));
        }
        result.sort(Comparator.comparing((Row r) -> !r.city.own())
                .thenComparing(r -> r.city.name(), String.CASE_INSENSITIVE_ORDER).thenComparing(r -> r.city.id())
                .thenComparing(r -> r.estate != null).thenComparing(Row::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(result);
    }

    private void rebuild() {
        source = CityPublicDirectory.estateCities(dimension);
        if (scope == Scope.CITY && CityPublicDirectory.estateCity(cityId) == null) {
            scope = Scope.ALL;
            cityId = null;
        }
        rows = catalog(source, CityPublicDirectory.profiles(dimension), dimension, scope, cityId);
        shown = rows.stream().map(Row::estate).filter(java.util.Objects::nonNull).toList();
        totalPlots = rows.stream().mapToInt(Row::plots).sum();
        if (selected != null) {
            UUID id = selected.estate.id();
            selected = rows.stream().filter(r -> r.estate != null && id.equals(r.estate.id())).findFirst().orElse(null);
            if (selected == null || !selected.city.editable()) awaiting = null;
        }
    }

    WorldMapUiLayout.Workspace prepare(PolishedWorldMapScreen screen, CityMapPanel current, WorldMapUiLayout.Workspace layout,
                                       boolean enabled, boolean interactive, int mx, int my, AtlasFocus keyboard) {
        this.atlas = screen;
        this.map = current;
        this.keyboard = interactive ? keyboard : null;
        this.mx = interactive ? mx : -1;
        this.my = interactive ? my : -1;
        controls.clear();
        this.enabled = enabled;
        entry = panel = borderEntry = null;
        var dim = map.dimensionId();
        var key = CityPublicDirectory.worldId(dim);
        if (!dim.equals(dimension) || !java.util.Objects.equals(world, key)) {
            dimension = dim;
            world = key;
            close();
            scope = Scope.ALL;
            cityId = null;
            source = null;
            rows = List.of();
            shown = List.of();
        }
        if (!enabled || key == null) {
            map.setEstateLayer(null);
            close();
            return layout;
        }
        if (source != CityPublicDirectory.estateCities(dim)) rebuild();
        if (awaiting != null && Util.getMillis() > deadline) {
            awaiting = null;
            notice = "Нет ответа от сервера";
        }
        if (map.getSelection() != null && open) close();
        map.setEstateLayer(layer);
        layer.borders().sync(map);
        layer.setOutlineOnly(outlineOnly);
        layer.prepare(hidden ? List.of() : shown, selected == null ? null : selected.estate.id(),
                interactive && layout.map().contains(mx, my) ? mx : -1, interactive && layout.map().contains(mx, my) ? my : -1);
        var base = layout.inspector();
        if (base.x() >= screen.width) return layout;
        int bottom = layout.legend() == null ? base.bottom() : layout.legend().bottom();
        if (open) {
            panel = editable("panel", base.x(), base.y(), base.width(), bottom - base.y());
            return new WorldMapUiLayout.Workspace(layout.map(), panel, null);
        }
        if (base.height() < 58) return layout;
        var entries = StateLandLayout.entries(base);
        var a = entries.estates();
        var b = entries.borders();
        int used = entries.reserved();
        int offset = base.height() - used + 4;
        entry = editable("entry",a.x(),a.y()+offset,a.width(),a.height());
        borderEntry = editable("borders",b.x(),b.y()+offset,b.width(),b.height());
        return new WorldMapUiLayout.Workspace(layout.map(),
                new Rect(base.x(), base.y(), base.width(), base.height() - used), layout.legend());
    }

    private static Rect editable(String key, int x, int y, int w, int h) {
        return com.example.examplemod.client.uiedit.UiEditLayout.apply(
                "map.estates." + key, x, y, w, h, Rect::new);
    }

    boolean active() { return enabled && open; }

    void openBorders() {
        if (enabled && map!=null && !map.hasPendingClaim())
            atlas.openAtlasTool(new StateLandScreen(atlas,map,layer.borders()));
    }

    private void close() {
        open = false;
        selected = null;
        awaiting = pressed = null;
        notice = "";
        first = 0;
    }

    boolean back() {
        if (!active()) return false;
        if (selected != null) {
            selected = null;
            awaiting = null;
            notice = "";
        } else close();
        return true;
    }

    private void filter(Scope next, UUID city) {
        scope = next;
        cityId = city;
        hidden = false;
        first = 0;
        open = true;
        selected = null;
        awaiting = null;
        notice = "";
        map.clearSelection();
        rebuild();
        if (next == Scope.CITY) map.fitEstates(shown);
    }

    private void choose(Row row, boolean fly) {
        if (row.estate == null) {
            var city = map.resolveSelection(CityMapPanel.SelectionKind.CITY, row.city.id(), row.city.pos());
            close();
            if (city != null) atlas.pinMapObject(city);
            map.centerOn(row.city.pos());
            return;
        }
        map.clearSelection();
        selected = row;
        open = true;
        notice = "";
        awaiting = null;
        if (fly) map.fitEstates(List.of(row.estate));
    }

    void pick(double x, double y) {
        pressed = enabled && !hidden ? layer.pick(map, x, y) : null;
        pressX = x;
        pressY = y;
    }

    void move(double x, double y) {
        if (Math.abs(x - pressX) > 3 || Math.abs(y - pressY) > 3) pressed = null;
    }

    boolean release(double x, double y) {
        move(x, y);
        UUID id = pressed;
        pressed = null;
        if (id == null || !enabled || hidden || !id.equals(layer.pick(map, x, y))) return false;
        for (Row row : rows) if (row.estate != null && row.estate.id().equals(id)) {
            choose(row, false);
            return true;
        }
        return false;
    }

    private boolean canEdit(Row row) {
        var player = Minecraft.getInstance().player;
        var menu = atlas.getMenu();
        return row.city.editable() && player != null && player.isAlive() && !player.isSpectator()
                && (menu == null || menu.canManageTerritory() && menu.getPylonPos().equals(row.city.pos())
                    && menu.getDimensionId().equals(row.city.dimension()));
    }

    private void requestEdit() {
        if (selected == null || !canEdit(selected) || awaiting != null) return;
        awaiting = selected.estate.id();
        deadline = Util.getMillis() + 7000;
        notice = "";
        PacketDistributor.sendToServer(new LandActionPayload("SELECT", selected.city.id(), awaiting,
                "", 0, 0, List.of(), LandActionPayload.NONE));
    }

    boolean accept(LandViewPayload result) {
        if (!active() || selected == null || awaiting == null || Util.getMillis() > deadline
                || !selected.city.id().equals(result.cityId()) || !atlas.validReturn()
                || atlas.activeAtlasTool() != null || result.desk() != null || !canEdit(selected)) return false;
        UUID requested = awaiting;
        awaiting = null;
        if (!"EXPAND".equals(result.mode()) || !requested.equals(result.estateId())
                || !result.dimension().equals(dimension) || !result.token().equals(LandActionPayload.NONE)) {
            notice = "Обновите список владений";
            CityPublicDirectory.refreshAfterLandEdit();
            return false;
        }
        return true;
    }

    void editorClosed(LandViewPayload result) {
        if (selected == null || !selected.estate.id().equals(result.estateId())
                || !dimension.equals(result.dimension()) || result.area().isEmpty()) return;
        // Frame the server-confirmed plots, never an unconfirmed selection or a pending directory page.
        var plots = java.util.Set.copyOf(result.area());
        var previous = selected.estate;
        if (!plots.equals(previous.plots())) {
            var updated = new EstatePublicProfile(previous.id(), previous.cityId(), previous.name(),
                    dimension, result.center(), previous.level(), plots);
            map.fitEstates(List.of(updated));
        }
    }

    private void route() {
        if (selected == null) return;
        var target = map.resolveSelection(CityMapPanel.SelectionKind.ESTATE, selected.estate.id(), selected.estate.office());
        if (target != null) AtlasTripScreen.open(atlas, map, target);
        else notice = "Обновите список владений";
    }

    boolean click(double x, double y) {
        for (var control : List.copyOf(controls)) if (control.bounds.contains(x, y)) {
            control.action.run();
            CommunityFx.sound("map_select");
            return true;
        }
        return panel != null && panel.contains(x, y);
    }

    boolean scroll(double x, double y, double direction) {
        if (panel == null || !panel.contains(x, y)) return false;
        if (selected == null && direction != 0)
            first = Math.clamp(first + (direction > 0 ? -1 : 1), 0, Math.max(0, rows.size() - pageSize));
        return true;
    }

    private static String area(int plots) {
        long square = (long)plots * CityPlot.PLOT_SIZE * CityPlot.PLOT_SIZE;
        return String.format(java.util.Locale.ROOT, "%,d м²", square).replace(',', ' ');
    }

    private static void text(GuiGraphics g, Font font, String label, int x, int y, int width, int color) {
        if (width > 5) g.drawString(font, WorldMapChrome.fit(font, Component.literal(label), width), x, y, color, false);
    }

    private void add(Rect r, String label, Runnable action) {
        if (action == null || keyboard == null) return;
        controls.add(new Control(r, action));
        keyboard.add("estate." + controls.size(), Component.literal(label), Component.empty(), r, action);
    }

    private void button(GuiGraphics g, Font font, Rect r, Icon icon, String label, boolean primary, Runnable action) {
        boolean hover = r.contains(mx, my) && action != null;
        control(g, r, primary, hover, action != null, primary);
        int color = action == null ? MUTED : primary || hover ? 0xffffe0aa : TEXT;
        if (icon != null) icon.draw(g, r.x() + (r.width() < 30 ? (r.width() - 16) / 2 : 6),
                r.y() + (r.height() - 16) / 2, primary || hover, 0);
        if (r.width() >= 30) {
            var title = WorldMapChrome.fit(font, Component.literal(label), r.width() - (icon == null ? 8 : 32));
            int x = icon == null ? r.x() + (r.width() - font.width(title)) / 2 : r.x() + 26;
            g.drawString(font, title, x, r.y() + (r.height() - font.lineHeight) / 2 + 1, color, false);
        }
        add(r, label, action);
    }

    void render(GuiGraphics g, Font font) {
        if (entry != null) {
            var target = map.getSelection();
            var city = target != null && target.kind() == CityMapPanel.SelectionKind.CITY ?
                    CityPublicDirectory.estateCity(target.id()) : null;
            var filter = city == null ? scope : Scope.CITY;
            var id = city == null ? cityId : city.id();
            boolean paired = entry.y() == borderEntry.y();
            String title = paired ? PolishedWorldMapScreen.atlasText(hidden ? "land_off" : "land").getString()
                    : city != null ? "Владения города" : hidden ? "Владения скрыты" :
                    scope == Scope.MINE ? "Мои земли" : scope == Scope.CITY ? "Земли города" : "Владения";
            String count = " · " + (city != null ? city.estates().size() : shown.size());
            boolean fits = font.width(title + count) <= entry.width() - (paired ? 8 : 32);
            button(g, font, entry, paired ? null : Icon.HOME, fits ? title + count : title, false, () -> filter(filter, id));
            var borders = layer.borders();
            String label = StateLandScreen.tr(paired ? "short" : "title").getString();
            var war=borders.front().mine();
            if (war!=null && !borders.hidden()) {
                label=paired ? PolishedWorldMapScreen.atlasText("front_short").getString() : WarFrontPanel.tr("title").getString();
                if (borderEntry.width()>=145) label += "  ·  "+(war.target()!=null
                        ? com.example.examplemod.client.map.WarFrontGeometry.held(war.heldMillis())+" / 3:00"
                        : WarFrontPanel.tr("control_pair",war.controlledA(),war.controlledB()).getString());
            } else if (borderEntry.width()>=180 && borders.own()!=null)
                label += "  ·  " + borders.own().total() + "/" + borders.snapshot().limit();
            button(g,font,borderEntry,paired ? null : Icon.ALLIANCE,label,
                    false,map.hasPendingClaim() ? null : this::openBorders);
            return;
        }
        if (panel == null || panel.height() < 24) return;
        int x = panel.x() + 6, y = panel.y() + 5, w = panel.width() - 12;
        AtlasChrome.panel(g, panel.x(), panel.y(), panel.width(), panel.height());
        g.enableScissor(panel.x(), panel.y(), panel.right(), panel.bottom());
        try {
            button(g, font, new Rect(x + w - 20, y, 20, 20), Icon.CLOSE, "Закрыть", false, this::close);
            if (selected == null) drawList(g, font, x, y, w);
            else drawDetails(g, font, x, y, w);
        } finally { g.disableScissor(); }
    }

    private void drawList(GuiGraphics g, Font font, int x, int y, int w) {
        var city = CityPublicDirectory.estateCity(cityId);
        String header = city != null ? city.name() : scope == Scope.MINE ? "Мои земли" : "Владения";
        text(g, font, header + "  ·  " + rows.size(), x + 3, y + 6, w - 26, ACCENT);
        int part = (w - 6) / 3;
        button(g, font, editable("all", x, y + 24, part, 19), null, "Все", scope == Scope.ALL && !hidden, () -> filter(Scope.ALL, null));
        button(g, font, editable("mine", x + part + 3, y + 24, part, 19), null, "Мои", scope == Scope.MINE && !hidden, () -> filter(Scope.MINE, null));
        button(g, font, editable("visibility", x + 2 * part + 6, y + 24, w - 2 * part - 6, 19), null,
                hidden ? "Показать" : outlineOnly ? "Скрыть" : "Контур", outlineOnly && !hidden, () -> {
                    if (hidden) { hidden = false; outlineOnly = false; }
                    else if (outlineOnly) hidden = true;
                    else outlineOnly = true;
                });
        int top = y + 47, bottom = panel.bottom() - 6;
        int available = bottom - top;
        if (available < 20) return;
        boolean summary = available >= 65;
        int room = available - (summary ? 24 : 0);
        int line = Math.clamp(room / Math.max(1, Math.min(5, rows.size())), 31, 42);
        pageSize = Math.max(1, room / line);
        if (summary) {
            boolean paging = rows.size() > pageSize;
            text(g, font, area(totalPlots), x + 2, top + 6, w - (paging ? 52 : 4), TEXT);
            if (paging) {
                button(g, font, new Rect(x + w - 44, top, 20, 19), Icon.COLLAPSE, "Предыдущие", false,
                        first > 0 ? () -> first = Math.max(0, first - pageSize) : null);
                button(g, font, new Rect(x + w - 21, top, 20, 19), Icon.EXPAND, "Следующие", false,
                        first + pageSize < rows.size() ? () -> first = Math.min(rows.size() - pageSize, first + pageSize) : null);
            }
            top += 24;
        }
        first = Math.clamp(first, 0, Math.max(0, rows.size() - pageSize));
        if (rows.isEmpty()) {
            text(g, font, scope == Scope.MINE ? "Здесь нет ваших земель" : "Владений пока нет", x + 3, top + 7, w - 6, MUTED);
            if (bottom - top > 60) g.drawWordWrap(font, Component.literal(
                    "Для основания владения поставьте контору на свободной земле."), x + 3, top + 25, w - 6, TEXT);
        }
        for (int i = first; i < Math.min(rows.size(), first + pageSize); i++) {
            var row = rows.get(i);
            int h = Math.min(line - 3, bottom - top);
            var r = new Rect(x, top, w, h);
            boolean hover = r.contains(mx, my);
            rounded(g, x, top, w, h, 4, hover ? RAISED : INSET);
            g.fill(x + 1, top + 4, x + 3, top + h - 4, 0xff000000 | row.city.colour());
            boolean core = row.estate == null;
            (core ? Icon.CITY : Icon.HOME).draw(g, x + 7, top + (h - 16) / 2, row.city.own() || hover, 0);
            text(g, font, row.name(), x + 28, top + (h > 32 ? 6 : 3), w - 50, hover ? ACCENT : TEXT);
            String owner = core ? "Центр" : row.city.name();
            if (h >= 26) text(g, font, owner + "  ·  " + row.plots() + " уч.", x + 28, top + h - 13, w - 50, MUTED);
            Icon.CHEVRON.draw(g, x + w - 19, top + (h - 16) / 2, hover, 0);
            add(r, row.name() + " · " + owner, () -> { hidden = false; choose(row, true); });
            top += line;
        }
    }

    private void drawDetails(GuiGraphics g, Font font, int x, int y, int w) {
        var row = selected;
        var estate = row.estate;
        button(g, font, new Rect(x, y, 20, 20), Icon.CHAT_BACK, "К списку", false, this::back);
        text(g, font, estate.name(), x + 25, y + 6, w - 48, ACCENT);
        int bottom = panel.bottom() - 6;
        boolean edit = canEdit(row);
        int count = edit ? 3 : 2;
        int h = Math.clamp((bottom - y - 47) / count - 3, 16, 22);
        int actionTop = Math.max(y + 24, bottom - count * (h + 3) + 3);
        if (notice.isEmpty() && actionTop - y >= 41) {
            g.fill(x + 2, y + 27, x + 5, y + 37, 0xff000000 | row.city.colour());
            text(g, font, row.city.name() + "  ·  Ур. " + estate.level(), x + 10, y + 28, w - 12, TEXT);
        }
        if (actionTop - y >= 61) text(g, font, area(row.plots()) + "  ·  " + row.plots() + " уч.", x + 2, y + 46, w - 4, ACCENT);
        if (actionTop - y >= 80) text(g, font, "X " + estate.office().getX() + "   Z " + estate.office().getZ(), x + 2, y + 62, w - 4, MUTED);
        if (actionTop - y >= 124) {
            var player = Minecraft.getInstance().player;
            if (player != null && dimension.equals(player.level().dimension().location())) {
                long distance = Math.round(Math.hypot(estate.office().getX() + .5 - player.getX(), estate.office().getZ() + .5 - player.getZ()));
                text(g, font, "До конторы  ·  " + distance + " м", x + 2, y + 79, w - 4, TEXT);
            }
            g.fill(x + 2, y + 100, x + w - 2, y + 101, EDGE);
            if (actionTop - y >= 150) text(g, font, row.city.own() ? "Земля вашего города" : "Городской приват", x + 2, y + 112, w - 4, 0xffafcb8c);
        }
        if (actionTop + h <= bottom) {
            button(g, font, new Rect(x, actionTop, w, h), Icon.CITY, w >= 190 ? "Все владения города" : "Земли города", false,
                    () -> filter(Scope.CITY, row.city.id()));
            actionTop += h + 3;
        }
        if (actionTop >= y + 24 && actionTop + h <= bottom) {
            button(g, font, new Rect(x, actionTop, w, h), Icon.TRANSFER, "Маршрут", !edit, this::route);
            actionTop += h + 3;
        }
        if (edit && actionTop >= y + 24 && actionTop + h <= bottom)
            button(g, font, new Rect(x, actionTop, w, h), Icon.EDIT, awaiting != null ? "Загрузка…" : "Изменить землю",
                    true, awaiting == null ? this::requestEdit : null);
        if (!notice.isBlank()) text(g, font, notice, x + 1, y + 25, w - 2, 0xffffa487);
    }
}
