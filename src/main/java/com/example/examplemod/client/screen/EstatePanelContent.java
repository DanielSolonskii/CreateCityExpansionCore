package com.example.examplemod.client.screen;

import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.network.EstatePanel;
import com.example.examplemod.network.LandViewPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Read-only pages next to the live parcel map. All figures come from one server snapshot. */
final class EstatePanelContent {
    private static final int GREEN = 0xffafcb8c;
    private static final int WARN = 0xfff1a184;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yy  HH:mm", Locale.ROOT)
            .withZone(ZoneId.systemDefault());

    private final GuiGraphics g;
    private final Font font;
    private final int x, y, w, height, rows;
    private final LandViewPayload view;
    private final LandViewPayload.Holding holding;
    private final EstatePanel panel;

    EstatePanelContent(GuiGraphics g, Font font, LandOfficeLayout layout, LandViewPayload view, LandViewPayload.Holding holding) {
        this.g = g;
        this.font = font;
        this.view = view;
        this.holding = holding;
        panel = view.panel();
        x = layout.sideX();
        y = layout.bodyTop();
        w = layout.sideWidth();
        height = layout.bodyHeight();
        rows = layout.panelRows();
    }

    void render(int tab, int first) {
        switch (tab) {
            case 3 -> drawSites(first);
            case 4 -> drawGrowth();
            case 5 -> drawFinances();
            case 6 -> drawHistory(first);
            default -> drawOverview();
        }
    }

    private void text(String label, int left, int top, int width, int color) {
        g.drawString(font, WorldMapChrome.fit(font, Component.literal(label), width), x + left, y + top, color, false);
    }

    private void row(int top, String key, String value, int color) {
        String fitted = WorldMapChrome.fit(font, Component.literal(value), w - 134);
        int right = w - 12 - font.width(fitted);
        text(key, 12, top, right - 18, MUTED);
        g.drawString(font, fitted, x + right, y + top, color, false);
    }

    private void title(int top, Icon icon, String label) {
        icon.draw(g, x + 10, y + top + 5, true, 0);
        text(label, 32, top + 9, w - 54, TEXT);
    }

    private void drawOverview() {
        rounded(g, x, y, w, 62, 6, RAISED);
        title(0, Icon.HOME, "Владение  ·  Ур. " + holding.level());
        Icon.ACCESS.draw(g, x + w - 112, y + 5, true, 0);
        text("Приват города", w - 92, 9, 86, GREEN);
        row(29, "Управляющий", holding.steward().isBlank() ? "Не назначен" : holding.steward(), ACCENT);
        row(45, "Центр владения", view.center().toShortString(), TEXT);
        rounded(g, x, y + 70, w, 49, 6, INSET);
        String[] names = {"Участки", "Площадь", "Строители"};
        String[] values = {holding.size() + " / " + holding.capacity(), holding.size() * 2500L + " м²",
                String.valueOf(panel.residents().stream().filter(LandViewPayload.Resident::builder).count())};
        for (int i = 0; i < 3; i++) {
            int dx = i * w / 3;
            if (i > 0) g.fill(x + dx, y + 80, x + dx + 1, y + 109, EDGE);
            text(names[i], dx + 10, 81, w / 3 - 17, MUTED);
            text(values[i], dx + 10, 98, w / 3 - 17, ACCENT);
        }
        rounded(g, x, y + 127, w, height - 127, 6, RAISED);
        title(127, Icon.PROJECTS, "Инфраструктура");
        if (height < 210) {
            text("Шахты " + countLabel(panel.projects()) + "   ·   Станции " + countLabel(panel.stations())
                    + "   ·   Грузовые " + countLabel(panel.cargoPoints()), 12, 161, w - 24, TEXT);
            return;
        }
        row(155, "Предприятия", countLabel(panel.projects()), TEXT);
        row(172, "Станции", countLabel(panel.stations()), TEXT);
        row(189, "Грузовые объекты", countLabel(panel.cargoPoints()), TEXT);
        if (height >= 245) {
            g.fill(x + 12, y + 210, x + w - 12, y + 211, EDGE);
            text(holding.canGrow() ? "Доступно повышение уровня" : view.hint(), 12, 222, w - 24, ACCENT);
        }
    }

    private static String countLabel(int n) { return n < 0 ? "—" : Integer.toString(n); }

