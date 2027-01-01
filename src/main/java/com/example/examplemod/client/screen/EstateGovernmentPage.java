package com.example.examplemod.client.screen;

import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.estate.EstateGovernment;
import com.example.examplemod.network.GovernmentView;
import com.example.examplemod.network.LandActionPayload;
import com.example.examplemod.network.LandViewPayload;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static com.example.examplemod.network.LandActionPayload.NONE;

/** A draft belongs to one office response. Only the server can apply it and issue a new session. */
final class EstateGovernmentPage {
    @FunctionalInterface interface Controls {
        Button add(int x, int y, int width, int height, String title, Icon icon, boolean primary,
                   boolean danger, Runnable action);
    }

    private static final int GREEN = 0xffafcb8c;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm", Locale.ROOT)
            .withZone(ZoneId.systemDefault());
    private static final int[] TERMS = {1, 7, 30, 0};
    private static final String[] TERM_NAMES = {"Сутки", "7 дней", "30 дней", "Бессрочно"};
    private static final String[] RIGHTS = {"Доступ строителей", "Переименование", "Покупка участков"};
    private static final Icon[] ICONS = {Icon.FRIENDS, Icon.EDIT, Icon.SAVINGS};
    private final LandViewPayload view;
    private final GovernmentView gov;
    private final List<LandViewPayload.Resident> candidates;
    private final List<LandViewPayload.Resident> requests;
    private LandOfficeLayout layout;
    private Font font;
    private Runnable refresh;
    private int first, rows, powers, term;
    private String limit = "0", rename = "";
    private LandViewPayload.Resident selected;
    private boolean appointing, renaming;
    private LandActionPayload pending;
    private String question;
    private long confirmAt;
    private EditBox field;
    private Button submit;

    EstateGovernmentPage(LandViewPayload view) {
        this.view = view;
        gov = view.government();
        var people = view.staff().residents();
        candidates = gov.appoint() ? people.stream().filter(r -> !r.admin()).toList() : List.of();
        var requested = java.util.Set.copyOf(gov.requests());
        requests = people.stream().filter(r -> requested.contains(r.id())).toList();
    }

    boolean back() {
        if (pending != null) pending = null;
        else if (appointing || renaming) {
            appointing = renaming = false;
            first = 0;
        } else return false;
        return true;
    }

    private void review(String action, UUID subject, String message) {
        boolean appoint = action.equals("APPOINT");
        pending = new LandActionPayload(action, view.cityId(), view.estateId(),
                appoint ? limit : renaming ? rename.strip() : "", appoint ? powers : 0, appoint ? TERMS[term] : 0,
                List.of(), view.panel() == null ? NONE : view.panel().session(),
                view.desk() == null ? NONE : view.desk().session(), subject);
        question = message;
        confirmAt = Util.getMillis() + 400;
        refresh.run();
    }

    private void select(LandViewPayload.Resident person) {
        selected = person;
        boolean current = person.id().equals(gov.governor());
        powers = current ? gov.powers() : 1;
        limit = current ? Long.toString(gov.remaining()) : "0";
        term = 1;
        refresh.run();
    }

    private int size() { return appointing ? candidates.size() : requests.size(); }

    private void page(int direction) {
        int next = first + direction * rows;
        if (next < 0 || next >= size()) return;
        first = next;
        refresh.run();
    }

    boolean scroll(double x, double y, int direction) {
        if (!renaming && pending == null && (x < layout.sideX()) == appointing
                && y >= layout.bodyTop() && y < layout.bodyBottom()) page(direction);
        return true;
    }

