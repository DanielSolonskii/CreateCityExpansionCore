package com.example.examplemod.client.logistics;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.example.examplemod.client.logistics.LogisticsSkin.*;

final class CargoSetupScreen extends Screen {
    private record Step(String key, String kind, int icon) {}
    private static final List<Step> STEPS = List.of(
            new Step("points", "point", 4), new Step("warehouses", "warehouse", 5), new Step("pickup", "warehouse", 7), new Step("fleet", "fleet", 2));
    private final LogisticsCenterScreen parent;
    private final List<ActionButton> buttons = new ArrayList<>();
    private final Map<Step, ActionButton> tutorials = new HashMap<>();
    private final List<Integer> rowHeights = new ArrayList<>();
    private int left, panelWidth, scroll, contentHeight;
    private static final int TOP = 64;

    CargoSetupScreen(LogisticsCenterScreen parent) {
        super(tr("setup_route.title"));
        this.parent = parent;
    }

    @Override protected void init() {
        panelWidth = Math.min(520, width - 24);
        left = (width - panelWidth) / 2;
        buttons.clear();
        tutorials.clear();
        rowHeights.clear();
        contentHeight = 0;
        for (var step : STEPS) {
            var explanation = description(step);
            int rowHeight = Math.max(54, 36 + font.wordWrapHeight(explanation, panelWidth - 24));
            rowHeights.add(rowHeight);
            contentHeight += rowHeight + 8;
            boolean hasTutorial = step.key().equals("points") || step.key().equals("warehouses");
            int tutorialWidth = Math.min(92, panelWidth / 3);
            int actionWidth = panelWidth - 16 - (hasTutorial ? tutorialWidth + 4 : 0);
            buttons.add(addRenderableWidget(new ActionButton(left + 8, TOP, actionWidth, 23,
                    tr("setup_route." + step.key()), () -> parent.openSetupSection(step.kind()), step.icon())
                    .hint(explanation)));
            if (hasTutorial) tutorials.put(step, addRenderableWidget(CargoPonder.button(left + 12 + actionWidth,
                    TOP, tutorialWidth, 23, step.key().equals("warehouses"))));
        }
        addRenderableWidget(new ActionButton(left, height - 32, Math.min(120, panelWidth), 23,
                tr("back"), this::onClose).hint(tr("setup_route.back_hint")));
        position();
    }

    private static Component description(Step step) {
        return tr("setup_route." + step.key() + "_hint");
    }

    private int bottom() { return height - 42; }

    private void position() {
        scroll = Math.clamp(scroll, 0, Math.max(0, contentHeight - (bottom() - TOP)));
        int y = TOP - scroll;
        for (int i = 0; i < buttons.size(); i++) {
            var button = buttons.get(i);
            button.setY(y + 5);
            button.visible = button.getY() >= TOP && button.getY() + button.getHeight() <= bottom();
            button.active = button.visible;
            var tutorial = tutorials.get(STEPS.get(i));
            if (tutorial != null) {
                tutorial.setY(button.getY());
                tutorial.active = tutorial.visible = button.visible;
            }
            y += rowHeights.get(i) + 8;
        }
        if (getFocused() instanceof ActionButton focused && !focused.visible) setFocused(null);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        background(graphics, width, height);
        header(graphics, left, 10, panelWidth, title, tr("setup_route.subtitle"), 4);
        graphics.enableScissor(left, TOP, left + panelWidth, bottom());
        int y = TOP - scroll;
        for (int i = 0; i < STEPS.size(); i++) {
            int rowHeight = rowHeights.get(i);
            if (y < bottom() && y + rowHeight > TOP) {
                surface(graphics, left, y, panelWidth, rowHeight, PANEL);
                graphics.drawWordWrap(font, description(STEPS.get(i)), left + 12, y + 33, panelWidth - 24, MUTED);
            }
            y += rowHeight + 8;
        }
        graphics.disableScissor();
        if (contentHeight > bottom() - TOP) {
            int thumb = Math.max(10, (bottom() - TOP) * (bottom() - TOP) / contentHeight);
            int track = Math.max(0, bottom() - TOP - thumb);
            int thumbY = TOP + track * scroll / Math.max(1, contentHeight - (bottom() - TOP));
            graphics.fill(left + panelWidth + 4, thumbY, left + panelWidth + 6, thumbY + thumb, ACCENT);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (mouseY < TOP || mouseY >= bottom()) return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        scroll -= (int) (vertical * 26);
        position();
        return true;
    }

    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public boolean isPauseScreen() { return false; }
}