    private void bar(int top, String label, int value, int target) {
        row(top, label, value + " / " + target, value >= target ? GREEN : TEXT);
        rounded(g, x + 12, y + top + 14, w - 24, 4, 2, EDGE);
        if (value > 0) rounded(g, x + 12, y + top + 14,
                Math.clamp((long)(w - 24) * value / Math.max(1, target), 1, w - 24), 4, 2, value >= target ? GREEN : ACCENT);
    }

    private void drawGrowth() {
        var growth = panel.growth();
        int level = holding.level();
        rounded(g, x, y, w, 61, 6, RAISED);
        title(0, Icon.STATISTICS, "Владение  ·  Уровень " + level);
        bar(30, "Занято участков", holding.size(), growth.plotsForLevel());
        rounded(g, x, y + 69, w, height - 69, 6, INSET);
        if (level >= growth.maxLevel() || level >= 4) {
            title(69, Icon.MEDAL, level >= 4 ? "Максимальный уровень" : "Предел уровня города");
            row(101, "Доступно участков", Integer.toString(holding.capacity()), GREEN);
            text(level >= 4 ? "Дальнейших повышений нет." : "Для дальнейшего роста развивайте город.",
                    12, 125, w - 24, MUTED);
            return;
        }
        title(69, Icon.OWNERSHIP, "Переход на уровень " + (level + 1));
        text("Городу достаточно одного из условий", 12, 96, w - 24, MUTED);
        bar(116, "Земля города", growth.cityPlots(), growth.requiredCityPlots());
        bar(149, "Зарегистрированные шахты", growth.mines(), growth.requiredMines());
        if (height >= 210) text(holding.canGrow() ? "При расширении будет уровень " + growth.potentialLevel()
                : holding.size() < growth.plotsForLevel() ? "Сначала займите все участки уровня."
                : "Осталось выполнить условие города.", 12, 187, w - 24, ACCENT);
    }

    private static String money(long amount) {
        return String.format(Locale.ROOT, "%,d CR", amount).replace(',', ' ');
    }

    private void drawFinances() {
        var growth = panel.growth();
        long left = view.balance() - growth.nextPrice();
        rounded(g, x, y, w, 85, 6, RAISED);
        title(0, Icon.SAVINGS, "Казна города");
        row(29, "Доступно", money(view.balance()), GREEN);
        row(46, "Следующий участок", money(growth.nextPrice()), ACCENT);
        if (holding.size() >= holding.capacity()) row(63, "Расширение", "Достигнут лимит", WARN);
        else row(63, left < 0 ? "Не хватает" : "После покупки", money(Math.abs(left)), left < 0 ? WARN : TEXT);
        rounded(g, x, y + 93, w, height - 93, 6, INSET);
        title(93, Icon.RECEIPT, "Расходы по журналу");
        long spent = panel.history().stream().filter(e -> !"APPOINT".equals(e.action()))
                .mapToLong(EstatePanel.Activity::cost).sum();
        row(124, "Покупка земли", money(spent), TEXT);
        row(141, "Записей в журнале", Integer.toString(panel.history().size()), MUTED);
        text("Учтены последние 20 изменений владения.", 12, 162, w - 24, MUTED);
        if (height >= 208) text("Цена зависит от всех владений города.", 12, 186, w - 24, ACCENT);
    }

    private void pages(int first, int size) {
        if (size > rows) text((first / rows + 1) + " / " + ((size + rows - 1) / rows), 193, 9, 54, MUTED);
    }

    private void drawSites(int first) {
        var sites = panel.sites();
        int total = panel.projects() + panel.stations() + panel.cargoPoints();
        title(0, Icon.PROJECTS, "Объекты  ·  " + sites.size() + (total > sites.size() ? " из " + total : ""));
        pages(first, sites.size());
        text("Шахты " + countLabel(panel.projects()) + "   ·   Станции " + countLabel(panel.stations())
                + "   ·   Грузовые " + countLabel(panel.cargoPoints()), 6, 25, w - 12, MUTED);
        if (sites.isEmpty()) {
            rounded(g, x, y + 42, w, height - 42, 6, INSET);
            title(53, Icon.SEARCH, "Нет видимых объектов");
            text("Здесь появятся зарегистрированные шахты,", 12, 83, w - 24, MUTED);
            text("станции, грузовые точки и склады.", 12, 98, w - 24, MUTED);
        }
        for (int i = 0; i < rows && first + i < sites.size(); i++) {
            var site = sites.get(first + i);
            int top = 39 + i * 36;
            rounded(g, x, y + top, w, 32, 5, i % 2 == 0 ? RAISED : INSET);
            boolean rail = site.kind().equals("STATION"), mine = site.kind().equals("PROJECT");
            (rail ? Icon.TRANSFER : mine ? Icon.PROJECTS : Icon.HOME).draw(g, x + 9, y + top + 8, true, 0);
            text(site.name(), 32, top + 5, w - 40, TEXT);
            text((rail ? "Станция" : mine ? "Предприятие" : "Грузовой объект") + "   ·   " + site.pos().toShortString(),
                    32, top + 18, w - 40, MUTED);
        }
    }

