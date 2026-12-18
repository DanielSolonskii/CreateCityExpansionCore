package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.CityWorldMapSession;
import com.example.examplemod.client.map.CityMapPanel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.network.LandActionPayload;
import com.example.examplemod.network.LandViewPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static com.example.examplemod.network.LandActionPayload.NONE;

/** The player edits a draft. Only a separate, server-quoted confirmation can change land. */
public final class LandOfficeScreen extends Screen {
    private static final int GREEN = 0xffafcb8c;
    private static final int WARN = 0xfff1a184;
    private static final int OWN = 0xff65ebbf;
    private static final int TAKEN = 0xffff7863;
    private static final int[] ROOFS = {10, 17, 13, 24, 16, 11, 18, 13, 10};
    private final long opened = net.minecraft.Util.getMillis();
    private final Screen parent;
    private final AbstractContainerMenu menu;
    private LandViewPayload view, draft;
    private LandOfficeLayout layout;
    private CityMapPanel terrain;
    private BlockPos terrainAnchor;
    private ResourceLocation requestedDimension;
    private UUID officeView;
    private LandViewPayload.Holding holding;
    private Set<CityPlot> area, blocked;
    private List<CityPlot> selection = List.of(), savedSelection = List.of();
    private final ArrayDeque<List<CityPlot>> history = new ArrayDeque<>();
    private CityPlot office, center, drag, panStart;
    private double panX, panY;
    private int count = 5, first, waiting, confirmDelay;
    private String name = "", targetX = "", targetZ = "", error = "";
    private boolean release, purchaseSucceeded;
    private boolean roster;
    private EstateGovernmentPage government;
    private int profileTab, detailStart;
    private boolean editingName, intro;
    private static final String[] TABS = {"Обзор", "Земля", "Доступ", "Объекты", "Рост", "Финансы", "История"};
    private static final Icon[] TAB_ICONS = {Icon.HOME, Icon.EDIT, Icon.FRIENDS, Icon.PROJECTS,
            Icon.STATISTICS, Icon.SAVINGS, Icon.RECEIPT};
    private UUID selectedResident = NONE;
    private int rosterStart;
    private String pendingRole = "";
    private Button submit, undo;

