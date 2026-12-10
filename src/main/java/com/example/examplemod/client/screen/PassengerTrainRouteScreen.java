package com.example.examplemod.client.screen;

import com.example.examplemod.client.map.AtlasPlaceIcon;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.screen.WorldMapChrome.*;

/** Edits the ordered platforms collected with the train's tablet. Only the server applies the route. */
public final class PassengerTrainRouteScreen extends Screen {
    public record Stop(UUID id, String name) {}
    public record Submission(UUID nonce, String name, int seconds, List<UUID> stops, boolean start, boolean remove) {
        public Submission { stops = List.copyOf(stops); }
    }

    private enum Confirm { NONE, DISCARD, REMOVE }
    private static final int MAX_STOPS = 6;
    private final UUID session;
    private final String trainName, originalName, originalDwell;
    private final List<Stop> originalStops, stops, platforms;
    private final List<Button> choices = new ArrayList<>();
    private List<Stop> matches = List.of();
    private final boolean active;
    private final Consumer<Submission> sender;
    private String name, dwell;
    private Component status;
    private Submission pending;
    private long sentAt;
    private int firstRow;
    private int firstChoice;
    private String search = "";
    private boolean picking, joining;
    private List<Stop> joinLines=List.of();
    private java.util.function.BiConsumer<UUID,UUID> joinSender;
    private int joinPage;

    public static void options(UUID session,List<Stop> lines,java.util.function.BiConsumer<UUID,UUID> sender) {
        if (Minecraft.getInstance().screen instanceof PassengerTrainRouteScreen screen && screen.session.equals(session)) {
            screen.joinLines=List.copyOf(lines);
            screen.joinSender=sender;
            screen.rebuildWidgets();
        }
    }

    private void buildJoinPicker() {
        int count=Math.max(1,(footer()-y()-58)/21);
        int start=joinPage*count;
        if(start>=joinLines.size()){joinPage=0;start=0;}
        for(int i=start;i<Math.min(start+count,joinLines.size());i++) {
            var line=joinLines.get(i);
            button(x(),y()+51+(i-start)*21,inner(),19,Component.literal(line.name()),()->{
                pending=new Submission(UUID.randomUUID(),name,seconds(),List.of(),true,false);
                sentAt=Util.getMillis();
                joining=false;
                rebuildWidgets();
                joinSender.accept(pending.nonce(),line.id());
            },false);
        }
        button(x(),footer(),24,19,Component.literal("‹"),()->{joinPage--;rebuildWidgets();},false).active=joinPage>0;
        button(x()+26,footer(),24,19,Component.literal("›"),()->{joinPage++;rebuildWidgets();},false).active=start+count<joinLines.size();
        button(x()+54,footer(),inner()-54,19,Component.translatable("gui.back"),this::onClose,false);
    }
    private Confirm confirm = Confirm.NONE;
    private Button saveButton, startButton;
    private Button previousPage, nextPage;

    private PassengerTrainRouteScreen(UUID session, String trainName, String name, int dwell,
                                      List<Stop> stops, List<Stop> platforms, boolean active, Consumer<Submission> sender) {
        super(text("title"));
        this.session = session;
        this.trainName = trainName;
        this.name = originalName = name;
        this.dwell = originalDwell = Integer.toString(dwell);
        this.originalStops = List.copyOf(stops);
        this.stops = new ArrayList<>(stops);
        this.platforms = List.copyOf(platforms);
        this.active = active;
        this.sender = sender;
    }

    public static void open(UUID session, String trainName, String name, int dwell, List<Stop> stops,
                            List<Stop> platforms, boolean active, Consumer<Submission> sender) {
        Minecraft.getInstance().setScreen(new PassengerTrainRouteScreen(session, trainName, name, dwell, stops, platforms, active, sender));
    }

    public static void reply(UUID session, UUID nonce, String status) {
        var client = Minecraft.getInstance();
        if (!(client.screen instanceof PassengerTrainRouteScreen screen) || !screen.session.equals(session)
                || screen.pending == null || !screen.pending.nonce().equals(nonce)) return;
        var request = screen.pending;
        screen.pending = null;
        if ("ok".equals(status)) {
            Component message = request.remove() ? passenger("stopped") : request.start() ? passenger("started") : text("saved");
            if (client.player != null) client.player.displayClientMessage(message, true);
            client.setScreen(null);
            return;
        }
        screen.status = "stale".equals(status) ? text("stale") : passenger(status);
        screen.rebuildWidgets();
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("ccec.train_route." + key, args);
    }

