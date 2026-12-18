package com.example.examplemod.presentation;

import com.example.examplemod.client.screen.CommunityPalette;

import com.example.examplemod.client.screen.AtlasFormStyle;
import com.example.examplemod.client.screen.SlideTextures;
import com.example.examplemod.presentation.CitySlides.Page;
import com.example.examplemod.presentation.CitySlides.Slide;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/** Edits a private draft. Only the save action sends a new sequence to the server. */
public final class PresentationScreen extends Screen {
    private static final int PANEL = CommunityPalette.SURFACE;
    private static final int INSET = CommunityPalette.INSET;
    private static final int EDGE = CommunityPalette.EDGE;
    private static final int TEXT = CommunityPalette.TEXT;
    private static final int MUTED = CommunityPalette.MUTED;
    private static final int GOLD = CommunityPalette.ACCENT;
    private static final int PAPER = 0xFFF4EBD8;
    private static final int BUTTON_HEIGHT = 18;

    private final boolean poster;
    private final List<String> original;
    private final int originalStart;
    private final BiConsumer<List<String>, Integer> save;
    private final List<Page> slides = new ArrayList<>();
    private List<Slide> results = CitySlides.ALL;
    private Page preview;
    private int selected;
    private int start;
    private int listOffset;
    private int stripOffset;
    private boolean draggingSlide;
    private boolean draggingList;
    private EditBox search;
    private Button saveButton;
    private Button clearButton;
    private Button addButton;
    private Button moveLeft;
    private Button moveRight;
    private Button removeButton;
    private Button startButton;
    private Button previousPage;
    private Button nextPage;

    private int left, top, right, bottom;
    private int listWidth, rowHeight, rows;
    private int contentBottom, stripY, tileSize, visibleTiles;

    public PresentationScreen(boolean poster, List<String> ids, int current, BiConsumer<List<String>, Integer> save) {
        super(text(poster ? "poster" : "editor"));
        this.poster = poster;
        this.save = save;
        this.original = List.copyOf(ids);
        this.originalStart = current;
        for (String id : ids) {
            Page slide = CitySlides.page(id);
            if (slide != null) slides.add(slide);
        }
        start = Math.clamp(current, 0, Math.max(0, slides.size() - 1));
        selected = slides.isEmpty() ? -1 : start;
        preview = slides.isEmpty() ? CitySlides.ALL.getFirst() : slides.get(start);
    }

    private static Component text(String key) {
        return Component.translatable("gui.createcityexpansioncore.presentation." + key);
    }

    @Override
    protected void init() {
        draggingSlide = false;
        draggingList = false;
        left = Math.max(8, (width - 636) / 2);
        right = width - left;
        top = Math.max(8, (height - 432) / 2);
        bottom = height - top;
        int span = right - left;
        listWidth = Math.min(256, span * 44 / 100);
        tileSize = Math.clamp((bottom - top) / 6, 26, 58);
        stripY = bottom - tileSize;
        visibleTiles = Math.max(1, (span - 44) / (tileSize + 4));
        contentBottom = poster ? bottom : stripY - 30;
        int available = contentBottom - listY();
        rows = Math.max(1, available / (height < 240 ? 20 : 26));
        rowHeight = Math.max(16, available / rows);

        String query = search == null ? "" : search.getValue();
        search = addRenderableWidget(AtlasFormStyle.field(font, left, contentY(), listWidth, BUTTON_HEIGHT, text("search")));
        search.setHint(text("search"));
        search.setMaxLength(64);
        search.setValue(query);
        search.setResponder(this::filter);
        button(right - 135, top, 60, CommonComponents.GUI_CANCEL, this::onClose);
        saveButton = addRenderableWidget(AtlasFormStyle.button(right - 71, top, 71, BUTTON_HEIGHT,
                text("save"), this::commit, false, true));

        if (!poster) {
            clearButton = button(right - 205, top, 66, text("clear"), () -> {
                slides.subList(1, slides.size()).clear();
                start = 0;
                select(0);
            });
            addButton = button(previewX(), contentBottom - BUTTON_HEIGHT, right - previewX(), text("add"), this::append);
            int y = stripY - 22;
            int removeWidth = Math.min(66, span / 5);
            int startWidth = Math.min(98, span / 3);
            int x = right - removeWidth;
            removeButton = button(x, y, removeWidth, text("remove"), this::removeSelected);
            x -= startWidth + 4;
            startButton = button(x, y, startWidth, text("first"), () -> {
                start = selected;
                updateControls();
            });
            moveLeft = button(x - 54, y, 23, Component.literal("←"), () -> moveSelected(selected - 1));
            moveRight = button(x - 27, y, 23, Component.literal("→"), () -> moveSelected(selected + 1));
            moveLeft.setTooltip(Tooltip.create(text("left")));
            moveRight.setTooltip(Tooltip.create(text("right")));
            int pageY = stripY + (tileSize - BUTTON_HEIGHT) / 2;
            previousPage = button(left, pageY, 20, Component.literal("‹"), () -> scrollStrip(-visibleTiles));
            nextPage = button(right - 20, pageY, 20, Component.literal("›"), () -> scrollStrip(visibleTiles));
            previousPage.setTooltip(Tooltip.create(Component.translatable("spectatorMenu.previous_page")));
            nextPage.setTooltip(Tooltip.create(Component.translatable("spectatorMenu.next_page")));
        }
        revealPreview();
        updateControls();
    }