    private void drawHistory(int first) {
        var history = panel.history();
        title(0, Icon.RECEIPT, "История  ·  " + history.size());
        pages(first, history.size());
        if (history.isEmpty()) {
            rounded(g, x, y + 35, w, height - 35, 6, INSET);
            title(50, Icon.RECEIPT, "В журнале пока нет записей");
            text("Здесь появятся новые изменения земли,", 12, 81, w - 24, MUTED);
            text("названия, конторы и прав жителей.", 12, 96, w - 24, MUTED);
        }
        for (int i = 0; i < rows && first + i < history.size(); i++) {
            var event = history.get(first + i);
            int top = 32 + i * 36;
            rounded(g, x, y + top, w, 32, 5, i % 2 == 0 ? RAISED : INSET);
            String suffix = event.cost() > 0 && !event.action().equals("APPOINT") ? "−" + money(event.cost()) : event.subject();
            int width = Math.min(115, font.width(suffix));
            text(activityLabel(event), 10, top + 5, w - width - 27, TEXT);
            if (width > 0) text(suffix, w - width - 10, top + 5, width, ACCENT);
            text(DATE.format(Instant.ofEpochMilli(event.timestamp())) + "   ·   " + event.actor(), 10, top + 18, w - 20, MUTED);
        }
    }

    static void historyTooltip(GuiGraphics g, Font font, LandOfficeLayout layout, EstatePanel panel, int first,
                               int mx, int my, int mouseX, int mouseY) {
        int y = my - layout.bodyTop() - 32;
        if (mx < layout.sideX() || mx >= layout.right() || y < 0 || y % 36 >= 32 || y / 36 >= layout.panelRows()) return;
        int index = first + y / 36;
        if (index >= panel.history().size()) return;
        var event = panel.history().get(index);
        var lines = new java.util.ArrayList<Component>();
        lines.add(Component.literal(activityLabel(event)));
        lines.add(Component.literal((event.action().equals("EXPIRE") ? "Назначил  ·  " : "Инициатор  ·  ") + event.actor()));
        if (!event.subject().isBlank()) lines.add(Component.literal("Житель  ·  " + event.subject()));
        if (event.action().equals("APPOINT")) {
            lines.add(Component.literal(event.expiresAt() == 0 ? "Бессрочно"
                    : "До " + DATE.format(Instant.ofEpochMilli(event.expiresAt()))));
            if ((event.powers() & 1) != 0) lines.add(Component.literal("Выдача разрешений"));
            if ((event.powers() & 2) != 0) lines.add(Component.literal("Переименование"));
            if ((event.powers() & 4) != 0) lines.add(Component.literal("Покупка участков  ·  лимит " + money(event.cost())));
        } else if (event.cost() > 0) lines.add(Component.literal("Расход  ·  " + money(event.cost())));
        g.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private static String activityLabel(EstatePanel.Activity event) {
        return switch (event.action()) {
            case "FOUND" -> "Владение основано";
            case "EXPAND" -> "Куплено участков  ·  " + event.plots();
            case "GROW" -> "Новый уровень  ·  +" + event.plots() + " уч.";
            case "RELEASE" -> "Участок освобождён";
            case "BIND" -> "Контора привязана";
            case "RENAME" -> "Название изменено";
            case "STEWARD" -> "Назначен управляющий";
            case "DISMISS" -> "Управляющий снят";
            case "BUILD" -> "Разрешено строить";
            case "REVOKE" -> "Разрешение отозвано";
            case "LEAVE" -> "Выход из города";
            case "APPOINT" -> "Назначен губернатор";
            case "UNSEAT" -> "Губернатор снят";
            case "EXPIRE" -> "Полномочия прекращены";
            case "REQUEST" -> "Заявка на стройку";
            case "CANCEL_REQ" -> "Заявка отозвана";
            case "APPROVE" -> "Заявка одобрена";
            case "DENY" -> "Заявка отклонена";
            default -> "Изменение владения";
        };
    }
}