    void init(LandOfficeLayout layout, Font font, Controls buttons, Consumer<EditBox> add,
              Runnable refresh, Runnable close, Consumer<LandActionPayload> send) {
        this.layout = layout;
        this.font = font;
        this.refresh = refresh;
        field = null;
        submit = null;
        int y = layout.footer(), top = layout.bodyTop();
        rows = (layout.bodyHeight() - 34) / 34;
        first = Math.clamp(first / rows, 0, Math.max(0, size() - 1) / rows) * rows;
        buttons.add(12, y, 112, 24, pending == null ? "Назад" : "Отмена", Icon.CHAT_BACK, false, false, close);
        if (pending != null) {
            submit = buttons.add(408, y, 200, 24, "Подтвердить", Icon.CHECK, true,
                    pending.action().equals("UNSEAT") || pending.action().equals("DENY"), () -> send.accept(pending));
            submit.active = false;
            return;
        }
        if (!renaming && size() > rows) {
            int right = appointing ? layout.sideX() - 10 : layout.right();
            buttons.add(right - 56, top + 3, 24, 24, "Назад", Icon.COLLAPSE, false, false,
                    () -> page(-1)).active = first > 0;
            buttons.add(right - 28, top + 3, 24, 24, "Далее", Icon.EXPAND, false, false,
                    () -> page(1)).active = first + rows < size();
        }
        if (appointing) {
            for (int i = 0; i < rows && first + i < size(); i++) {
                var person = candidates.get(first + i);
                buttons.add(16, top + 34 + i * 34, 270, 29, person.name(),
                        person.equals(selected) ? Icon.CHECK : Icon.PROFILE, person.equals(selected), false,
                        () -> { if (!person.equals(selected)) select(person); });
            }
            for (int i = 0; i < RIGHTS.length; i++) {
                int bit = 1 << i;
                boolean enabled = (powers & bit) != 0;
                buttons.add(310, top + 30 + 28 * i, 288, 24, RIGHTS[i], enabled ? Icon.CHECK : ICONS[i],
                        enabled, false, () -> {
                            powers ^= bit;
                            if ((powers & EstateGovernment.EXPAND) == 0) limit = "0";
                            refresh.run();
                        });
            }
            buttons.add(310, top + 118, 288, 24, "Срок  ·  " + TERM_NAMES[term], Icon.REFRESH,
                    false, false, () -> { term = (term + 1) % TERMS.length; refresh.run(); });
            if ((powers & EstateGovernment.EXPAND) != 0) {
                field = input(add, top + 158, "Лимит расходов", limit, true);
                field.setResponder(value -> limit = value);
            }
            submit = buttons.add(408, y, 200, 24, "Проверить назначение", Icon.CHEVRON, true, false,
                    () -> {
                        if (powers != 0 && !limit.isEmpty()) review("APPOINT", selected.id(), selected.name());
                    });
            return;
        }
        if (renaming) {
            field = input(add, top + 49, "Название", rename, false);
            field.setResponder(value -> rename = value);
            submit = buttons.add(408, y, 200, 24, "Сохранить", Icon.SAVE, true, false,
                    () -> review("RENAME", NONE, rename.strip()));
            return;
        }
        buttons.add(256, top + 4, 24, 24, "Обновить", Icon.REFRESH, false, false,
                () -> send.accept(new LandActionPayload(view.desk() != null ? "DESK" : "PROFILE",
                        view.cityId(), view.estateId(), "", 0, 0, List.of(), NONE)));
        if (view.desk() != null && gov.rename()) {
            buttons.add(130, y, 158, 24, "Переименовать", Icon.EDIT, false, false, () -> {
                renaming = true;
                rename = estateName();
                refresh.run();
            });
        }
        if (gov.appoint()) {
            if (!gov.governor().equals(NONE))
                buttons.add(294, y, 120, 24, "Снять", Icon.LEAVE, false, true,
                        () -> review("UNSEAT", gov.governor(), gov.name()));
            buttons.add(420, y, 188, 24, gov.governor().equals(NONE) ? "Назначить" : "Новое назначение",
                    Icon.REPRESENTATIVE, true, false, () -> {
                        appointing = true;
                        var current = candidates.stream().filter(r -> r.id().equals(gov.governor()))
                                .findFirst().orElse(candidates.getFirst());
                        first = candidates.indexOf(current);
                        select(current);
                    }).active = !candidates.isEmpty();
        }
        if (gov.canRequest() || gov.pending()) {
            buttons.add(309, top + 104, 290, 24, gov.pending() ? "Отозвать заявку" : "Отправить заявку",
                    Icon.REQUEST, true, gov.pending(), () -> review(gov.pending() ? "CANCEL_REQ" : "REQUEST", NONE, estateName()));
        }
        if (gov.staff()) for (int i = 0; i < rows && first + i < size(); i++) {
            var person = requests.get(first + i);
            int row = top + 37 + i * 34;
            buttons.add(487, row, 80, 23, "Принять", Icon.CHECK, true, false,
                    () -> review("APPROVE", person.id(), person.name()));
            buttons.add(573, row, 25, 23, "Отклонить", Icon.CLOSE, false, true,
                    () -> review("DENY", person.id(), person.name()));
        }
    }