    private Button button(int x, int y, int width, Component label, Runnable action) {
        return addRenderableWidget(AtlasFormStyle.button(x, y, width, BUTTON_HEIGHT, label, action, false, false));
    }

    private int contentY() { return top + 25; }
    private int listY() { return contentY() + 21; }
    private int previewX() { return left + listWidth + 7; }

    private void updateControls() {
        saveButton.active = poster ? preview != null : !slides.isEmpty();
        if (poster) return;
        boolean full = slides.size() >= PresentationDeck.MAX_SLIDES;
        addButton.active = !full && preview instanceof Slide;
        addButton.setMessage(preview == CitySlides.COVER
                ? Component.literal(fit(preview.summary(), addButton.getWidth() - 10))
                : text(full ? "full" : "add"));
        moveLeft.active = selected > 1;
        moveRight.active = selected > 0 && selected + 1 < slides.size();
        removeButton.active = selected > 0;
        clearButton.active = slides.size() > 1;
        startButton.active = selected >= 0 && selected != start;
        startButton.setMessage(text(selected == start ? "start" : "first"));
        stripOffset = reveal(selected, stripOffset, visibleTiles, slides.size());
        previousPage.visible = nextPage.visible = slides.size() > visibleTiles;
        previousPage.active = stripOffset > 0;
        nextPage.active = stripOffset + visibleTiles < slides.size();
    }

    private static int reveal(int index, int offset, int count, int size) {
        int next = Math.clamp(offset, index - count + 1, index);
        return Math.clamp(next, 0, Math.max(0, size - count));
    }

    private void revealPreview() {
        int index = preview == null ? 0 : results.indexOf(preview);
        listOffset = reveal(index, listOffset, rows, results.size());
    }

    private void filter(String input) {
        String query = input.strip().toLowerCase(Locale.ROOT);
        results = CitySlides.ALL.stream()
                .filter(slide -> slide.title().getString().toLowerCase(Locale.ROOT).contains(query)
                        || slide.id().contains(query))
                .toList();
        listOffset = 0;
        preview = results.isEmpty() ? null : results.getFirst();
        updateControls();
    }

    private void append() {
        if (!addButton.active) return;
        slides.add(preview);
        select(slides.size() - 1);
    }

    private void select(int index) {
        selected = index;
        if (selected >= 0) {
            preview = slides.get(index);
            revealPreview();
        }
        updateControls();
    }

    private void scrollStrip(int step) {
        if (slides.size() <= visibleTiles) return;
        stripOffset = Math.clamp(stripOffset + step, 0, slides.size() - visibleTiles);
        select(Math.clamp(selected, stripOffset, stripOffset + visibleTiles - 1));
    }

    private void moveSelected(int target) {
        if (selected <= 0 || target <= 0 || target >= slides.size() || selected == target) return;
        // The starting position follows that occurrence, even if an image appears several times.
        if (start == selected) start = target;
        else if (selected < start && start <= target) start--;
        else if (target <= start && start < selected) start++;
        slides.add(target, slides.remove(selected));
        select(target);
    }

    private void removeSelected() {
        if (selected <= 0) return;
        slides.remove(selected);
        if (start > selected) start--;
        start = Math.clamp(start, 0, Math.max(0, slides.size() - 1));
        select(Math.min(selected, slides.size() - 1));
    }

    private List<String> ids() {
        if (poster) return preview == null ? original : List.of(preview.id());
        return slides.stream().map(Page::id).toList();
    }

    private void commit() {
        if (!saveButton.active) return;
        save.accept(ids(), poster ? 0 : start);
        super.onClose();
    }