    public static void accept(LandViewPayload incoming) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null) return;
        if (client.screen instanceof PolishedWorldMapScreen atlas) {
            if (atlas.activeAtlasTool() instanceof LandOfficeScreen editor) {
                if (!editor.view.cityId().equals(incoming.cityId()) || editor.waiting == 0) return;
                if (incoming.mode().equals("LIST")) {
                    editor.onClose();
                    if (!incoming.message().isBlank()) client.player.displayClientMessage(Component.literal(incoming.message()), true);
                } else if (editor.view.estateId().equals(incoming.estateId()) && incoming.desk() == null
                        && incoming.panel() == null) editor.refreshLand(incoming);
            } else if (atlas.acceptEstateEditor(incoming)) {
                atlas.openAtlasTool(new LandOfficeScreen(atlas, atlas.getMenu(), incoming));
            }
            return;
        }
        if (client.screen instanceof LandOfficeScreen screen) {
            if (screen.view.cityId().equals(incoming.cityId())) screen.refreshLand(incoming);
            return;
        }
        // A late preview must not reopen an office that the player already closed.
        if (!incoming.token().equals(NONE) || !(incoming.mode().equals("LIST")
                || incoming.mode().equals("FOUND") || incoming.mode().equals("MOVE")
                || incoming.mode().equals("DESK") && incoming.desk() != null)) return;
        var controller = CityPylonWorkspace.controller();
        if (controller == null && client.screen != null && !(client.screen instanceof net.minecraft.client.gui.screens.ChatScreen)) return;
        if (incoming.mode().equals("MOVE") && controller == null) return;
        client.setScreen(new LandOfficeScreen(controller == null ? null : client.screen,
                controller == null ? null : controller.getMenu(), incoming));
    }

    private LandOfficeScreen(Screen parent, AbstractContainerMenu menu, LandViewPayload view) {
        super(Component.literal("Земли и владения"));
        this.parent = parent;
        this.menu = menu;
        refreshLand(view);
    }

    private boolean isMode(String mode) { return view.mode().equals(mode); }
    private boolean hasQuote() { return !NONE.equals(view.token()); }
    private boolean canEditPlots() { return !hasQuote() && (isMode("EXPAND") || isMode("RELEASE")); }

    private void refreshLand(LandViewPayload result) {
        boolean same = view != null && view.estateId().equals(result.estateId());
        if (government != null) {
            government = same && (result.panel() != null || result.mode().equals("DESK") && result.desk() != null)
                    ? new EstateGovernmentPage(result) : null;
        }
        pendingRole = "";
        intro = editingName = false;
        if (!same || result.panel() == null || view.panel() == null) profileTab = detailStart = 0;
        if (!same || result.staff() == null || result.staff().residents().isEmpty() || result.panel() != null && profileTab != 2) {
            roster = false;
            rosterStart = 0;
            selectedResident = NONE;
        }
        purchaseSucceeded = view != null && hasQuote() && result.mode().equals("EXPAND")
                && result.selection().isEmpty() && !result.message().isBlank();
        view = result;
        holding = view.holdings().stream().filter(h -> h.id().equals(view.estateId())).findFirst().orElse(null);
        waiting = 0;
        // A fast reply can arrive between clicks of a double-click on Preview.
        confirmDelay = hasQuote() ? 12 : 0;
        error = view.message();
        area = Set.copyOf(view.area());
        blocked = Set.copyOf(view.blocked());
        office = CityPlot.at(view.dimension(), view.center());
        if (!same || isMode("MOVE") || isMode("FOUND") || hasQuote() || isMode("LIST")) {
            resetMap();
        }
        drag = panStart = null;
        selection = view.selection();
        release = isMode("RELEASE") || isMode("CLOSE");
        history.clear();
        if (!isMode("FOUND")) name = "";
        if (!hasQuote()) draft = null;
        if (minecraft != null) rebuildWidgets();
    }

    private void resetMap() {
        int x0 = office.plotX(), x1 = x0, z0 = office.plotZ(), z1 = z0;
        for (var cells : List.of(view.area(), view.selection())) {
            for (var plot : cells) {
                x0 = Math.min(x0, plot.plotX());
                x1 = Math.max(x1, plot.plotX());
                z0 = Math.min(z0, plot.plotZ());
                z1 = Math.max(z1, plot.plotZ());
            }
        }
        center = new CityPlot(view.dimension(), Math.floorDiv(x0 + x1, 2), Math.floorDiv(z0 + z1, 2));
        int span = Math.max(x1 - x0, z1 - z0) + 1;
        count = Math.clamp(span + 2 + (span % 2 == 0 ? 1 : 0), 5, isMode("MOVE") ? 103 : 25);
        if (span <= count / 2) center = office;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        if (confirmDelay > 0) confirmDelay--;
        if (view.desk() != null && (minecraft.level == null || minecraft.player == null
                || !minecraft.level.dimension().location().equals(view.dimension())
                || minecraft.player.distanceToSqr(view.desk().pos().getCenter()) > 64
                || !minecraft.level.getBlockState(view.desk().pos()).is(com.example.examplemod.CreateCityExpansionCore.ESTATE_OFFICE.get()))) {
            minecraft.setScreen(null);
            return;
        }
        if (menu != null && (minecraft.player == null || minecraft.player.containerMenu != menu)) {
            minecraft.setScreen(null);
            return;
        }
        if (waiting > 0 && --waiting == 0) {
            error = "Сервер не ответил. Обновите данные.";
            rebuildWidgets();
        }
    }

    @Override public void onClose() {
        if (government != null && waiting == 0) {
            if (!government.back()) government = null;
            error = "";
            rebuildWidgets();
            return;
        }
        if (waiting == 0 && (editingName || intro)) {
            intro = editingName = false;
            error = "";
            rebuildWidgets();
            return;
        }
        if (view.panel() != null && waiting == 0 && pendingRole.isEmpty()) {
            focusEstate(view.estateId());
            return;
        }
        if (roster && waiting == 0) {
            if (pendingRole.isEmpty()) roster = false;
            pendingRole = "";
            error = "";
            rebuildWidgets();
            return;
        }
        if (hasQuote() && waiting == 0) {
            cancelQuote();
            return;
        }
        if (parent instanceof PolishedWorldMapScreen atlas) {
            if (atlas.ownsAtlasTool(this)) atlas.closeEstateEditor(view);
            return;
        }
        minecraft.setScreen(menu != null && minecraft.player != null && minecraft.player.containerMenu == menu ? parent : null);
    }

    private void requestLand(LandActionPayload packet) {
        if (waiting != 0) return;
        waiting = 140;
        for (var child : children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget) widget.active = false;
        }
        PacketDistributor.sendToServer(view.desk() == null ? packet : packet.withDesk(view.desk().session(), packet.subject()));
    }

    private void chooseEstate(UUID id) {
        requestLand(new LandActionPayload("SELECT", view.cityId(), id, "", 0, 0, List.of(), NONE));
    }

    private void cancelQuote() {
        if (draft == null) {
            requestLand(new LandActionPayload(isMode("MOVE") ? "MOVE" : "OPEN", view.cityId(), NONE, "", 0, 0, List.of(), NONE));
            return;
        }
        var previous = draft;
        var chosen = isMode("CLOSE") ? savedSelection : selection;
        boolean wasRelease = isMode("RELEASE");
        refreshLand(previous);
        release = wasRelease;
        selection = chosen;
        rebuildWidgets();
    }

    private void requestClosure() {
        draft = view;
        savedSelection = selection;
        requestLand(new LandActionPayload("CLOSE", view.cityId(), view.estateId(), "", 0, 0, List.of(), NONE));
    }

    private void tryPreview() {
        if (hasQuote()) {
            requestLand(new LandActionPayload("CONFIRM", view.cityId(), view.estateId(), "", 0, 0, List.of(), view.token()));
            return;
        }
        int x = 0, z = 0;
        String action = release ? "RELEASE" : isMode("FOUND") ? "FOUND" : "EXPAND";
        if (isMode("MOVE")) {
            action = "RELOCATE";
            try {
                x = Integer.parseInt(targetX);
                z = Integer.parseInt(targetZ);
            } catch (NumberFormatException invalid) {
                error = "Введите целые координаты X и Z в блоках.";
                return;
            }
        }
        draft = view;
        requestLand(new LandActionPayload(action, view.cityId(), view.estateId(), name.strip(), x, z, isMode("FOUND") ? List.of() : selection, NONE));
    }

    private Button officeButton(int x, int y, int w, int h, String text, Icon icon, boolean primary,
                                boolean danger, Runnable action) {
        return addRenderableWidget(new Button(x, y, w, h, Component.literal(text), button -> action.run(),
                narration -> narration.get()) {
            private final LogisticsCommunityChrome.Control face = new LogisticsCommunityChrome.Control();

            @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partialTick) {
                int left = getX(), top = getY(), width = getWidth(), height = getHeight();
                float amount = face.draw(g, left, top, width, height, active, primary, danger, false,
                        isHovered(), false, isFocused(), CommunityFx.reduced);
                boolean lit = active && (primary || isHoveredOrFocused());
                var font = LandOfficeScreen.this.font;
                String label = width < 32 ? "" : WorldMapChrome.fit(font, getMessage(), width - 32);
                int start = left + (width - font.width(label) - (label.isEmpty() ? 16 : 21)) / 2;
                icon.draw(g, start, top + (height - 16) / 2, lit, amount);
                if (!label.isEmpty()) g.drawString(font, label, start + 21, top + (height - font.lineHeight) / 2,
                        !active ? 0xff918a7c : danger ? WARN : lit ? ACCENT : TEXT, false);
            }
        });
    }

    private EditBox officeField(int x, int width, String hint, String initial, boolean numeric) {
        var label = Component.literal(hint);
        var box = new EditBox(font, x + 7, layout.bodyTop() + 31, width - 14, 14, label);
        box.setBordered(false);
        box.setTextColor(TEXT);
        box.setMaxLength(numeric ? 9 : 48);
        if (numeric) box.setFilter(value -> value.matches("-?[0-9]{0,8}"));
        box.setHint(label);
        box.setValue(initial);
        return addRenderableWidget(box);
    }

    @Override protected void init() {
        CommunityFx.load();
        layout = LandOfficeLayout.calculate(width, height);
        if (view.panel() != null && government == null) layout = layout.withTabs();
        count = Math.min(count, layout.fitCells());
        int x = layout.sideX() + 12, w = layout.sideWidth() - 24, y = layout.footer();
        EditBox field = null;
        undo = submit = null;
        officeButton(574, 24, 24, 24, "Закрыть", Icon.CLOSE, false, false, this::onClose);
        if (government != null) {
            government.init(layout, font, this::officeButton, this::addRenderableWidget,
                    () -> { error = ""; rebuildWidgets(); }, this::onClose, this::requestLand);
            return;
        }
        if (view.panel() != null) {
            initProfile();
            return;
        }
        if (isMode("DESK")) {
            initDesk();
            return;
        }
        if (isMode("LIST")) {
            initList();
            return;
        }
        officeButton(12, y, 112, 24, hasQuote() ? "Отмена" : parent instanceof PolishedWorldMapScreen ? "К атласу"
                : isMode("MOVE") || view.desk() != null ? "Назад" : menu != null ? "К обзору" : "К списку",
                Icon.CHAT_BACK, false, false, () -> {
            if (hasQuote() || parent instanceof PolishedWorldMapScreen || isMode("MOVE") || isMode("FOUND") && view.desk() != null) onClose();
            else if (view.desk() != null) deskAction("DESK", NONE);
            else if (menu != null && holding != null) openProfile(holding.id());
            else requestLand(new LandActionPayload("OPEN", view.cityId(), NONE, "", 0, 0, List.of(), NONE));
        });
        String action = !hasQuote() ? "Предпросмотр" : isMode("MOVE") ? "Забрать пилон"
                : isMode("CLOSE") ? "Закрыть владение" : release ? "Освободить" : "Подтвердить";
        Icon icon = !hasQuote() ? Icon.SEARCH : isMode("MOVE") ? Icon.TRANSFER : release ? Icon.DISSOLVE : Icon.CHECK;
        submit = officeButton(426, y, 182, 24, action, icon, true, release && hasQuote(), this::tryPreview);
        if (hasQuote()) {
            submit.active = confirmDelay == 0;
            return;
        }
        if (isMode("FOUND")) {
            field = officeField(x, w, "Название владения", name, false);
            field.setResponder(value -> name = value);
        } else if (isMode("MOVE")) {
            int half = (w - 8) / 2;
            field = officeField(x, half, "X в блоках", targetX, true);
            field.setResponder(value -> targetX = value);
            officeField(x + half + 8, half, "Z в блоках", targetZ, true).setResponder(value -> targetZ = value);
        } else {
            undo = officeButton(130, y, 117, 24, "Отменить", Icon.REFRESH, false, false, this::revertSelection);
            if (view.owner() && area.size() == 1) {
                officeButton(253, y, 167, 24, "Закрыть владение", Icon.DISSOLVE, false, false, this::requestClosure);
            } else if (view.owner() && area.size() > 1) {
                officeButton(253, y, 167, 24, release ? "К расширению" : "Освободить участок",
                        release ? Icon.EDIT : Icon.LEAVE, false, false, () -> {
                    release = !release;
                    error = "";
                    history.clear();
                    selection = List.of();
                    rebuildWidgets();
                });
            }
        }
        if (field != null) setInitialFocus(field);
        updateControls();
    }

    private void deskAction(String action, UUID subject) {
        if (view.panel() != null) {
            profileAction(action, subject, "");
            return;
        }
        requestLand(new LandActionPayload(action, view.cityId(), view.estateId(), "", 0, 0, List.of(),
                NONE, view.desk().session(), subject));
    }

    private void deskPage(int direction) {
        int rows = layout.deskRows();
        int last = (view.staff().residents().size() - 1) / rows * rows;
        int start = Math.clamp(rosterStart + direction * rows, 0, last);
        if (start == rosterStart) return;
        rosterStart = start;
        selectedResident = NONE;
        error = "";
        rebuildWidgets();
    }

    private void chooseResident(UUID resident) {
        selectedResident = resident;
        pendingRole = "";
        error = "";
        rebuildWidgets();
    }

    private void changeResident(String action) {
        pendingRole = action;
        error = "";
        confirmDelay = 8;
        rebuildWidgets();
    }

    private void governmentButton(int x, int w) {
        var gov = view.government();
        String label = gov.pending() ? "Моя заявка" : gov.canRequest() ? "Запросить доступ"
                : !gov.requests().isEmpty() ? "Заявки · " + gov.requests().size() : "Управление";
        officeButton(x, layout.footer(), w, 24, label, Icon.REPRESENTATIVE,
                !gov.requests().isEmpty() || gov.canRequest(), false, () -> {
                    government = new EstateGovernmentPage(view);
                    error = "";
                    drag = panStart = null;
                    rebuildWidgets();
                });
    }

    private void initDesk() {
        int y = layout.footer();
        var desk = view.staff();
        if (!roster) {
            officeButton(12, y, 112, 24, "Выйти", Icon.CHAT_BACK, false, false, this::onClose);
            governmentButton(130, 164);
            if (!desk.residents().isEmpty() && view.government().staff()) {
                officeButton(300, y, 148, 24, "Доступ жителей", Icon.FRIENDS,
                        !desk.admin(), false, () -> {
                            roster = true;
                            error = "";
                            rebuildWidgets();
                        });
            }
            if (view.government().expand()) officeButton(454, y, 154, 24, "Участки", Icon.EDIT, true, false,
                    () -> chooseEstate(view.estateId()));
            return;
        }
        var people = desk.residents();
        int rows = layout.deskRows();
        int top = layout.bodyTop(), x = layout.sideX();
        boolean pending = !pendingRole.isEmpty();
        int selected = -1;
        for (int i = 0; i < people.size(); i++) if (people.get(i).id().equals(selectedResident)) selected = i;
        if (selected < 0) {
            rosterStart = Math.clamp(rosterStart / rows, 0, (people.size() - 1) / rows) * rows;
            selected = rosterStart;
            for (int i = rosterStart; i < Math.min(people.size(), rosterStart + rows); i++) {
                if (!people.get(i).admin() && !people.get(i).id().equals(minecraft.player.getUUID())) {
                    selected = i;
                    break;
                }
            }
        }
        var person = people.get(selected);
        selectedResident = person.id();
        rosterStart = selected / rows * rows;
        if (people.size() > rows) {
            officeButton(x + 252, top + 2, 24, 24, "Предыдущие", Icon.COLLAPSE, false, false,
                    () -> deskPage(-1)).active = !pending && rosterStart > 0;
            officeButton(x + 282, top + 2, 24, 24, "Следующие", Icon.EXPAND, false, false,
                    () -> deskPage(1)).active = !pending && rosterStart + rows < people.size();
        }
        for (int i = 0; i < rows && rosterStart + i < people.size(); i++) {
            var row = people.get(rosterStart + i);
            boolean active = row.id().equals(selectedResident);
            officeButton(x + 219, top + 37 + i * 34, 82, 22, active ? "Выбран" : "Выбрать",
                    active ? Icon.CHECK : Icon.CHEVRON, active, false, () -> chooseResident(row.id())).active = !pending;
        }
        officeButton(12, y, 112, 24, pending ? "Отмена" : view.panel() != null ? "К списку" : "К карте",
                Icon.CHAT_BACK, false, false, this::onClose);
        if (pending) {
            boolean revoke = pendingRole.equals("REVOKE") || pendingRole.equals("DISMISS");
            submit = officeButton(406, y, 202, 24, "Подтвердить", Icon.CHECK, true, revoke,
                    () -> deskAction(pendingRole, selectedResident));
            submit.active = confirmDelay == 0;
            return;
        }
        boolean steward = person.id().equals(desk.steward());
        if (desk.admin()) {
            officeButton(144, y, 230, 24, steward ? "Снять управляющего" : "Назначить управляющим",
                    Icon.REPRESENTATIVE, false, steward, () -> changeResident(steward ? "DISMISS" : "STEWARD"))
                    .active = steward || !person.admin();
        }
        officeButton(382, y, 226, 24, person.builder() ? "Отозвать разрешение" : "Разрешить строительство",
                Icon.ACCESS, true, person.builder(), () -> changeResident(person.builder() ? "REVOKE" : "BUILD"))
                .active = person.builder() || !steward && !person.cityBuilder()
                        && !person.id().equals(view.government().governor());
    }

    private void updateControls() {
        if (waiting != 0 || submit == null) return;
        if (editingName) {
            submit.active = !name.isBlank() && !name.strip().equals(holding.name());
            return;
        }
        if (roster) {
            submit.active = confirmDelay == 0;
            return;
        }
        if (undo != null) undo.active = !history.isEmpty() || !selection.isEmpty();
        submit.active = hasQuote() ? confirmDelay == 0
                : isMode("MOVE") ? !targetX.isBlank() && !targetZ.isBlank()
                : isMode("FOUND") ? !name.isBlank() && !blocked.contains(office)
                : !selection.isEmpty() && localCheck(selection).isEmpty();
    }

    private String localCheck(List<CityPlot> plots) {
        return LandOfficeLayout.selectionProblem(office, area, blocked, plots, release, view.prices().size());
    }

    private void revertSelection() {
        selection = history.isEmpty() ? List.of() : history.pop();
        error = "";
    }

    private void dropRectangle(CityPlot end) {
        if (end == null) return;
        var next = release ? List.of(end) : LandOfficeLayout.selectRectangle(selection, drag, end);
        error = localCheck(next);
        if (!error.isBlank()) return;
        if (!next.equals(selection)) {
            if (history.size() >= 32) history.removeLast();
            history.push(selection);
            selection = next;
        }
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        x = layout.frame().localX(x);
        y = layout.frame().localY(y);
        if (waiting != 0) return true;
        if (government != null) return super.mouseClicked(x, y, button);
        if (isMode("LIST") && !intro && button == 0 && x >= layout.sideX() && x < layout.right() - 36
                && y >= layout.bodyTop() + 32 && y < layout.bodyTop() + 32 + layout.holdingRows() * 60) {
            int i = first + (int)(y - layout.bodyTop() - 32) / 60;
            if (i < view.holdings().size()) {
                var id = view.holdings().get(i).id();
                if (id.equals(view.estateId())) openProfile(id);
                else focusEstate(id);
                return true;
            }
        }
        if (!isMode("LIST") || holding != null) {
            var plot = layout.plotAt(center, count, x, y);
            if (plot != null && button == 2) {
                resetMap();
                count = Math.min(count, layout.fitCells());
                return true;
            }
            if (plot != null && button == 1) {
                panStart = center;
                panX = x;
                panY = y;
                return true;
            }
            if (plot != null && button == 0 && canEditPlots()) {
                drag = plot;
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        x = layout.frame().localX(x);
        y = layout.frame().localY(y);
        dx /= layout.frame().scale();
        dy /= layout.frame().scale();
        if (button == 1 && panStart != null) {
            int cell = layout.cellSize(count);
            var proposed = panStart.offset((int) Math.round((panX - x) / cell), (int) Math.round((panY - y) / cell));
            int range = area.size() + 12;
            center = office.offset(Math.clamp(proposed.plotX() - office.plotX(), -range, range),
                    Math.clamp(proposed.plotZ() - office.plotZ(), -range, range));
            return true;
        }
        return drag != null || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        x = layout.frame().localX(x);
        y = layout.frame().localY(y);
        if (button == 1 && panStart != null) {
            panStart = null;
            return true;
        }
        if (button == 0 && drag != null) {
            dropRectangle(layout.plotAt(center, count, x, y));
            drag = null;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        x = layout.frame().localX(x);
        y = layout.frame().localY(y);
        if (waiting != 0 || drag != null || panStart != null || dy == 0) return false;
        if (government != null) return government.scroll(x, y, dy > 0 ? -1 : 1);
        if (roster && x >= layout.sideX() && y >= layout.bodyTop() && y <= layout.bodyBottom()) {
            if (pendingRole.isEmpty()) deskPage(dy > 0 ? -1 : 1);
            return true;
        }
        if (isMode("LIST") && !intro && x >= layout.sideX()) {
            listPage(dy > 0 ? -1 : 1);
            return true;
        }
        if (view.panel() != null && (profileTab == 3 || profileTab == 6) && x >= layout.sideX()) {
            changePage(dy > 0 ? -1 : 1);
            return true;
        }
        if (layout.plotAt(center, count, x, y) == null) return false;
        count = Math.clamp(count + (dy > 0 ? -2 : 2), 5, isMode("MOVE") ? layout.fitCells() : 25);
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (canEditPlots() && waiting == 0 && hasControlDown() && key == org.lwjgl.glfw.GLFW.GLFW_KEY_Z) {
            revertSelection();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }


    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float pt) {
        updateControls();
        var frame = layout.frame();
        int mx = (int)Math.floor(frame.localX(mouseX)), my = (int)Math.floor(frame.localY(mouseY));
        g.fill(0, 0, width, height, 0x99090e10);
        g.pose().pushPose();
        g.pose().translate(frame.x(), frame.y(), 0);
        g.pose().scale(frame.scale(), frame.scale(), 1);
        panel(g, 0, 0, CommunityV2Layout.WIDTH, frame.height());
        drawHeader(g);
        if (government != null) government.draw(g, waiting != 0);
        else if (isMode("LIST")) {
            if (holding != null) drawPlotGrid(g, mx, my);
            drawOfficeList(g);
        }
        else {
            drawPlotGrid(g, mx, my);
            if (roster) drawRoster(g);
            else if (view.panel() != null) drawProfile(g);
            else if (isMode("MOVE")) drawMoveDetails(g);
            else drawLandDetails(g);
        }
        drawStatus(g);
        for (var widget : renderables) widget.render(g, mx, my, pt);
        g.flush();
        g.pose().popPose();
        if (government == null && !roster && view.panel() != null && profileTab == 6) {
            EstatePanelContent.historyTooltip(g, font, layout, view.panel(), detailStart, mx, my, mouseX, mouseY);
        } else if (government == null) drawPriceTooltip(g, mouseX, mouseY, mx, my);
    }

    private void drawText(GuiGraphics g, String text, int x, int y, int w, int color) {
        g.drawString(font, WorldMapChrome.fit(font, Component.literal(text), w), x, y, color, false);
    }

    private void drawWrapped(GuiGraphics g, String text, int x, int y, int w, int rows, int color) {
        var lines = font.split(Component.literal(text), w);
        for (int i = 0; i < Math.min(rows, lines.size()); i++)
            g.drawString(font, lines.get(i), x, y + i * 10, color, false);
    }

    private static String money(long value) {
        return String.format(java.util.Locale.ROOT, "%,d CR", value).replace(',', ' ');
    }

    private void drawHeader(GuiGraphics g) {
        String title = view.panel() != null ? holding.name() : isMode("DESK") ? "Контора владения" : isMode("MOVE") ? "Перенос города" : isMode("CLOSE") ? "Закрытие владения"
                : isMode("LIST") ? "Владения города" : isMode("FOUND") ? "Новое владение"
                : release ? "Освобождение участка" : "Расширение владения";
        rounded(g, 12, 12, 596, 48, 6, RAISED);
        rounded(g, 20, 19, 34, 34, 5, INSET);
        Icon emblem = isMode("MOVE") ? Icon.TRANSFER : isMode("LIST") ? Icon.CITY : Icon.HOME;
        g.pose().pushPose();
        g.pose().translate(25, 24, 0);
        g.pose().scale(1.5f, 1.5f, 1);
        emblem.draw(g, 0, 0, true, 0);
        g.pose().popPose();
        drawText(g, government == null ? title : holding.name(), 64, 23, 205, TEXT);
        boolean local = view.desk() != null && !view.desk().admin();
        String role = view.owner() ? "Мэр" : !local ? "Администратор"
                : view.government().governor().equals(minecraft.player.getUUID()) ? "Губернатор"
                : view.desk().steward().equals(minecraft.player.getUUID()) ? "Управляющий" : "Житель";
        drawText(g, view.cityName() + "  ·  " + role, 64, 39, 205, MUTED);
        drawSkyline(g);
        g.fill(418, 21, 419, 51, EDGE);
        if (local && view.government().expand()) {
            Icon.SAVINGS.draw(g, 430, 28, true, 0);
            drawText(g, "Лимит расходов", 452, 23, 114, MUTED);
            drawText(g, money(view.government().remaining()), 452, 39, 114, ACCENT);
            return;
        }
        if (local) {
            Icon.ACCESS.draw(g, 430, 28, true, 0);
            drawText(g, "Ваш доступ", 452, 23, 114, MUTED);
            drawText(g, view.desk().canBuild() ? "Строительство" : "Использование", 452, 39, 114, GREEN);
            return;
        }
        Icon.SAVINGS.draw(g, 430, 28, true, 0);
        drawText(g, "Казна города", 452, 23, 114, MUTED);
        drawText(g, money(view.balance()), 452, 39, 114, ACCENT);
    }

    /** A lit town and a survey flag, drawn on the same pixel grid as the Community dashboard. */
    private void drawSkyline(GuiGraphics g) {
        long age = net.minecraft.Util.getMillis() - opened;
        float phase = CommunityFx.reduced ? 1 : CommunityFx.ease(age / 540.0);
        rounded(g, 362, 32 - Math.round(12 * phase), 17, 17, 8, 0xffe6ae6e);
        for (int i = 0; i < ROOFS.length; i++) {
            int x = 278 + 14 * i, roof = 52 - ROOFS[i];
            g.fill(x, roof, x + 13, 52, INSET);
            g.fill(x, roof, x + 13, roof + 2, EDGE);
            boolean lit = CommunityFx.reduced || age > i * 46L;
            for (int y = roof + 5; y < 50; y += 6) {
                g.fill(x + 2, y, x + 5, y + 3, lit && (i + y) % 4 != 0 ? ACCENT : EDGE);
                g.fill(x + 8, y, x + 11, y + 3, lit && (i + y) % 3 != 1 ? 0xff92bdc7 : EDGE);
            }
        }
        g.fill(326, 16, 327, 28, MUTED);
        g.fill(327, 16, 337, 21, ACCENT);
        g.fill(336, 17, 339, 22, 0xffc28c42);
        g.fill(273, 52, 409, 54, EDGE);
    }

    private void focusEstate(UUID id) {
        requestLand(new LandActionPayload("OPEN", view.cityId(), id, "", 0, 0, List.of(), NONE));
    }

    private void openProfile(UUID id) {
        if (menu == null) chooseEstate(id);
        else requestLand(new LandActionPayload("PROFILE", view.cityId(), id, "", 0, 0, List.of(), NONE));
    }

    private void profileAction(String action, UUID subject, String title) {
        requestLand(new LandActionPayload(action, view.cityId(), view.estateId(), title, 0, 0, List.of(),
                view.panel().session(), NONE, subject));
    }

    private void listPage(int direction) {
        int start = first + direction * layout.holdingRows();
        if (start >= 0 && start < view.holdings().size()) focusEstate(view.holdings().get(start).id());
    }

    private void initList() {
        int top = layout.bodyTop(), y = layout.footer(), rows = layout.holdingRows();
        int size = view.holdings().size();
        first = holding == null ? 0 : Math.max(0, view.holdings().indexOf(holding)) / rows * rows;
        officeButton(12, y, 112, 24, "Назад", Icon.CHAT_BACK, false, false, this::onClose);
        if (intro) return;
        if (size > rows) {
            officeButton(552, top + 1, 24, 24, "Предыдущие", Icon.COLLAPSE, false, false,
                    () -> listPage(-1)).active = first > 0;
            officeButton(582, top + 1, 24, 24, "Следующие", Icon.EXPAND, false, false,
                    () -> listPage(1)).active = first + rows < size;
        }
        for (int i = 0; i < rows && first + i < size; i++) {
            var h = view.holdings().get(first + i);
            officeButton(576, top + 48 + i * 60, 24, 24, "Открыть " + h.name(), Icon.CHEVRON,
                    h.equals(holding), false, () -> openProfile(h.id()));
        }
        if (size < view.slots()) {
            officeButton(size == 0 ? 406 : 197, y, 202, 24, menu == null ? "Основать здесь" : "Как основать",
                    Icon.HOME, size == 0, false, () -> {
                        if (menu == null) chooseEstate(NONE);
                        else {
                            intro = true;
                            error = "";
                            rebuildWidgets();
                        }
                    });
        }
        if (holding != null)
            officeButton(407, y, 201, 24, menu == null ? "Управление землёй" : "Открыть владение",
                    Icon.CHEVRON, true, false, () -> openProfile(holding.id()));
    }

    private String distanceLabel(LandViewPayload.Holding h) {
        if (!minecraft.level.dimension().location().equals(h.dimension())) return "Другой мир";
        double dx = h.office().getX() + .5 - minecraft.player.getX();
        double dz = h.office().getZ() + .5 - minecraft.player.getZ();
        long distance = Math.round(Math.hypot(dx, dz));
        return distance < 10000 ? distance + " м" : Math.round(distance / 1000.0) + " км";
    }

    private void drawOfficeList(GuiGraphics g) {
        int y = layout.bodyTop(), x = layout.sideX(), w = layout.sideWidth(), size = view.holdings().size();
        if (holding == null || intro) {
            drawGuide(g);
            return;
        }
        Icon.OWNERSHIP.draw(g, x + 5, y + 5, true, 0);
        drawText(g, "Владения  " + size + " / " + view.slots(), x + 28, y + 9, 118, TEXT);
        int plots = view.holdings().stream().mapToInt(LandViewPayload.Holding::size).sum();
        drawText(g, plots * 2500L + " м²", x + 151, y + 9, 95, MUTED);
        for (int i = 0; i < layout.holdingRows() && first + i < size; i++) {
            var h = view.holdings().get(first + i);
            int row = y + 32 + i * 60;
            boolean selected = h.equals(holding);
            rounded(g, x, row, w, 55, 6, selected ? RAISED : INSET);
            if (selected) g.fill(x + 1, row + 6, x + 3, row + 49, ACCENT);
            Icon.HOME.draw(g, x + 9, row + 4, selected, 0);
            drawText(g, h.name(), x + 30, row + 8, 177, selected ? ACCENT : TEXT);
            drawText(g, "Ур. " + h.level(), x + 219, row + 8, 46, ACCENT);
            drawText(g, "Участки  " + h.size() + " / " + h.capacity(), x + 12, row + 24, 126, MUTED);
            drawText(g, h.size() * 2500L + " м²", x + 144, row + 24, 80, TEXT);
            drawText(g, distanceLabel(h), x + 225, row + 24, 48, MUTED);
            Icon.REPRESENTATIVE.draw(g, x + 10, row + 35, !h.steward().isBlank(), 0);
            drawText(g, h.steward().isBlank() ? "Управляет город" : h.steward(), x + 30, row + 39, 130, MUTED);
            drawText(g, h.canGrow() ? "Доступен рост" : "Приват города", x + 165, row + 39, 108, h.canGrow() ? ACCENT : GREEN);
        }
    }

    private void drawGuide(GuiGraphics g) {
        int x = holding == null ? layout.left() : layout.sideX();
        int w = layout.right() - x, y = layout.bodyTop();
        rounded(g, x, y, w, layout.bodyHeight(), 6, INSET);
        int mid = x + w / 2;
        g.pose().pushPose();
        g.pose().translate(mid - 24, y + 15, 0);
        g.pose().scale(3, 3, 1);
        g.renderItem(com.example.examplemod.CreateCityExpansionCore.ESTATE_OFFICE_ITEM.get().getDefaultInstance(), 0, 0);
        g.pose().popPose();
        g.drawCenteredString(font, intro ? "Основание владения" : "У города пока нет владений", mid, y + 75, ACCENT);
        if (view.slots() == 0) return;
        int left = mid - 136;
        drawWrapped(g, intro ? "Соберите контору из четырёх досок, латунного листа, пустой карты, пера и чернильного мешка."
                : "Поставьте контору на свободной земле и нажмите ПКМ. Ввести команду /estate можно прямо на месте.", left, y + 98, 272, 4, TEXT);
        drawWrapped(g, intro ? "Откройте стол на свободной земле. Проверьте карту и цену первого участка перед оплатой."
                : "Покупка закрепит за городом участок 50 × 50 блоков. Городской приват включится сразу.", left, y + 148, 272, 4, MUTED);
    }

    private void setPage(int tab) {
        if (tab == 1) {
            chooseEstate(view.estateId());
            return;
        }
        roster = tab == 2;
        profileTab = tab;
        detailStart = 0;
        error = "";
        rebuildWidgets();
    }

    private void changePage(int direction) {
        int size = profileTab == 3 ? view.panel().sites().size() : view.panel().history().size();
        int start = detailStart + direction * layout.panelRows();
        if (start >= 0 && start < size) {
            detailStart = start;
            rebuildWidgets();
        }
    }

    private void initProfile() {
        int y = layout.footer();
        for (int i = 0; i < TABS.length; i++) {
            int tab = i;
            officeButton(layout.tabX(i), 66, layout.tabWidth(i), 24, TABS[i], TAB_ICONS[i],
                    profileTab == i, false, () -> setPage(tab)).active = pendingRole.isEmpty() && !editingName;
        }
        if (roster) {
            initDesk();
            return;
        }
        officeButton(12, y, 112, 24, editingName ? "Отмена" : "К списку", Icon.CHAT_BACK, false, false, this::onClose);
        if (editingName) {
            var field = officeField(layout.sideX() + 12, layout.sideWidth() - 24, "Название владения", name, false);
            field.setResponder(value -> name = value);
            setInitialFocus(field);
            submit = officeButton(412, y, 196, 24, "Сохранить", Icon.SAVE, true, false,
                    () -> profileAction("RENAME", NONE, name.strip()));
            updateControls();
            return;
        }
        if (profileTab == 0) {
            governmentButton(130, 142);
            officeButton(278, y, 160, 24, "Переименовать", Icon.EDIT, false, false, () -> {
                editingName = true;
                error = "";
                name = holding.name();
                rebuildWidgets();
            });
        }
        if (profileTab == 3 || profileTab == 6) {
            var size = profileTab == 3 ? view.panel().sites().size() : view.panel().history().size();
            int rows = layout.panelRows();
            detailStart = Math.clamp(detailStart / rows, 0, Math.max(0, size - 1) / rows) * rows;
            if (size > rows) {
                officeButton(552, layout.bodyTop(), 24, 24, "Предыдущие", Icon.COLLAPSE, false, false,
                        () -> changePage(-1)).active = detailStart > 0;
                officeButton(582, layout.bodyTop(), 24, 24, "Следующие", Icon.EXPAND, false, false,
                        () -> changePage(1)).active = detailStart + rows < size;
            }
            officeButton(412, y, 196, 24, "Обновить", Icon.REFRESH, true, false, () -> openProfile(view.estateId()));
        } else {
            officeButton(444, y, 164, 24, "Участки", Icon.EDIT, true, false, () -> chooseEstate(view.estateId()));
        }
    }

    private void drawProfile(GuiGraphics g) {
        if (editingName) {
            int x = layout.sideX(), y = layout.bodyTop(), w = layout.sideWidth();
            rounded(g, x, y, w, layout.bodyHeight(), 6, INSET);
            drawText(g, "Новое название", x + 12, y + 9, w - 24, ACCENT);
            drawField(g, x + 12, w - 24);
            drawWrapped(g, "До 48 знаков. Название должно быть уникальным в этом городе.", x + 12, y + 61, w - 24, 3, TEXT);
            drawWrapped(g, "Границы, контора, права жителей и история сохранятся.", x + 12, y + 105, w - 24, 3, MUTED);
            return;
        }
        new EstatePanelContent(g, font, layout, view, holding).render(profileTab, detailStart);
    }

    private String profileStatus() {
        if (intro) return "При управлении несколькими городами используйте /estate <город> на месте основания.";
        if (isMode("LIST")) {
            if (holding == null) return view.slots() == 0 ? "Для этого уровня города регистрация недоступна."
                    : "После основания владение появится здесь. Отдельная плата за установку конторы не взимается.";
            return (view.holdings().size() >= view.slots() ? "Лимит владений достигнут. " : "")
                    + "Выберите карточку для просмотра карты. Стрелка открывает управление.";
        }
        if (editingName) return "Название изменится для всех жителей после сохранения.";
        if (roster) return deskStatus();
        return switch (profileTab) {
            case 3 -> "Показаны зарегистрированные объекты, доступные вам в границах владения.";
            case 4 -> view.hint();
            case 5 -> "Расширение оплачивается из казны города. Перед покупкой сервер повторно проверит цену.";
            case 6 -> "Последние 20 изменений по местному времени. Наведите курсор на решение для подробностей.";
            default -> "Для управления на месте поставьте контору на участке с флажком. Перенос стола не снимает защиту.";
        };
    }

    private void drawMeter(GuiGraphics g, int x, int y, int w, int value, int capacity) {
        rounded(g, x, y, w, 5, 2, EDGE);
        if (value > 0) rounded(g, x, y, Math.clamp(value * w / Math.max(1, capacity), 1, w), 5, 2, GREEN);
    }

    @Override public void removed() {
        if (terrain != null) terrain.releaseTerrainTextures();
        terrain = null;
        if (officeView != null && officeView.equals(CityPublicDirectory.viewId())) CityPublicDirectory.reset();
        officeView = null;
        super.removed();
    }

    private boolean drawTerrain(GuiGraphics g, int x, int y, int size, int cell) {
        var dimension = view.dimension();
        var session = CityWorldMapSession.INSTANCE;
        if (terrain != null && (!terrain.dimensionId().equals(dimension)
                || !terrainAnchor.equals(session.getPylonPos()))) {
            terrain.releaseTerrainTextures();
            terrain = null;
        }
        // Borrow the pylon's atlas session when possible. A standalone /estate owns its view.
        if (CityPublicDirectory.worldId(dimension) == null) {
            if (!dimension.equals(requestedDimension) || CityPublicDirectory.viewId() == null) {
                requestedDimension = dimension;
                CityPublicDirectory.open(dimension);
                officeView = CityPublicDirectory.viewId();
            }
            return false;
        }
        requestedDimension = dimension;
        if (session.getPylonPos() == null || !dimension.equals(session.getDimensionId())) return false;
        if (terrain == null) {
            terrainAnchor = session.getPylonPos();
            terrain = new CityMapPanel(terrainAnchor, dimension, List.of());
        }
        int margin = x - layout.left() - 6;
        return terrain.renderLandTerrain(g, x - margin, y, size + 2 * margin, size,
                center.centerX(), center.centerZ(), cell / (double) CityPlot.PLOT_SIZE);
    }

    private void drawPlotGrid(GuiGraphics g, int mx, int my) {
        int x0 = layout.gridX(count), y0 = layout.gridY(count), cell = layout.cellSize(count);
        var over = layout.plotAt(center, count, mx, my);
        var draw = selection;
        if (drag != null && over != null) {
            draw = release ? List.of(over) : LandOfficeLayout.selectRectangle(selection, drag, over);
        }
        boolean bad = canEditPlots() && !localCheck(draw).isEmpty();
        Set<CityPlot> active = Set.copyOf(draw);
        int left = layout.left(), top = layout.bodyTop(), bottom = layout.bodyBottom();
        rounded(g, left, top, layout.mapWidth(), layout.bodyHeight(), 6, INSET);
        Icon.OWNERSHIP.draw(g, left + 10, top + 4, true, 0);
        drawText(g, dimensionName(), left + 32, top + 8, 136, TEXT);
        drawText(g, "50 × 50 блоков", left + 180, top + 8, 92, MUTED);
        int size = count * cell;
        boolean surveyed = drawTerrain(g, x0, y0, size, cell);
        int right = x0 + size, end = y0 + size;
        g.fill(left + 6, y0, x0, end, 0x9913100c);
        g.fill(right, y0, left + layout.mapWidth() - 6, end, 0x9913100c);
        if (cell >= 5) {
            for (int i = 0; i <= count; i++) {
                int dx = x0 + i * cell, dy = y0 + i * cell;
                g.fill(dx, y0, dx + 1, end, 0x7019150e);
                g.fill(x0, dy, right, dy + 1, 0x7019150e);
            }
        }
        g.renderOutline(x0 - 1, y0 - 1, size + 2, size + 2, 0xbfe9d6ad);
        Set<CityPlot> choice = isMode("FOUND") ? Set.of(office) : active;
        boolean preview = !choice.isEmpty() && !bad && (isMode("EXPAND") || isMode("RELEASE"));
        var after = preview ? LandOfficeLayout.futureArea(area, choice, release) : area;
        var available = canEditPlots() && !release && cell >= 8 && active.size() < view.prices().size()
                ? LandOfficeLayout.frontier(after, blocked) : Set.<CityPlot>of();
        for (int i = 0; i < count; i++) for (int j = 0; j < count; j++) {
            CityPlot p = center.offset(i - count / 2, j - count / 2);
            int x = x0 + i * cell, y = y0 + j * cell;
            boolean selected = choice.contains(p), owned = area.contains(p);
            boolean taken = blocked.contains(p) && !owned;
            if (selected || owned || taken) {
                int color = selected ? release || bad || taken ? TAKEN : ACCENT : owned ? OWN : TAKEN;
                g.fill(x, y, x + cell, y + cell, (color & 0xffffff) | (selected ? 0x59000000 : 0x46000000));
                if (preview && after.contains(p)) drawBoundary(g, p, after, x, y, cell, ACCENT);
                else drawBoundary(g, p, selected ? choice : owned ? area : blocked, x, y, cell, color);
                if (cell >= 8 && taken) {
                    for (int k = 2; k < cell - 2; k++) {
                        for (int q = 2 + k % 8; q < cell - 2; q += 8)
                            g.fill(x + k, y + q, x + k + 1, y + q + 1, 0x88ffb598);
                    }
                }
            } else if (available.contains(p)) drawFrontier(g, x, y, cell);
            if (p.equals(office)) {
                int cx = x + cell / 2, cy = y + cell / 2;
                if (cell >= 13) {
                    rounded(g, cx - 6, cy - 6, 12, 12, 5, 0xf0181714);
                    g.fill(cx - 2, cy - 4, cx - 1, cy + 4, TEXT);
                    g.fill(cx - 1, cy - 4, cx + 4, cy, ACCENT);
                    g.fill(cx - 3, cy + 3, cx + 1, cy + 4, TEXT);
                } else g.fill(cx - 1, cy - 1, cx + 2, cy + 2, TEXT);
            }
            if (p.equals(over)) {
                g.fill(x, y, x + cell, y + cell, 0x42ffffff);
                g.renderOutline(x, y, cell, cell, TEXT);
            }
        }
        if (!surveyed) {
            String notice = CityPublicDirectory.failed() ? "Карта недоступна"
                    : terrain == null ? "Загрузка карты…" : "Нет данных о рельефе";
            int w = font.width(notice) + 12, mid = x0 + size / 2;
            rounded(g, mid - w / 2, y0 + 5, w, 16, 4, 0xe3191815);
            g.drawCenteredString(font, notice, mid, y0 + 9, TEXT);
        }
        String label = over == null ? "X " + view.center().getX() + "   Z " + view.center().getZ() : rangeLabel(over);
        if (font.width(label) > layout.mapWidth() - 8 && over != null) {
            label = "X " + over.centerX() + "   Z " + over.centerZ();
        }
        if (over != null && canEditPlots()) {
            if (blocked.contains(over)) label = "Земля занята или за границей мира";
            else if (available.contains(over)) label = "Можно присоединить  ·  " + over.centerX() + ", " + over.centerZ();
            else if (release && over.equals(office)) label = "Участок конторы нельзя освободить";
            else if (!area.contains(over) && !active.contains(over) && !release && active.size() >= view.prices().size())
                label = "Достигнут лимит участков";
        }
        g.drawCenteredString(font, label, left + layout.mapWidth() / 2, bottom - 33, over == null ? MUTED : TEXT);
        drawKey(g, left + 25, bottom - 17, OWN, isMode("MOVE") && hasQuote() ? "План" : "Свои");
        drawKey(g, left + 108, bottom - 17, release ? TAKEN : ACCENT,
                isMode("DESK") || isMode("LIST") || view.panel() != null ? "Контора" : release ? "Снятие" : "Выбор");
        drawKey(g, left + 191, bottom - 17, TAKEN, "Занято");
    }

    private static void drawFrontier(GuiGraphics g, int x, int y, int cell) {
        for (int i = 2; i < cell - 2; i += 6) {
            int end = Math.min(i + 3, cell - 2);
            int light = 0xbaffefc5;
            g.fill(x + i, y + 2, x + end, y + 3, light);
            g.fill(x + i, y + cell - 3, x + end, y + cell - 2, light);
            g.fill(x + 2, y + i, x + 3, y + end, light);
            g.fill(x + cell - 3, y + i, x + cell - 2, y + end, light);
        }
    }

    private void drawBoundary(GuiGraphics g, CityPlot p, Set<CityPlot> plots, int x, int y, int cell, int color) {
        int stroke = cell >= 12 ? 2 : 1;
        if (!plots.contains(p.offset(-1, 0))) g.fill(x, y, x + stroke, y + cell, color);
        if (!plots.contains(p.offset(1, 0))) g.fill(x + cell - stroke, y, x + cell, y + cell, color);
        if (!plots.contains(p.offset(0, -1))) g.fill(x, y, x + cell, y + stroke, color);
        if (!plots.contains(p.offset(0, 1))) g.fill(x, y + cell - stroke, x + cell, y + cell, color);
    }

    private String dimensionName() {
        return switch (view.dimension().toString()) {
            case "minecraft:overworld" -> "Верхний мир";
            case "minecraft:the_nether" -> "Нижний мир";
            case "minecraft:the_end" -> "Край";
            default -> view.dimension().getPath().replace('_', ' ');
        };
    }

    private void drawKey(GuiGraphics g, int x, int y, int color, String label) {
        g.fill(x, y, x + 8, y + 8, color);
        if (color == TAKEN) {
            for (int i = 1; i < 7; i++) g.fill(x + i, y + i, x + i + 1, y + i + 1, WARN);
        }
        drawText(g, label, x + 12, y, layout.sideWidth() / 3 - 13, TEXT);
    }

    private static String rangeLabel(CityPlot plot) {
        return "X " + plot.minX() + "…" + plot.maxX() + "   Z " + plot.minZ() + "…" + plot.maxZ();
    }

    private void drawField(GuiGraphics g, int x, int w) {
        int y = layout.bodyTop() + 23;
        boolean focused = getFocused() instanceof EditBox box && box.getX() == x + 7;
        rounded(g, x, y, w, 23, 4, focused ? ACCENT : EDGE);
        rounded(g, x + 1, y + 1, w - 2, 21, 3, INSET);
    }

    private void drawRow(GuiGraphics g, int y, String label, String value, int color) {
        int x = layout.sideX() + 12, w = layout.sideWidth() - 24;
        drawText(g, label, x, y, w - font.width(value) - 6, MUTED);
        g.drawString(font, value, x + w - font.width(value), y, color, false);
    }

    private void drawMoveDetails(GuiGraphics g) {
        int x = layout.sideX(), y = layout.bodyTop(), w = layout.sideWidth();
        rounded(g, x, y, w, 54, 6, RAISED);
        if (hasQuote()) {
            Icon.CHECK.draw(g, x + 10, y + 6, true, 0);
            drawText(g, "Участок для нового пилона", x + 32, y + 10, w - 44, TEXT);
            drawText(g, rangeLabel(office), x + 12, y + 31, w - 24, ACCENT);
        } else {
            int half = (w - 32) / 2;
            drawText(g, "Координата X", x + 13, y + 9, half, TEXT);
            drawText(g, "Координата Z", x + 21 + half, y + 9, half, TEXT);
            drawField(g, x + 12, half);
            drawField(g, x + 20 + half, half);
        }
        y += 62;
        rounded(g, x, y, w, 86, 6, INSET);
        Icon.CITY.draw(g, x + 10, y + 6, true, 0);
        drawText(g, hasQuote() ? "Новая территория" : "Текущая территория", x + 32, y + 10, w - 44, TEXT);
        drawRow(g, y + 30, "Участки города", Integer.toString(area.size()), ACCENT);
        drawRow(g, y + 47, "Общая площадь", area.size() * 2500L + " м²", TEXT);
        drawRow(g, y + 64, "Владения", "Останутся на месте", GREEN);
        String note = hasQuote()
                ? "Заберите пилон и поставьте его на участке с флажком. Установка в старом городе отменит перенос."
                : "Введите X и Z в блоках в этом мире. На предпросмотре сервер проверит все участки города.";
        drawMapGuide(g, hasQuote() ? "Установка пилона" : "Выбор нового места", note,
                "До установки старая земля защищена. Новая земля не резервируется.");
    }

    private void drawProtection(GuiGraphics g, int x, int y, boolean removing) {
        (removing ? Icon.NOTIFICATIONS : Icon.ACCESS).draw(g, x, y, true, 0);
        drawText(g, removing ? "Снятие защиты" : "Приват города", x + 19, y + 4, 88, removing ? WARN : GREEN);
    }

    private void drawLandDetails(GuiGraphics g) {
        int x = layout.sideX(), y = layout.bodyTop(), w = layout.sideWidth();
        int n = isMode("FOUND") ? 1 : selection.size();
        rounded(g, x, y, w, 54, 6, RAISED);
        if (isMode("FOUND") && !hasQuote()) {
            drawText(g, "Название владения", x + 13, y + 9, w - 26, TEXT);
            drawField(g, x + 12, w - 24);
        } else {
            Icon.HOME.draw(g, x + 10, y + 6, true, 0);
            drawText(g, holding == null ? name.strip() : holding.name(), x + 32, y + 10, w - 115, TEXT);
            drawText(g, "Ур. " + (holding == null ? 1 : holding.level()), x + w - 49, y + 10, 40, ACCENT);
            int after = area.size() + (release ? -n : n);
            int capacity = holding == null ? 1 : holding.capacity();
            drawText(g, "Участки   " + area.size() + (n > 0 ? " → " + after : "") + " / " + capacity,
                    x + 12, y + 32, 153, MUTED);
            drawMeter(g, x + 170, y + 34, w - 182, after, capacity);
        }
        y += 62;
        if (isMode("DESK")) {
            drawDesk(g, x, y, w);
            return;
        }
        long cost = hasQuote() ? view.cost() : release ? 0 : view.prices().stream().limit(n).mapToLong(Long::longValue).sum();
        rounded(g, x, y, w, 86, 6, INSET);
        Icon.RECEIPT.draw(g, x + 10, y + 6, true, 0);
        drawText(g, hasQuote() ? "Подтверждение" : "Расчёт стоимости", x + 32, y + 10, w - 154, TEXT);
        if (holding != null) drawProtection(g, x + w - 118, y + 6, release && hasQuote());
        drawRow(g, y + 30, "Выбрано участков", n + "   ·   " + n * 2500L + " м²", TEXT);
        drawRow(g, y + 47, release ? "Возврат в казну" : "К оплате", money(cost), release ? WARN : ACCENT);
        boolean localBudget = view.desk() != null && !view.desk().admin();
        long balance = localBudget ? view.government().remaining() : view.balance();
        drawRow(g, y + 64, localBudget ? "Остаток лимита" : "Остаток в казне",
                money(balance - cost), cost > balance ? WARN : GREEN);

        String title = isMode("CLOSE") ? "Закрытие владения" : hasQuote() ? "Проверьте границы" : isMode("FOUND") ? "Первый участок"
                : release ? "Освобождение земли" : view.prices().size() > n
                ? "Следующий участок   " + money(view.prices().get(n))
                : n > 0 ? "Выбраны все доступные участки" : "Лимит участков";
        String note = hasQuote() && release ? "Постройки останутся на месте. После снятия привата другие игроки смогут изменять их."
                : hasQuote() ? "Проверьте выделенные участки на карте. Нажмите «Отмена», чтобы изменить выбор."
                : isMode("FOUND") && view.desk() != null ? "Флажок отмечает стол конторы. После покупки этот участок станет центром владения."
                : isMode("FOUND") ? "Флажок отмечает ваше положение. Здесь появится центр владения размером 50 × 50 блоков."
                : release ? "Выберите один крайний участок. Центр владения и связи между участками нужно сохранить."
                : view.prices().isEmpty() ? view.hint() : "Выделите соседние участки ЛКМ или рамкой. Ctrl+Z отменяет последнее действие.";
        drawMapGuide(g, title, note, view.prices().isEmpty() || release ? "" : view.hint());
    }

    private void drawMapGuide(GuiGraphics g, String title, String note, String extra) {
        int x = layout.sideX(), y = layout.bodyTop() + 156, w = layout.sideWidth(), h = layout.bodyBottom() - y;
        rounded(g, x, y, w, h, 6, RAISED);
        Icon.PROJECTS.draw(g, x + 10, y + 5, true, 0);
        drawText(g, title, x + 32, y + 9, w - 44, ACCENT);
        drawWrapped(g, note, x + 12, y + 26, w - 24, 3, TEXT);
        boolean showExtra = h >= 84 && !extra.isBlank();
        if (showExtra) drawWrapped(g, extra, x + 12, y + 58, w - 24, 2, MUTED);
        if (h >= (showExtra ? 102 : 80)) {
            drawText(g, "Колесо — масштаб   ·   ПКМ — сдвиг", x + 12, y + h - 18, w - 24, MUTED);
        }
        if (h >= (showExtra ? 118 : 96)) {
            drawText(g, "СКМ — вернуть обзор", x + 12, y + h - 33, w - 24, MUTED);
        }
    }

    private void drawPriceTooltip(GuiGraphics g, int mouseX, int mouseY, int mx, int my) {
        if (roster || view.panel() != null || mx < layout.sideX() || mx > layout.right() || isMode("MOVE") || isMode("FOUND") || isMode("LIST")) return;
        int y = my - layout.bodyTop();
        if (y >= 0 && y < 54 && !view.hint().isBlank()) {
            g.renderTooltip(font, Component.literal(view.hint()), mouseX, mouseY);
        } else if (y >= 105 && y < 122 && !release && !selection.isEmpty()) {
            var lines = new java.util.ArrayList<Component>();
            int n = Math.min(view.prices().size(), selection.size());
            for (int i = 0; i < n;) {
                if (lines.size() >= 8) {
                    lines.add(Component.literal("Ещё участков   " + (n - i)));
                    break;
                }
                long price = view.prices().get(i);
                int first = i++;
                while (i < n && view.prices().get(i) == price) i++;
                lines.add(Component.literal((i - first) + " × " + money(price) + "  =  " + money((i - first) * price)));
            }
            if (!lines.isEmpty()) g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    private void drawDesk(GuiGraphics g, int x, int y, int w) {
        var desk = view.desk();
        rounded(g, x, y, w, 86, 6, INSET);
        Icon.REPRESENTATIVE.draw(g, x + 10, y + 6, true, 0);
        drawText(g, "Управление", x + 32, y + 10, w - 158, TEXT);
        drawProtection(g, x + w - 118, y + 6, false);
        drawRow(g, y + 30, "Управляющий", desk.steward().equals(NONE) ? "Не назначен" :
                WorldMapChrome.fit(font, Component.literal(desk.stewardName()), w - 125), ACCENT);
        var gov = view.government();
        drawRow(g, y + 47, "Губернатор", gov.governor().equals(NONE) ? "Не назначен" :
                WorldMapChrome.fit(font, Component.literal(gov.name()), w - 125), ACCENT);
        drawRow(g, y + 64, "Контора", desk.pos().toShortString(), TEXT);
        drawMapGuide(g, "Развитие владения", view.hint(),
                "Флажок отмечает участок конторы. Стол можно переставить в пределах этой клетки.");
    }

    private void drawRoster(GuiGraphics g) {
        var desk = view.staff();
        var people = desk.residents();
        int x = layout.sideX(), y = layout.bodyTop(), w = layout.sideWidth(), rows = layout.deskRows();
        Icon.FRIENDS.draw(g, x + 6, y + 6, true, 0);
        drawText(g, "Жители города  ·  " + people.size(), x + 28, y + 10, 161, TEXT);
        if (people.size() > rows)
            drawText(g, (rosterStart / rows + 1) + " / " + ((people.size() + rows - 1) / rows), x + 193, y + 10, 58, MUTED);
        for (int i = 0; i < rows && rosterStart + i < people.size(); i++) {
            var p = people.get(rosterStart + i);
            boolean chosen = p.id().equals(selectedResident), steward = p.id().equals(desk.steward());
            int row = y + 33 + i * 34;
            rounded(g, x, row, w, 30, 5, chosen ? RAISED : INSET);
            if (chosen) g.fill(x + 1, row + 5, x + 3, row + 25, ACCENT);
            (steward ? Icon.REPRESENTATIVE : p.admin() ? Icon.OWNERSHIP : Icon.PROFILE)
                    .draw(g, x + 9, row + 7, chosen || steward, 0);
            drawText(g, p.name(), x + 32, row + 5, 181, chosen ? ACCENT : TEXT);
            String role = p.id().equals(view.government().governor()) ? "Губернатор"
                    : steward ? "Управляющий" : p.builder() ? "Строитель владения" :
                    p.admin() ? "Администрация города" : p.cityBuilder() ? "Строительство от города" : "Житель";
            drawText(g, role, x + 32, row + 17, 181, steward || p.builder() ? GREEN : MUTED);
        }
        int bottom = layout.bodyBottom();
        rounded(g, x, bottom - 36, w, 36, 5, RAISED);
        Icon.HOME.draw(g, x + 10, bottom - 26, true, 0);
        drawText(g, holding.name(), x + 33, bottom - 29, w - 43, TEXT);
        drawText(g, "Местные права действуют только здесь", x + 33, bottom - 16, w - 43, MUTED);
    }

    private String deskStatus() {
        if (!roster) return view.government().pending() ? "Ваша заявка на строительство ожидает решения."
                : view.government().canRequest() ? "Чтобы строить здесь, отправьте заявку через кнопку «Запросить доступ»."
                : view.desk().admin() ? "В управлении можно рассмотреть заявки, проверить полномочия губернатора и бюджет."
                : view.government().governor().equals(minecraft.player.getUUID()) ? "Вы губернатор. В управлении указаны срок и полномочия."
                : !view.desk().residents().isEmpty() ? "Вы управляете владением. Откройте доступ жителей, чтобы назначить строителей."
                : view.desk().canBuild() ? "Здесь можно строить и пользоваться блоками."
                : view.desk().steward().equals(NONE) ? "Здесь можно пользоваться блоками. За правом строительства обратитесь к мэру."
                : "Здесь можно пользоваться блоками. За правом строительства обратитесь к управляющему.";
        var person = view.staff().residents().stream().filter(p -> p.id().equals(selectedResident)).findFirst().orElseThrow();
        String who = WorldMapChrome.fit(font, Component.literal(person.name()), 140);
        return switch (pendingRole) {
            case "STEWARD" -> "Назначить " + who + " управляющим? " + (view.staff().steward().equals(NONE)
                    ? "Он сможет строить и выдавать разрешения жителям."
                    : "Прежний управляющий потеряет местные полномочия.");
            case "DISMISS" -> "Снять " + who + " с должности управляющего? Права от города сохранятся.";
            case "BUILD" -> "Разрешить " + who + " ставить и ломать блоки в этом владении?";
            case "REVOKE" -> "Отозвать у " + who + " разрешение на строительство в этом владении?";
            default -> person.admin() || person.cityBuilder() && !person.builder()
                    ? "Права на строительство выданы городом. Изменить городскую роль можно в пилоне."
                    : person.id().equals(view.staff().steward()) ? "Управляющий строит и выдаёт разрешения. Доступа к казне эта должность не даёт."
                    : "Выберите жителя и действие. Перед изменением прав потребуется подтверждение.";
        };
    }

    private void drawStatus(GuiGraphics g) {
        boolean purchase = isMode("FOUND") || !selection.isEmpty();
        boolean protection = !isMode("LIST") && !isMode("MOVE") && !release && error.isBlank();
        String text = view.panel() != null || isMode("LIST") ? profileStatus()
                : isMode("DESK") ? deskStatus()
                : isMode("MOVE") ? "После установки старый приват исчезнет. Постройки останутся на прежнем месте."
                : isMode("CLOSE") ? "После закрытия последний участок потеряет защиту города. Деньги не вернутся."
                : release ? "После освобождения участка городской приват будет снят. Деньги не вернутся."
                : purchase ? "Городской приват включится сразу после покупки. Доступ определяется правилами города."
                : view.desk() == null ? "Владение защищено. Для местных разрешений поставьте контору на участке с флажком и нажмите ПКМ."
                : "Владение защищено. Строительство и взаимодействие с блоками разрешены по правилам города.";
        if (government != null) text = government.hint();
        if (!error.isBlank()) text = error;
        if (waiting > 0) text = "Ожидаем ответ сервера…";
        int x = layout.left(), y = layout.statusY(), w = layout.right() - x;
        int color = waiting > 0 || isMode("LIST") && error.isBlank() ? MUTED
                : protection ? purchase ? ACCENT : GREEN
                : purchaseSucceeded && error.equals(view.message()) ? GREEN : WARN;
        if ((isMode("DESK") || view.panel() != null) && waiting == 0) color = !pendingRole.isEmpty() ? ACCENT :
                error.isBlank() ? TEXT : view.staff().success() && error.equals(view.message()) ? GREEN : WARN;
        rounded(g, x, y, w, 26, 5, INSET);
        Icon icon = waiting > 0 ? Icon.REFRESH : protection ? Icon.ACCESS : color == GREEN ? Icon.CHECK : Icon.NOTIFICATIONS;
        icon.draw(g, x + 8, y + 5, true, 0);
        drawWrapped(g, text, x + 32, y + (font.width(text) > w - 43 ? 3 : 9), w - 43, 2, color);
    }
}