    private String estateName() {
        return view.holdings().stream().filter(h -> h.id().equals(view.estateId()))
                .map(LandViewPayload.Holding::name).findFirst().orElse("");
    }

    private EditBox input(Consumer<EditBox> add, int y, String hint, String initial, boolean numeric) {
        var box = new EditBox(font, 317, y + 7, 274, 14, Component.literal(hint));
        box.setBordered(false);
        box.setTextColor(TEXT);
        box.setMaxLength(numeric ? 10 : 48);
        if (numeric) box.setFilter(v -> v.isEmpty() || v.matches("[0-9]{1,10}")
                && Long.parseLong(v) <= EstateGovernment.MAX_BUDGET);
        box.setValue(initial);
        add.accept(box);
        return box;
    }

    String hint() {
        if (pending != null) return switch (pending.action()) {
            case "APPOINT" -> gov.governor().equals(NONE) ? "Срок начнётся после подтверждения. Лимит не резервирует деньги в казне."
                    : "Новое назначение заменит прежнее. Срок и расходы начнутся заново, остаток старого лимита не переносится.";
            case "UNSEAT" -> "Полномочия губернатора прекратятся. Разрешения от города и управляющего сохранятся.";
            case "APPROVE" -> "Житель сможет ставить и ломать блоки только в этом владении.";
            default -> "Проверьте решение перед отправкой.";
        };
        if (appointing) return powers == 0 ? "Выберите хотя бы одно полномочие."
                : "Губернатор может строить. Лимит действует на весь срок и расходуется только на покупку участков.";
        if (renaming) return "Название изменится для всех жителей после подтверждения.";
        if (gov.appoint() && candidates.isEmpty()) return "Для назначения нужен основной житель без прав администратора.";
        if (gov.staff()) return "Решения по заявкам действуют только в этом владении. Отозвать разрешение можно в разделе «Доступ».";
        return "Строительные права здесь не распространяются на другие владения.";
    }

    private void text(GuiGraphics g, String value, int x, int dy, int width, int color) {
        g.drawString(font, WorldMapChrome.fit(font, Component.literal(value), width),
                x, layout.bodyTop() + dy, color, false);
    }

    private void title(GuiGraphics g, int x, Icon icon, String name, int width) {
        icon.draw(g, x + 10, layout.bodyTop() + 8, true, 0);
        text(g, name, x + 32, 12, width, ACCENT);
    }

    private static String money(long value) {
        return String.format(Locale.ROOT, "%,d CR", value).replace(',', ' ');
    }

    private void overview(GuiGraphics g) {
        title(g, 12, Icon.REPRESENTATIVE, "Губернатор", 202);
        if (gov.governor().equals(NONE)) {
            text(g, "Не назначен", 24, 41, 254, TEXT);
            text(g, "Мэр или его заместитель может", 24, 66, 254, MUTED);
            text(g, "назначить жителя губернатором.", 24, 80, 254, MUTED);
            return;
        }
        text(g, gov.name(), 24, 36, 254, TEXT);
        // The server omits the private mandate for other residents.
        if (gov.powers() == 0) {
            text(g, "Губернатор действует от имени мэра", 24, 66, 254, MUTED);
            text(g, "в пределах этого владения.", 24, 80, 254, MUTED);
            return;
        }
        text(g, gov.expiresAt() == 0 ? "Бессрочно" : "До " + DATE.format(Instant.ofEpochMilli(gov.expiresAt())),
                24, 52, 254, MUTED);
        for (int i = 0; i < RIGHTS.length; i++) {
            boolean on = (gov.powers() & 1 << i) != 0;
            (on ? Icon.CHECK : ICONS[i]).draw(g, 24, layout.bodyTop() + 72 + 22 * i, on, 0);
            text(g, RIGHTS[i], 47, 76 + 22 * i, 228, on ? GREEN : MUTED);
        }
        if ((gov.powers() & EstateGovernment.EXPAND) != 0) {
            int y = layout.bodyTop();
            rounded(g, 22, y + 146, 258, 62, 5, INSET);
            text(g, "Остаток   " + money(gov.remaining()), 32, 156, 238, ACCENT);
            text(g, "Потрачено   " + money(gov.spent()) + " из " + money(gov.budget()), 32, 174, 238, MUTED);
            rounded(g, 32, y + 191, 238, 5, 2, EDGE);
            if (gov.budget() > 0 && gov.spent() > 0)
                rounded(g, 32, y + 191, Math.clamp(238L * gov.spent() / gov.budget(), 1, 238), 5, 2, GREEN);
        }
    }