    private static Component editor(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.passenger_editor." + key, args);
    }

    private static Component passenger(String key) {
        return Component.translatable("ccec.passenger." + key);
    }

    private int panelW() { return Math.min(416, width - 8); }
    private int panelH() { return Math.min(267, height - 8); }
    private int x() { return (width - panelW()) / 2 + 9; }
    private int y() { return (height - panelH()) / 2; }
    private int inner() { return panelW() - 18; }
    private int footer() { return y() + panelH() - 26; }
    private int rowHeight() { return panelH() >= 251 ? 18 : 15; }
    private int rows() { return Math.max(1, (footer() - 36 - (y() + 85)) / rowHeight()); }

    private Button button(int x, int y, int width, int height, Component label, Runnable action, boolean primary) {
        var button = AtlasFormStyle.button(x, y, width, height, label, action, false, primary);
        button.active = pending == null;
        button.setTooltip(Tooltip.create(label));
        return addRenderableWidget(button);
    }

    @Override protected void init() {
        saveButton = startButton = null;
        choices.clear();
        int x = x(), y = y(), w = inner();
        int half = (w - 4) / 2;
        if (confirm != Confirm.NONE) {
            button(x, footer(), half, 19, text("keep_editing"), () -> show(Confirm.NONE), false);
            boolean remove = confirm == Confirm.REMOVE;
            button(x + half + 4, footer(), w - half - 4, 19, text(remove ? "remove" : "discard"),
                    () -> { if (remove) submit(false, true); else minecraft.setScreen(null); }, true);
            return;
        }
        if (joining) { buildJoinPicker(); return; }
        if (picking) {
            buildPicker();
            return;
        }
        var close = button(x + w - 20, y + 6, 20, 17, Component.literal("×"), this::onClose, false);
        close.setTooltip(Tooltip.create(Component.translatable("gui.back")));
        if (!active && !joinLines.isEmpty()) {
            button(x + w - 124, y + 6, 100, 17, text("join"), () -> {
                joining=true; joinPage=0; rebuildWidgets();
            }, false);
        }
        if (active) {
            button(x + w - 124, y + 6, 100, 17, text("remove"), () -> show(Confirm.REMOVE), false);
        }
        int dwellW = Math.min(124, w / 3);
        var nameBox = AtlasFormStyle.field(font, x, y + 40, w - dwellW - 6, 19, editor("name"));
        nameBox.setMaxLength(64);
        nameBox.setValue(name);
        nameBox.setEditable(pending == null);
        nameBox.setResponder(value -> { name = value; refreshActions(); });
        addRenderableWidget(nameBox);
        var secondsBox = AtlasFormStyle.field(font, x + w - dwellW, y + 40, dwellW, 19, text("dwell"));
        secondsBox.setMaxLength(3);
        secondsBox.setFilter(value -> value.chars().allMatch(c -> c >= '0' && c <= '9'));
        secondsBox.setValue(dwell);
        secondsBox.setEditable(pending == null);
        secondsBox.setResponder(value -> { dwell = value; refreshActions(); });
        addRenderableWidget(secondsBox);

        int actionsW = Math.min(142, w / 2);
        var picker = button(x + w - actionsW, y + 65, actionsW, 16, editor("choose_station"), () -> {
            search = "";
            firstChoice = 0;
            picking = true;
            rebuildWidgets();
        }, false);
        picker.active = pending == null && stops.size() < MAX_STOPS;

        int visible = Math.min(rows(), stops.size());
        firstRow = Math.clamp(firstRow, 0, stops.size() - visible);
        for (int row = 0; row < visible; row++) {
            int index = firstRow + row;
            int rowY = y + 85 + row * rowHeight();
            arrow(x + w - 69, rowY, index, -1);
            arrow(x + w - 45, rowY, index, 1);
            var remove = button(x + w - 21, rowY, 21, rowHeight() - 1, Component.literal("×"), () -> {
                stops.remove(index);
                changedStops();
            }, false);
            remove.setTooltip(Tooltip.create(text("remove_stop", stops.get(index).name())));
        }
        if (visible < stops.size()) {
            var previous = button(x, y + 65, 20, 16, Component.literal("‹"), () -> scroll(-1), false);
            previous.setTooltip(Tooltip.create(editor("previous")));
            var next = button(x + 22, y + 65, 20, 16, Component.literal("›"), () -> scroll(1), false);
            next.setTooltip(Tooltip.create(editor("next")));
            previous.active = pending == null && firstRow > 0;
            next.active = pending == null && firstRow + visible < stops.size();
        }
        saveButton = button(x, footer(), half, 19, text("continue"), () -> submit(false, false), false);
        saveButton.setTooltip(Tooltip.create(text("continue_hint")));
        startButton = button(x + half + 4, footer(), w - half - 4, 19, text(active ? "apply" : "launch"), () -> submit(true, false), true);
        refreshActions();
    }