    @Override
    public void onClose() {
        if (original.equals(ids()) && start == originalStart) {
            super.onClose();
            return;
        }
        minecraft.setScreen(new ConfirmScreen(discard -> minecraft.setScreen(discard ? null : this),
                text("discard"), title));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xca100e0b);
        graphics.fill(left - 6, top - 6, right + 6, bottom + 6, PANEL);
        graphics.renderOutline(left - 6, top - 6, right - left + 12, bottom - top + 12, EDGE);
        graphics.drawString(font, fit(title, right - left - (poster ? 140 : 210)), left, top + 5, GOLD, false);
        graphics.hLine(left, right - 1, contentY() - 4, EDGE);
        renderCatalog(graphics, mouseX, mouseY);
        renderPreview(graphics, mouseX, mouseY);
        if (!poster) renderStrip(graphics, mouseX, mouseY);
    }

    private void renderCatalog(GuiGraphics graphics, int mouseX, int mouseY) {
        int rightEdge = left + listWidth - 5;
        int hovered = catalogIndex(mouseX, mouseY);
        graphics.fill(left, listY(), left + listWidth, contentBottom, INSET);
        for (int i = listOffset; i < Math.min(listOffset + rows, results.size()); i++) {
            Slide slide = results.get(i);
            int y = listY() + (i - listOffset) * rowHeight;
            boolean active = slide == preview;
            if (active || hovered == i) {
                graphics.fill(left, y, rightEdge, y + rowHeight - 1, active ? CommunityPalette.SELECTED : CommunityPalette.RAISED);
                if (active) graphics.fill(left, y, left + 2, y + rowHeight - 1, GOLD);
            }
            picture(graphics, slide, left + 4, y + 2, rowHeight - 5);
            int x = left + rowHeight + 4;
            int baseline = y + (rowHeight - font.lineHeight) / 2;
            int nameWidth = rightEdge - x - 3;
            if (slide.structure().maxTier().level() > 1) {
                String tier = slide.tier().name();
                nameWidth -= font.width(tier) + 5;
                graphics.drawString(font, tier, x + nameWidth + 5, baseline, active ? GOLD : MUTED, false);
            }
            String name = fit(slide.name(), nameWidth);
            graphics.drawString(font, name, x, baseline, active ? GOLD : TEXT, false);
            if (hovered == i && !name.equals(slide.name().getString())) setTooltipForNextRenderPass(slide.title());
        }
        if (results.isEmpty()) graphics.drawString(font, fit(text("empty"), listWidth - 12), left + 6, listY() + 7, MUTED, false);
        if (results.size() > rows) {
            int height = rowHeight * rows;
            int thumb = thumbHeight();
            int y = listY() + listOffset * (height - thumb) / (results.size() - rows);
            graphics.fill(rightEdge + 1, y, rightEdge + 4, y + thumb, MUTED);
        }
    }

    private int thumbHeight() {
        return Math.max(6, rowHeight * rows * rows / results.size());
    }

    private void scrollCatalogTo(double y) {
        int thumb = thumbHeight();
        double progress = (y - listY() - thumb / 2.0) / (rowHeight * rows - thumb);
        int last = results.size() - rows;
        listOffset = Math.clamp(Math.round(progress * last), 0, last);
    }

    private void renderPreview(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = previewX();
        int y = contentY();
        int end = poster ? contentBottom : contentBottom - BUTTON_HEIGHT - 3;
        graphics.fill(x, y, right, end, INSET);
        if (preview == null) return;
        int w = right - x;
        int caption = preview == CitySlides.COVER ? 0 : 15;
        int side = Math.max(1, Math.min(w - 6, end - y - caption - 6));
        int imageX = x + (w - side) / 2;
        int imageY = y + (end - y - caption - side) / 2;
        picture(graphics, preview, imageX, imageY, side);
        if (!(preview instanceof Slide slide)) return;
        String label = slide.title().getString();
        if (font.width(label) > w - 8) {
            String tier = slide.structure().maxTier().level() > 1 ? " · " + slide.tier().name() : "";
            label = fit(slide.name(), w - font.width(tier) - 8) + tier;
        }
        graphics.drawString(font, label, x + (w - font.width(label)) / 2, end - 12, TEXT, false);
        if (mouseX >= x && mouseX < right && mouseY >= end - 15 && mouseY < end) {
            setTooltipForNextRenderPass(preview.title().copy().append("\n").append(preview.summary()));
        }
    }

    private void renderStrip(GuiGraphics graphics, int mouseX, int mouseY) {
        int space = moveLeft.getX() - left - 4;
        String count = slides.size() + " / " + PresentationDeck.MAX_SLIDES;
        String label = text("slides").getString() + "  " + count;
        graphics.drawString(font, font.width(label) <= space ? label : count, left, stripY - 17, MUTED, false);
        graphics.fill(left, stripY, right, bottom, INSET);
        if (slides.isEmpty()) {
            graphics.drawCenteredString(font, fit(text("hint"), right - left - 8), width / 2,
                    stripY + (tileSize - font.lineHeight) / 2, MUTED);
        }
        int hovered = stripIndex(mouseX, mouseY);
        for (int i = stripOffset; i < Math.min(stripOffset + visibleTiles, slides.size()); i++) {
            Page slide = slides.get(i);
            int x = stripX() + (i - stripOffset) * (tileSize + 4);
            picture(graphics, slide, x + 2, stripY + 2, tileSize - 4);
            graphics.renderOutline(x, stripY, tileSize, tileSize, i == selected ? GOLD : hovered == i ? TEXT : EDGE);
            String number = (i == start ? "▶ " : "") + (i + 1);
            graphics.fill(x, stripY, x + font.width(number) + 5, stripY + 12, i == start ? CommunityPalette.PRIMARY : INSET);
            graphics.drawString(font, number, x + 2, stripY + 2, TEXT, false);
            if (i == hovered && !draggingSlide) {
                var hint = slide.title().copy();
                if (i == start) hint.append("\n").append(text("start"));
                setTooltipForNextRenderPass(hint.append("\n").append(i == 0 ? slide.summary() : text("drag")));
            }
        }
    }

    private int stripX() {
        return previousPage.visible ? (width - visibleTiles * (tileSize + 4) + 4) / 2 : left;
    }

    private void picture(GuiGraphics graphics, Page slide, int x, int y, int size) {
        graphics.fill(x, y, x + size, y + size, slide == CitySlides.COVER ? INSET : PAPER);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.blit(SlideTextures.texture(slide), x, y, 0, 0, size, size, size, size);
        RenderSystem.disableBlend();
    }

    private String fit(Component text, int width) {
        String value = text.getString();
        if (font.width(value) <= width) return value;
        return font.plainSubstrByWidth(value, Math.max(0, width - font.width("…"))) + "…";
    }

    private int catalogIndex(double x, double y) {
        if (x < left || x >= left + listWidth - 5 || y < listY() || y >= listY() + rows * rowHeight) return -1;
        int i = listOffset + (int) (y - listY()) / rowHeight;
        return i < results.size() ? i : -1;
    }

    private int stripIndex(double x, double y) {
        if (poster || x < stripX() || x >= right || y < stripY || y >= bottom) return -1;
        int cell = (int) (x - stripX()) / (tileSize + 4);
        return cell < visibleTiles && stripOffset + cell < slides.size() ? stripOffset + cell : -1;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (results.size() > rows && x >= left + listWidth - 5 && x < left + listWidth
                    && y >= listY() && y < contentBottom) {
                clearFocus();
                draggingList = true;
                scrollCatalogTo(y);
                return true;
            }
            int result = catalogIndex(x, y);
            if (result >= 0) {
                clearFocus();
                preview = results.get(result);
                updateControls();
                return true;
            }
            int index = stripIndex(x, y);
            if (index >= 0) {
                clearFocus();
                select(index);
                draggingSlide = index > 0;
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (draggingList && results.size() > rows) {
            scrollCatalogTo(y);
            return true;
        }
        if (!draggingSlide) return super.mouseDragged(x, y, button, dx, dy);
        moveSelected(stripIndex(x, y));
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        draggingSlide = false;
        draggingList = false;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        int step = (int) -Math.signum(vertical == 0 ? horizontal : vertical);
        if (x >= left && x < left + listWidth && y >= contentY() && y < contentBottom) {
            listOffset = Math.clamp(listOffset + step, 0, Math.max(0, results.size() - rows));
            return true;
        }
        if (!poster && x >= left && x < right && y >= stripY && y < bottom) {
            scrollStrip(step);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (hasControlDown() && key == GLFW.GLFW_KEY_S) {
            commit();
            return true;
        }
        if (hasControlDown() && key == GLFW.GLFW_KEY_F) {
            setFocused(search);
            return true;
        }
        if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            if (!results.isEmpty()) {
                int next = results.indexOf(preview) + (key == GLFW.GLFW_KEY_UP ? -1 : 1);
                preview = results.get(Math.clamp(next, 0, results.size() - 1));
                revealPreview();
                updateControls();
            }
            return true;
        }
        if ((search.isFocused() || getFocused() == null) && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            if (poster) commit();
            else append();
            return true;
        }
        if (!poster && !search.isFocused() && !slides.isEmpty()) {
            if (key == GLFW.GLFW_KEY_DELETE) {
                removeSelected();
                return true;
            }
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
                int next = selected + (key == GLFW.GLFW_KEY_LEFT ? -1 : 1);
                if (hasShiftDown()) moveSelected(next);
                else select(Math.clamp(next, 0, slides.size() - 1));
                return true;
            }
        }
        return super.keyPressed(key, scanCode, modifiers);
    }
}