    private void decision(GuiGraphics g) {
        String title = switch (pending.action()) {
            case "APPOINT" -> "Назначить губернатора?";
            case "UNSEAT" -> "Снять губернатора?";
            case "APPROVE" -> "Разрешить строительство?";
            case "DENY" -> "Отклонить заявку?";
            case "REQUEST" -> "Запросить строительство?";
            case "CANCEL_REQ" -> "Отозвать заявку?";
            default -> "Изменить название?";
        };
        title(g, 300, Icon.RECEIPT, title, 260);
        text(g, question, 312, 42, 284, TEXT);
        if (pending.action().equals("APPOINT")) {
            for (int i = 0; i < RIGHTS.length; i++) {
                boolean on = (powers & 1 << i) != 0;
                text(g, RIGHTS[i] + (on ? "  ·  Да" : "  ·  Нет"), 312, 70 + 22 * i, 284, on ? GREEN : MUTED);
            }
            text(g, "Срок  ·  " + TERM_NAMES[term], 312, 148, 284, TEXT);
            text(g, "Лимит  ·  " + money(Long.parseLong(limit)), 312, 172, 284, ACCENT);
        }
    }

    void draw(GuiGraphics g, boolean waiting) {
        int y = layout.bodyTop(), h = layout.bodyHeight();
        rounded(g, 12, y, 278, h, 6, RAISED);
        rounded(g, 300, y, 308, h, 6, INSET);
        if (submit != null) submit.active = !waiting && (pending != null ? Util.getMillis() >= confirmAt
                : appointing ? powers != 0 && !limit.isEmpty()
                : !rename.isBlank() && !rename.strip().equals(estateName()));
        if (field != null) {
            rounded(g, 310, field.getY() - 7, 288, 23, 4, field.isFocused() ? ACCENT : EDGE);
            rounded(g, 311, field.getY() - 6, 286, 21, 3, RAISED);
        }
        if (pending != null) {
            overview(g);
            decision(g);
            return;
        }
        if (appointing) {
            title(g, 12, Icon.FRIENDS, "Жители  ·  " + (first / rows + 1) + " / " + ((size() + rows - 1) / rows), 178);
            title(g, 300, Icon.REPRESENTATIVE, selected.name(), 262);
            text(g, field == null ? "Без расходов из казны" : "Лимит расходов в CR  ·  до 1 000 000 000",
                    310, field == null ? 162 : 190, 288, MUTED);
            return;
        }
        overview(g);
        if (renaming) {
            title(g, 300, Icon.EDIT, "Новое название", 262);
            text(g, "До 48 знаков. Название должно быть", 312, 92, 284, MUTED);
            text(g, "уникальным для этого города.", 312, 106, 284, MUTED);
            return;
        }
        title(g, 300, Icon.REQUEST, gov.staff() ? "Заявки на стройку  ·  " + requests.size() : "Право строительства", 202);
        if (gov.pending() || gov.canRequest()) {
            text(g, gov.pending() ? "Ваша заявка на рассмотрении." : "Отправьте запрос на строительство.", 312, 47, 284, TEXT);
            text(g, "Разрешение действует до отзыва.", 312, 66, 284, MUTED);
        } else if (requests.isEmpty()) {
            text(g, gov.staff() ? "Новых заявок нет" : view.desk() != null && view.desk().canBuild()
                    ? "Вы можете строить" : "Заявки доступны основным жителям", 312, 47, 284, TEXT);
        }
        for (int i = 0; i < rows && first + i < size(); i++) {
            int top = 34 + i * 34;
            rounded(g, 306, y + top, 296, 29, 4, RAISED);
            text(g, requests.get(first + i).name(), 314, top + 10, 167, TEXT);
        }
    }
}