    private void buildPicker() {
        int x = x(), y = y(), w = inner();
        var find = AtlasFormStyle.field(font, x, y + 39, w, 19, text("platform_search"));
        find.setMaxLength(96);
        find.setValue(search);
        find.setResponder(value -> {
            search = value;
            firstChoice = 0;
            refreshChoices();
        });
        addRenderableWidget(find);
        setInitialFocus(find);
        int count = Math.max(1, (footer() - (y + 64) - 7) / 20);
        for (int i = 0; i < count; i++) {
            int row = i;
            choices.add(button(x, y + 64 + i * 20, w, 18, Component.empty(), () -> {
                stops.add(matches.get(firstChoice + row));
                status = null;
                if (stops.size() == MAX_STOPS) closePicker();
                else refreshChoices();
            }, false));
        }
        previousPage = button(x, footer(), 23, 19, Component.literal("‹"), () -> pageChoices(-choices.size()), false);
        nextPage = button(x + 26, footer(), 23, 19, Component.literal("›"), () -> pageChoices(choices.size()), false);
        previousPage.setTooltip(Tooltip.create(editor("previous")));
        nextPage.setTooltip(Tooltip.create(editor("next")));
        button(x + 55, footer(), w - 55, 19, editor("done_stops"), this::closePicker, true);
        refreshChoices();
    }

    private void refreshChoices() {
        String query = search.strip().toLowerCase(Locale.ROOT);
        matches = platforms.stream()
                .filter(p -> stops.stream().noneMatch(stop -> stop.id().equals(p.id())))
                .filter(p -> p.name().toLowerCase(Locale.ROOT).contains(query))
                .toList();
        pageChoices(0);
    }

    private void pageChoices(int delta) {
        int last = Math.max(0, matches.size() - choices.size());
        firstChoice = Math.clamp(firstChoice + delta, 0, last);
        previousPage.active = firstChoice > 0;
        nextPage.active = firstChoice < last;
        for (int row = 0; row < choices.size(); row++) {
            var control = choices.get(row);
            int index = firstChoice + row;
            control.visible = control.active = index < matches.size();
            if (control.visible) {
                var name = Component.literal(matches.get(index).name());
                control.setMessage(name);
                control.setTooltip(Tooltip.create(name));
            }
        }
    }

    private void closePicker() {
        picking = false;
        firstRow = Math.max(0, stops.size() - rows());
        rebuildWidgets();
    }

    private void arrow(int x, int y, int index, int delta) {
        int to = index + delta;
        var control = button(x, y, 21, rowHeight() - 1, Component.literal(delta < 0 ? "↑" : "↓"), () -> {
            Collections.swap(stops, index, to);
            if (to < firstRow) firstRow = to;
            if (to >= firstRow + rows()) firstRow = to - rows() + 1;
            changedStops();
        }, false);
        control.setTooltip(Tooltip.create(text(delta < 0 ? "up" : "down", stops.get(index).name())));
        control.active = pending == null && to >= 0 && to < stops.size();
    }

    private void changedStops() {
        status = null;
        rebuildWidgets();
    }

