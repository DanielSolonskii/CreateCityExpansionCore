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
    private static final String[] TABS = {"tab.overview", "tab.land", "tab.access", "tab.objects", "tab.growth", "tab.finance", "tab.history"};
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
        super(Component.translatable("gui.createcityexpansioncore.land_office.title"));
        this.parent = parent;
        this.menu = menu;
        refreshLand(view);
    }

    private static String officeText(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.land_office." + key, args).getString();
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
            error = officeText("error.timeout");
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
                error = officeText("error.coordinates");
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
        officeButton(574, 24, 24, 24, officeText("action.close"), Icon.CLOSE, false, false, this::onClose);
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
        officeButton(12, y, 112, 24, hasQuote() ? officeText("action.cancel") : parent instanceof PolishedWorldMapScreen ? officeText("action.atlas")
                : isMode("MOVE") || view.desk() != null ? officeText("action.back") : menu != null ? officeText("action.overview") : officeText("action.list"),
                Icon.CHAT_BACK, false, false, () -> {
            if (hasQuote() || parent instanceof PolishedWorldMapScreen || isMode("MOVE") || isMode("FOUND") && view.desk() != null) onClose();
            else if (view.desk() != null) deskAction("DESK", NONE);
            else if (menu != null && holding != null) openProfile(holding.id());
            else requestLand(new LandActionPayload("OPEN", view.cityId(), NONE, "", 0, 0, List.of(), NONE));
        });
        String action = !hasQuote() ? officeText("action.preview") : isMode("MOVE") ? officeText("action.take_pylon")
                : isMode("CLOSE") ? officeText("action.close_estate") : release ? officeText("action.release") : officeText("action.confirm");
        Icon icon = !hasQuote() ? Icon.SEARCH : isMode("MOVE") ? Icon.TRANSFER : release ? Icon.DISSOLVE : Icon.CHECK;
        submit = officeButton(426, y, 182, 24, action, icon, true, release && hasQuote(), this::tryPreview);
        if (hasQuote()) {
            submit.active = confirmDelay == 0;
            return;
        }
        if (isMode("FOUND")) {
            field = officeField(x, w, officeText("estate_name"), name, false);
            field.setResponder(value -> name = value);
        } else if (isMode("MOVE")) {
            int half = (w - 8) / 2;
            field = officeField(x, half, officeText("field.x"), targetX, true);
            field.setResponder(value -> targetX = value);
            officeField(x + half + 8, half, officeText("field.z"), targetZ, true).setResponder(value -> targetZ = value);
        } else {
            undo = officeButton(130, y, 117, 24, officeText("action.undo"), Icon.REFRESH, false, false, this::revertSelection);
            // Only a physical desk can show this editor to a local governor.
            boolean admin = view.desk() == null || view.desk().admin();
            if (admin && area.size() == 1) {
                officeButton(253, y, 167, 24, officeText("action.close_estate"), Icon.DISSOLVE, false, false, this::requestClosure);
            } else if (admin && area.size() > 1) {
                officeButton(253, y, 167, 24, release ? officeText("action.expand") : officeText("action.release_plot"),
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
        String label = gov.pending() ? officeText("action.my_request") : gov.canRequest() ? officeText("action.request_access")
                : !gov.requests().isEmpty() ? officeText("action.requests", gov.requests().size()) : officeText("management");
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
            officeButton(12, y, 112, 24, officeText("action.exit"), Icon.CHAT_BACK, false, false, this::onClose);
            governmentButton(130, 164);
            if (!desk.residents().isEmpty() && view.government().staff()) {
                officeButton(300, y, 148, 24, officeText("action.resident_access"), Icon.FRIENDS,
                        !desk.admin(), false, () -> {
                            roster = true;
                            error = "";
                            rebuildWidgets();
                        });
            }
            if (view.government().expand()) officeButton(454, y, 154, 24, officeText("plots"), Icon.EDIT, true, false,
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
            officeButton(x + 252, top + 2, 24, 24, officeText("action.previous"), Icon.COLLAPSE, false, false,
                    () -> deskPage(-1)).active = !pending && rosterStart > 0;
            officeButton(x + 282, top + 2, 24, 24, officeText("action.next"), Icon.EXPAND, false, false,
                    () -> deskPage(1)).active = !pending && rosterStart + rows < people.size();
        }
        for (int i = 0; i < rows && rosterStart + i < people.size(); i++) {
            var row = people.get(rosterStart + i);
            boolean active = row.id().equals(selectedResident);
            officeButton(x + 219, top + 37 + i * 34, 82, 22, active ? officeText("action.selected") : officeText("action.select"),
                    active ? Icon.CHECK : Icon.CHEVRON, active, false, () -> chooseResident(row.id())).active = !pending;
        }
        officeButton(12, y, 112, 24, pending ? officeText("action.cancel") : view.panel() != null ? officeText("action.list") : officeText("action.map"),
                Icon.CHAT_BACK, false, false, this::onClose);
        if (pending) {
            boolean revoke = pendingRole.equals("REVOKE") || pendingRole.equals("DISMISS");
            submit = officeButton(406, y, 202, 24, officeText("action.confirm"), Icon.CHECK, true, revoke,
                    () -> deskAction(pendingRole, selectedResident));
            submit.active = confirmDelay == 0;
            return;
        }
        boolean steward = person.id().equals(desk.steward());
        if (desk.admin()) {
            officeButton(144, y, 230, 24, steward ? officeText("action.dismiss") : officeText("action.appoint"),
                    Icon.REPRESENTATIVE, false, steward, () -> changeResident(steward ? "DISMISS" : "STEWARD"))
                    .active = steward || !person.admin();
        }
        officeButton(382, y, 226, 24, person.builder() ? officeText("action.revoke") : officeText("action.allow"),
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
        String title = view.panel() != null ? holding.name() : isMode("DESK") ? officeText("title.desk") : isMode("MOVE") ? officeText("title.move") : isMode("CLOSE") ? officeText("title.close")
                : isMode("LIST") ? officeText("title.list") : isMode("FOUND") ? officeText("title.found")
                : release ? officeText("title.release") : officeText("title.expand");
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
        String role = view.owner() ? officeText("role.mayor") : !local ? officeText("role.admin")
                : view.government().governor().equals(minecraft.player.getUUID()) ? officeText("role.governor")
                : view.desk().steward().equals(minecraft.player.getUUID()) ? officeText("role.steward") : officeText("role.resident");
        drawText(g, view.cityName() + "  ·  " + role, 64, 39, 205, MUTED);
        drawSkyline(g);
        g.fill(418, 21, 419, 51, EDGE);
        if (local && view.government().expand()) {
            Icon.SAVINGS.draw(g, 430, 28, true, 0);
            drawText(g, officeText("spending_limit"), 452, 23, 114, MUTED);
            drawText(g, money(view.government().remaining()), 452, 39, 114, ACCENT);
            return;
        }
        if (local) {
            Icon.ACCESS.draw(g, 430, 28, true, 0);
            drawText(g, officeText("your_access"), 452, 23, 114, MUTED);
            drawText(g, view.desk().canBuild() ? officeText("access.build") : officeText("access.use"), 452, 39, 114, GREEN);
            return;
        }
        Icon.SAVINGS.draw(g, 430, 28, true, 0);
        drawText(g, officeText("treasury"), 452, 23, 114, MUTED);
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
        officeButton(12, y, 112, 24, officeText("action.back"), Icon.CHAT_BACK, false, false, this::onClose);
        if (intro) return;
        if (size > rows) {
            officeButton(552, top + 1, 24, 24, officeText("action.previous"), Icon.COLLAPSE, false, false,
                    () -> listPage(-1)).active = first > 0;
            officeButton(582, top + 1, 24, 24, officeText("action.next"), Icon.EXPAND, false, false,
                    () -> listPage(1)).active = first + rows < size;
        }
        for (int i = 0; i < rows && first + i < size; i++) {
            var h = view.holdings().get(first + i);
            officeButton(576, top + 48 + i * 60, 24, 24, officeText("action.open_named", h.name()), Icon.CHEVRON,
                    h.equals(holding), false, () -> openProfile(h.id()));
        }
        if (size < view.slots()) {
            officeButton(size == 0 ? 406 : 197, y, 202, 24, menu == null ? officeText("action.found") : officeText("action.how_to_found"),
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
            officeButton(407, y, 201, 24, menu == null ? officeText("action.manage_land") : officeText("action.open_estate"),
                    Icon.CHEVRON, true, false, () -> openProfile(holding.id()));
    }

    private String distanceLabel(LandViewPayload.Holding h) {
        if (!minecraft.level.dimension().location().equals(h.dimension())) return officeText("distance.other_world");
        double dx = h.office().getX() + .5 - minecraft.player.getX();
        double dz = h.office().getZ() + .5 - minecraft.player.getZ();
        long distance = Math.round(Math.hypot(dx, dz));
        return distance < 10000 ? officeText("distance.metres", distance) : officeText("distance.kilometres", Math.round(distance / 1000.0));
    }

    private void drawOfficeList(GuiGraphics g) {
        int y = layout.bodyTop(), x = layout.sideX(), w = layout.sideWidth(), size = view.holdings().size();
        if (holding == null || intro) {
            drawGuide(g);
            return;
        }
        Icon.OWNERSHIP.draw(g, x + 5, y + 5, true, 0);
        drawText(g, officeText("list.count", size, view.slots()), x + 28, y + 9, 118, TEXT);
        int plots = view.holdings().stream().mapToInt(LandViewPayload.Holding::size).sum();
        drawText(g, officeText("area", plots * 2500L), x + 151, y + 9, 95, MUTED);
        for (int i = 0; i < layout.holdingRows() && first + i < size; i++) {
            var h = view.holdings().get(first + i);
            int row = y + 32 + i * 60;
            boolean selected = h.equals(holding);
            rounded(g, x, row, w, 55, 6, selected ? RAISED : INSET);
            if (selected) g.fill(x + 1, row + 6, x + 3, row + 49, ACCENT);
            Icon.HOME.draw(g, x + 9, row + 4, selected, 0);
            drawText(g, h.name(), x + 30, row + 8, 177, selected ? ACCENT : TEXT);
            drawText(g, officeText("level", h.level()), x + 219, row + 8, 46, ACCENT);
            drawText(g, officeText("plots.count", h.size(), h.capacity()), x + 12, row + 24, 126, MUTED);
            drawText(g, officeText("area", h.size() * 2500L), x + 144, row + 24, 80, TEXT);
            drawText(g, distanceLabel(h), x + 225, row + 24, 48, MUTED);
            Icon.REPRESENTATIVE.draw(g, x + 10, row + 35, !h.steward().isBlank(), 0);
            drawText(g, h.steward().isBlank() ? officeText("list.city_managed") : h.steward(), x + 30, row + 39, 130, MUTED);
            drawText(g, h.canGrow() ? officeText("list.can_grow") : officeText("city_protection"), x + 165, row + 39, 108, h.canGrow() ? ACCENT : GREEN);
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
        g.drawCenteredString(font, intro ? officeText("intro.title") : officeText("intro.empty"), mid, y + 75, ACCENT);
        if (view.slots() == 0) return;
        int left = mid - 136;
        drawWrapped(g, intro ? officeText("intro.recipe")
                : officeText("intro.place"), left, y + 98, 272, 4, TEXT);
        drawWrapped(g, intro ? officeText("intro.preview")
                : officeText("intro.protection"), left, y + 148, 272, 4, MUTED);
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
            officeButton(layout.tabX(i), 66, layout.tabWidth(i), 24, officeText(TABS[i]), TAB_ICONS[i],
                    profileTab == i, false, () -> setPage(tab)).active = pendingRole.isEmpty() && !editingName;
        }
        if (roster) {
            initDesk();
            return;
        }
        officeButton(12, y, 112, 24, editingName ? officeText("action.cancel") : officeText("action.list"), Icon.CHAT_BACK, false, false, this::onClose);
        if (editingName) {
            var field = officeField(layout.sideX() + 12, layout.sideWidth() - 24, officeText("estate_name"), name, false);
            field.setResponder(value -> name = value);
            setInitialFocus(field);
            submit = officeButton(412, y, 196, 24, officeText("action.save"), Icon.SAVE, true, false,
                    () -> profileAction("RENAME", NONE, name.strip()));
            updateControls();
            return;
        }
        if (profileTab == 0) {
            governmentButton(130, 142);
            officeButton(278, y, 160, 24, officeText("action.rename"), Icon.EDIT, false, false, () -> {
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
                officeButton(552, layout.bodyTop(), 24, 24, officeText("action.previous"), Icon.COLLAPSE, false, false,
                        () -> changePage(-1)).active = detailStart > 0;
                officeButton(582, layout.bodyTop(), 24, 24, officeText("action.next"), Icon.EXPAND, false, false,
                        () -> changePage(1)).active = detailStart + rows < size;
            }
            officeButton(412, y, 196, 24, officeText("action.refresh"), Icon.REFRESH, true, false, () -> openProfile(view.estateId()));
        } else {
            officeButton(444, y, 164, 24, officeText("plots"), Icon.EDIT, true, false, () -> chooseEstate(view.estateId()));
        }
    }

    private void drawProfile(GuiGraphics g) {
        if (editingName) {
            int x = layout.sideX(), y = layout.bodyTop(), w = layout.sideWidth();
            rounded(g, x, y, w, layout.bodyHeight(), 6, INSET);
            drawText(g, officeText("rename.title"), x + 12, y + 9, w - 24, ACCENT);
            drawField(g, x + 12, w - 24);
            drawWrapped(g, officeText("rename.requirements"), x + 12, y + 61, w - 24, 3, TEXT);
            drawWrapped(g, officeText("rename.preserved"), x + 12, y + 105, w - 24, 3, MUTED);
            return;
        }
        new EstatePanelContent(g, font, layout, view, holding).render(profileTab, detailStart);
    }

    private String profileStatus() {
        if (intro) return officeText("help.multiple_cities");
        if (isMode("LIST")) {
            if (holding == null) return view.slots() == 0 ? officeText("help.level")
                    : officeText("help.first_estate");
            return (view.holdings().size() >= view.slots() ? officeText("help.limit") + " " : "")
                    + officeText("help.list");
        }
        if (editingName) return officeText("help.rename");
        if (roster) return deskStatus();
        return switch (profileTab) {
            case 3 -> officeText("help.objects");
            case 4 -> view.hint();
            case 5 -> officeText("help.finance");
            case 6 -> officeText("help.history");
            default -> officeText("help.office");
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
        drawText(g, officeText("map.scale"), left + 180, top + 8, 92, MUTED);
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
            String notice = CityPublicDirectory.failed() ? officeText("map.unavailable")
                    : terrain == null ? officeText("map.loading") : officeText("map.no_terrain");
            int w = font.width(notice) + 12, mid = x0 + size / 2;
            rounded(g, mid - w / 2, y0 + 5, w, 16, 4, 0xe3191815);
            g.drawCenteredString(font, notice, mid, y0 + 9, TEXT);
        }
        String label = over == null ? "X " + view.center().getX() + "   Z " + view.center().getZ() : rangeLabel(over);
        if (font.width(label) > layout.mapWidth() - 8 && over != null) {
            label = "X " + over.centerX() + "   Z " + over.centerZ();
        }
        if (over != null && canEditPlots()) {
            if (blocked.contains(over)) label = officeText("map.blocked");
            else if (available.contains(over)) label = officeText("map.available", over.centerX(), over.centerZ());
            else if (release && over.equals(office)) label = officeText("map.office_locked");
            else if (!area.contains(over) && !active.contains(over) && !release && active.size() >= view.prices().size())
                label = officeText("map.limit");
        }
        g.drawCenteredString(font, label, left + layout.mapWidth() / 2, bottom - 33, over == null ? MUTED : TEXT);
        drawKey(g, left + 25, bottom - 17, OWN, isMode("MOVE") && hasQuote() ? officeText("legend.plan") : officeText("legend.owned"));
        drawKey(g, left + 108, bottom - 17, release ? TAKEN : ACCENT,
                isMode("DESK") || isMode("LIST") || view.panel() != null ? officeText("office") : release ? officeText("legend.release") : officeText("legend.selected"));
        drawKey(g, left + 191, bottom - 17, TAKEN, officeText("legend.taken"));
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
            case "minecraft:overworld" -> officeText("dimension.overworld");
            case "minecraft:the_nether" -> officeText("dimension.nether");
            case "minecraft:the_end" -> officeText("dimension.end");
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
            drawText(g, officeText("move.destination"), x + 32, y + 10, w - 44, TEXT);
            drawText(g, rangeLabel(office), x + 12, y + 31, w - 24, ACCENT);
        } else {
            int half = (w - 32) / 2;
            drawText(g, officeText("move.x"), x + 13, y + 9, half, TEXT);
            drawText(g, officeText("move.z"), x + 21 + half, y + 9, half, TEXT);
            drawField(g, x + 12, half);
            drawField(g, x + 20 + half, half);
        }
        y += 62;
        rounded(g, x, y, w, 86, 6, INSET);
        Icon.CITY.draw(g, x + 10, y + 6, true, 0);
        drawText(g, hasQuote() ? officeText("move.new_area") : officeText("move.current_area"), x + 32, y + 10, w - 44, TEXT);
        drawRow(g, y + 30, officeText("move.city_plots"), Integer.toString(area.size()), ACCENT);
        drawRow(g, y + 47, officeText("move.total_area"), officeText("area", area.size() * 2500L), TEXT);
        drawRow(g, y + 64, officeText("estates"), officeText("move.unchanged"), GREEN);
        String note = hasQuote()
                ? officeText("move.place")
                : officeText("move.preview");
        drawMapGuide(g, hasQuote() ? officeText("move.install") : officeText("move.choose"), note,
                officeText("move.protection"));
    }

    private void drawProtection(GuiGraphics g, int x, int y, boolean removing) {
        (removing ? Icon.NOTIFICATIONS : Icon.ACCESS).draw(g, x, y, true, 0);
        drawText(g, removing ? officeText("protection.removing") : officeText("city_protection"), x + 19, y + 4, 88, removing ? WARN : GREEN);
    }

    private void drawLandDetails(GuiGraphics g) {
        int x = layout.sideX(), y = layout.bodyTop(), w = layout.sideWidth();
        int n = isMode("FOUND") ? 1 : selection.size();
        rounded(g, x, y, w, 54, 6, RAISED);
        if (isMode("FOUND") && !hasQuote()) {
            drawText(g, officeText("estate_name"), x + 13, y + 9, w - 26, TEXT);
            drawField(g, x + 12, w - 24);
        } else {
            Icon.HOME.draw(g, x + 10, y + 6, true, 0);
            drawText(g, holding == null ? name.strip() : holding.name(), x + 32, y + 10, w - 115, TEXT);
            drawText(g, officeText("level", holding == null ? 1 : holding.level()), x + w - 49, y + 10, 40, ACCENT);
            int after = area.size() + (release ? -n : n);
            int capacity = holding == null ? 1 : holding.capacity();
            drawText(g, officeText("plots.preview", area.size() + (n > 0 ? " → " + after : ""), capacity),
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
        drawText(g, hasQuote() ? officeText("quote.confirm") : officeText("quote.estimate"), x + 32, y + 10, w - 154, TEXT);
        if (holding != null) drawProtection(g, x + w - 118, y + 6, release && hasQuote());
        drawRow(g, y + 30, officeText("quote.selected"), n + "   ·   " + officeText("area", n * 2500L), TEXT);
        drawRow(g, y + 47, release ? officeText("quote.refund") : officeText("quote.total"), money(cost), release ? WARN : ACCENT);
        boolean localBudget = view.desk() != null && !view.desk().admin();
        long balance = localBudget ? view.government().remaining() : view.balance();
        drawRow(g, y + 64, localBudget ? officeText("quote.limit_left") : officeText("quote.treasury_left"),
                money(balance - cost), cost > balance ? WARN : GREEN);

        String title = isMode("CLOSE") ? officeText("title.close") : hasQuote() ? officeText("quote.boundaries") : isMode("FOUND") ? officeText("quote.first_plot")
                : release ? officeText("quote.release") : view.prices().size() > n
                ? officeText("quote.next", money(view.prices().get(n)))
                : n > 0 ? officeText("quote.all_selected") : officeText("quote.limit");
        String note = hasQuote() && release ? officeText("help.release_confirm")
                : hasQuote() ? officeText("help.confirm")
                : isMode("FOUND") && view.desk() != null ? officeText("help.found_desk")
                : isMode("FOUND") ? officeText("help.found")
                : release ? officeText("help.release")
                : view.prices().isEmpty() ? view.hint() : officeText("help.expand");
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
            drawText(g, officeText("map.controls"), x + 12, y + h - 18, w - 24, MUTED);
        }
        if (h >= (showExtra ? 118 : 96)) {
            drawText(g, officeText("map.reset"), x + 12, y + h - 33, w - 24, MUTED);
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
                    lines.add(Component.literal(officeText("quote.more", n - i)));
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
        drawText(g, officeText("management"), x + 32, y + 10, w - 158, TEXT);
        drawProtection(g, x + w - 118, y + 6, false);
        drawRow(g, y + 30, officeText("role.steward"), desk.steward().equals(NONE) ? officeText("unassigned") :
                WorldMapChrome.fit(font, Component.literal(desk.stewardName()), w - 125), ACCENT);
        var gov = view.government();
        drawRow(g, y + 47, officeText("role.governor"), gov.governor().equals(NONE) ? officeText("unassigned") :
                WorldMapChrome.fit(font, Component.literal(gov.name()), w - 125), ACCENT);
        drawRow(g, y + 64, officeText("office"), desk.pos().toShortString(), TEXT);
        drawMapGuide(g, officeText("desk.growth"), view.hint(),
                officeText("desk.flag"));
    }

    private void drawRoster(GuiGraphics g) {
        var desk = view.staff();
        var people = desk.residents();
        int x = layout.sideX(), y = layout.bodyTop(), w = layout.sideWidth(), rows = layout.deskRows();
        Icon.FRIENDS.draw(g, x + 6, y + 6, true, 0);
        drawText(g, officeText("residents.count", people.size()), x + 28, y + 10, 161, TEXT);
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
            String role = p.id().equals(view.government().governor()) ? officeText("role.governor")
                    : steward ? officeText("role.steward") : p.builder() ? officeText("role.builder") :
                    p.admin() ? officeText("role.city_admin") : p.cityBuilder() ? officeText("role.city_builder") : officeText("role.resident");
            drawText(g, role, x + 32, row + 17, 181, steward || p.builder() ? GREEN : MUTED);
        }
        int bottom = layout.bodyBottom();
        rounded(g, x, bottom - 36, w, 36, 5, RAISED);
        Icon.HOME.draw(g, x + 10, bottom - 26, true, 0);
        drawText(g, holding.name(), x + 33, bottom - 29, w - 43, TEXT);
        drawText(g, officeText("residents.scope"), x + 33, bottom - 16, w - 43, MUTED);
    }

    private String deskStatus() {
        if (!roster) return view.government().pending() ? officeText("access.pending")
                : view.government().canRequest() ? officeText("access.request")
                : view.desk().admin() ? officeText("access.admin")
                : view.government().governor().equals(minecraft.player.getUUID()) ? officeText("access.governor")
                : !view.desk().residents().isEmpty() ? officeText("access.steward")
                : view.desk().canBuild() ? officeText("access.builder")
                : view.desk().steward().equals(NONE) ? officeText("access.ask_mayor")
                : officeText("access.ask_steward");
        var person = view.staff().residents().stream().filter(p -> p.id().equals(selectedResident)).findFirst().orElseThrow();
        String who = WorldMapChrome.fit(font, Component.literal(person.name()), 140);
        return switch (pendingRole) {
            case "STEWARD" -> officeText("confirm.appoint", who, view.staff().steward().equals(NONE)
                    ? officeText("confirm.first_steward")
                    : officeText("confirm.replace_steward"));
            case "DISMISS" -> officeText("confirm.dismiss", who);
            case "BUILD" -> officeText("confirm.allow", who);
            case "REVOKE" -> officeText("confirm.revoke", who);
            default -> person.admin() || person.cityBuilder() && !person.builder()
                    ? officeText("access.city")
                    : person.id().equals(view.staff().steward()) ? officeText("access.steward_rights")
                    : officeText("access.choose");
        };
    }

    private void drawStatus(GuiGraphics g) {
        boolean purchase = isMode("FOUND") || !selection.isEmpty();
        boolean protection = !isMode("LIST") && !isMode("MOVE") && !release && error.isBlank();
        String text = view.panel() != null || isMode("LIST") ? profileStatus()
                : isMode("DESK") ? deskStatus()
                : isMode("MOVE") ? officeText("status.move")
                : isMode("CLOSE") ? officeText("status.close")
                : release ? officeText("status.release")
                : purchase ? officeText("status.purchase")
                : view.desk() == null ? officeText("status.office")
                : officeText("status.protected");
        if (government != null) text = government.hint();
        if (!error.isBlank()) text = error;
        if (waiting > 0) text = officeText("status.waiting");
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