    private void scroll(int delta) {
        firstRow = Math.clamp(firstRow + delta, 0, Math.max(0, stops.size() - rows()));
        rebuildWidgets();
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        if (picking && dy != 0 && mouseX >= x() && mouseX < x() + inner() && mouseY >= y() + 64 && mouseY < footer()) {
            pageChoices(dy < 0 ? 1 : -1);
            return true;
        }
        if (confirm == Confirm.NONE && pending == null && dy != 0 && stops.size() > rows()
                && mouseX >= x() && mouseX < x() + inner() && mouseY >= y() + 65 && mouseY < footer() - 36) {
            scroll(dy < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, dx, dy);
    }

    private int seconds() { return dwell.isEmpty() ? 0 : Integer.parseInt(dwell); }

    private void refreshActions() {
        if (saveButton == null || startButton == null) return;
        boolean valid = !name.isBlank() && seconds() >= 10 && seconds() <= 120;
        saveButton.active = pending == null && valid;
        startButton.active = saveButton.active && stops.size() >= 2;
    }

    private void submit(boolean start, boolean remove) {
        if (pending != null) return;
        pending = new Submission(UUID.randomUUID(), name.strip(), seconds(), stops.stream().map(Stop::id).toList(), start, remove);
        confirm = Confirm.NONE;
        sentAt = Util.getMillis();
        status = null;
        rebuildWidgets();
        sender.accept(pending);
    }

    @Override public void tick() {
        if (pending != null && Util.getMillis() - sentAt > 10000) {
            pending = null;
            status = text("timeout");
            rebuildWidgets();
        }
    }

    private void show(Confirm next) {
        confirm = next;
        rebuildWidgets();
    }

    @Override public void onClose() {
        if (pending != null) return;
        if (joining) { joining=false; rebuildWidgets(); return; }
        if (picking) { closePicker(); return; }
        if (confirm != Confirm.NONE) { show(Confirm.NONE); return; }
        if (!originalName.equals(name) || !originalDwell.equals(dwell) || !originalStops.equals(stops)) {
            show(Confirm.DISCARD);
        } else {
            super.onClose();
        }
    }

    private void line(GuiGraphics g, Component value, int x, int y, int width, int color) {
        g.drawString(font, fit(font, value, Math.max(1, width)), x, y, color, false);
    }

    private void paragraph(GuiGraphics g, Component value, int y, int maxLines, int color) {
        int row = 0;
        for (var part : font.split(value, inner())) {
            if (row++ >= maxLines) break;
            g.drawString(font, part, x(), y, color, false);
            y += font.lineHeight + 1;
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        int x = x(), y = y(), w = inner();
        g.fill(0, 0, width, height, 0xA0101517);
        panel(g, x - 9, y, panelW(), panelH());
        AtlasPlaceIcon.TRAIN.draw(g, x, y + 7, 16);
        line(g, title.copy().append(" · ").append(trainName), x + 20, y + 10,
                w - 20 - (picking || joining || confirm != Confirm.NONE ? 0 : active || !joinLines.isEmpty() ? 129 : 24), TEXT);
        if (confirm != Confirm.NONE) {
            paragraph(g, text(confirm == Confirm.REMOVE ? "remove_question" : "discard_question"), y + 44, 5, TEXT);
        } else if (joining) {
            paragraph(g,text("join_hint"),y+26,2,TEXT);
        } else if (picking) {
            line(g, text("platform_search"), x, y + 27, w * 2 / 3, MUTED);
            line(g, text("selected_count", stops.size()), x + w * 2 / 3, y + 27, w / 3, TEXT);
            if (matches.isEmpty()) paragraph(g, editor("no_matches"), y + 69, 2, MUTED);
        } else {
            int dwellW = Math.min(124, w / 3);
            line(g, editor("name"), x, y + 28, w - dwellW - 6, MUTED);
            line(g, text("dwell"), x + w - dwellW, y + 28, dwellW, MUTED);
            int labelInset = stops.size() > rows() ? 46 : 0;
            line(g, editor("ordered_stops", stops.size()), x + labelInset, y + 69, w - Math.min(142, w / 2) - labelInset - 4, TEXT);
            for (int i = firstRow; i < Math.min(stops.size(), firstRow + rows()); i++) {
                int rowY = y + 85 + (i - firstRow) * rowHeight();
                g.fill(x, rowY, x + w - 73, rowY + rowHeight() - 1, INSET);
                line(g, Component.literal(Integer.toString(i + 1)), x + 4, rowY + 3, 15, ACCENT);
                line(g, Component.literal(stops.get(i).name()), x + 20, rowY + 3, w - 96, TEXT);
            }
            if (stops.isEmpty()) paragraph(g, text("empty"), y + 89, 2, MUTED);
            var message = status;
            int color = WARNING;
            if (pending != null) { message = editor("loading"); color = MUTED; }
            else if (message == null && name.isBlank()) message = passenger("line_name");
            else if (message == null && (seconds() < 10 || seconds() > 120)) message = editor("seconds");
            else if (message == null) {
                message = stops.size() < 2 ? text("too_few") : editor("dock_at", stops.getFirst().name());
                color = MUTED;
            }
            paragraph(g, message, footer() - 33, 3, color);
        }
        super.render(g, mx, my, partialTick);
    }

    @Override public boolean isPauseScreen() { return false; }
}
