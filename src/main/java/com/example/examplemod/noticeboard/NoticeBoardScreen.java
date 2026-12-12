package com.example.examplemod.noticeboard;

import static com.example.examplemod.client.screen.LogisticsCommunityChrome.badge;
import static com.example.examplemod.noticeboard.NoticeBoardLayout.LINES;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class NoticeBoardScreen extends Screen {
    private static final int PAPER = 0xfff8f6ea, INK = 0xff253f48, JADE = 0xff326e64;
    private static final int ROW = 23;
    private final BlockPos origin;
    private final NoticeBoardLayout layout;
    private final long stamp;
    private final String[] original;
    private final String[] draft;
    private final long[] revisions;
    private final boolean[] editable;
    private final List<EditBox> fields = new ArrayList<>();
    private int selected, first, visible, left, top, panelWidth, bottom;
    private Button save;

    static void open(NoticeBoardEntity board, Player player, BlockHitResult hit) {
        var snapshot = board.snapshot();
        if (snapshot == null) {
            player.displayClientMessage(Component.translatable("notice_board.stale"), true);
            return;
        }
        double fromTop = board.getBlockPos().getY() + 1 - hit.getLocation().y();
        int clicked = snapshot.layout().stripAt(board.getBlockPos()) * LINES
                + Mth.clamp((int)(fromTop * LINES), 0, LINES - 1);
        Minecraft.getInstance().setScreen(new NoticeBoardScreen(board.getBlockPos(), snapshot, player, clicked));
    }

    private NoticeBoardScreen(BlockPos origin, NoticeBoardEntity.Snapshot snapshot, Player player, int clicked) {
        super(Component.translatable("block.createcityexpansioncore.notice_board"));
        this.origin = origin;
        layout = snapshot.layout();
        stamp = snapshot.stamp();
        original = new String[layout.lineCount()];
        revisions = new long[original.length];
        editable = new boolean[original.length];
        for (int i = 0; i < original.length; i++) {
            original[i] = snapshot.text(i);
            revisions[i] = snapshot.revision(i);
            editable[i] = snapshot.canEdit(player, i);
        }
        draft = original.clone();
        selected = clicked;
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    @Override protected void init() {
        panelWidth = Math.min(460, width - 24);
        left = (width - panelWidth) / 2;
        visible = Math.min(draft.length, Math.max(1, (height - 109) / ROW));
        top = (height - visible * ROW - 85) / 2;
        bottom = top + 44 + visible * ROW;
        fields.clear();
        for (int i = 0; i < draft.length; i++) {
            int line = i;
            EditBox field = new EditBox(font, left + 46, 0, panelWidth - 68, 11,
                    Component.literal(Integer.toString(i + 1)));
            field.setBordered(false);
            field.setTextShadow(false);
            field.setTextColor(INK);
            field.setTextColorUneditable(0xff6a7879);
            field.setEditable(editable[i]);
            field.setMaxLength(layout.capacity(i));
            field.setFilter(value -> NoticeBoardLayout.valid(value, layout.capacity(line)));
            field.setValue(draft[i]);
            field.moveCursorToStart(false);
            field.setResponder(value -> draft[line] = value);
            fields.add(addRenderableWidget(field));
        }
        addRenderableWidget(new Action(left + panelWidth - 173, CommonComponents.GUI_CANCEL, false, this::onClose));
        save = addRenderableWidget(new Action(left + panelWidth - 89, Component.translatable("notice_board.save"),
                true, this::commit));
        scrollTo(selected - visible / 2);
    }

    @Override protected void setInitialFocus() {
        setFocused(fields.get(selected));
    }

    private void scrollTo(int index) {
        first = Mth.clamp(index, 0, draft.length - visible);
        for (int i = 0; i < fields.size(); i++) {
            fields.get(i).setVisible(i >= first && i < first + visible);
            fields.get(i).setY(top + 51 + (i - first) * ROW);
        }
        if (getFocused() instanceof EditBox field && !field.isVisible()) clearFocus();
    }

    private void focusLine(int index) {
        selected = Mth.clamp(index, 0, draft.length - 1);
        if (selected < first) scrollTo(selected);
        else if (selected >= first + visible) scrollTo(selected - visible + 1);
        setFocused(fields.get(selected));
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0) return false;
        scrollTo(first - (int)Math.signum(dy));
        return true;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && x >= left && x < left + panelWidth && y >= top + 44 && y < bottom) {
            focusLine(first + (int)(y - top - 44) / ROW);
            fields.get(selected).onClick(Math.max(x, left + 46), y);
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (enter && hasControlDown()) {
            commit();
            return true;
        }
        if (getFocused() instanceof EditBox field) {
            selected = fields.indexOf(field);
            if (enter || key == GLFW.GLFW_KEY_DOWN || key == GLFW.GLFW_KEY_UP) {
                int step = key == GLFW.GLFW_KEY_UP || enter && hasShiftDown() ? -1 : 1;
                int next = selected + step;
                while (enter && next >= 0 && next < draft.length && !editable[next]) next += step;
                if (next >= 0 && next < draft.length) focusLine(next);
                else if (enter && step > 0) setFocused(save);
                return true;
            }
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private void commit() {
        List<NoticeBoardEntity.Edit> changes = new ArrayList<>();
        for (int i = 0; i < draft.length; i++) {
            if (editable[i] && !draft[i].equals(original[i]))
                changes.add(new NoticeBoardEntity.Edit(i, revisions[i], draft[i]));
        }
        if (!changes.isEmpty()) PacketDistributor.sendToServer(new NoticeBoardEntity.Save(origin, stamp, changes));
        onClose();
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
        int right = left + panelWidth;
        badge(g, left - 2, top + 2, panelWidth + 4, bottom - top + 42, 0x660d2627);
        badge(g, left - 2, top - 2, panelWidth + 4, bottom - top + 42, 0xff7a9991);
        badge(g, left, top, panelWidth, bottom - top + 38, PAPER);
        g.drawString(font, title, left + 13, top + 10, INK, false);
        g.drawString(font, Component.translatable("notice_board.hint"), left + 13, top + 25, JADE, false);
        String range = (first + 1) + "–" + (first + visible) + " / " + draft.length;
        g.drawString(font, range, right - 13 - font.width(range), top + 10, JADE, false);
        g.fill(left + 7, top + 43, right - 7, top + 44, 0xffb3c9bf);
        for (int i = first; i < first + visible; i++) {
            int y = top + 44 + (i - first) * ROW;
            boolean focused = fields.get(i).isFocused();
            if (focused) selected = i;
            if (focused || !editable[i]) {
                g.fill(left + 7, y, right - 7, y + ROW - 1, editable[i] ? 0xffdfefe1 : 0xffe6e9e3);
                if (focused) g.fill(left + 7, y, left + 10, y + ROW - 1, JADE);
            }
            String number = Integer.toString(i + 1);
            g.drawString(font, number, left + 31 - font.width(number), y + 7, JADE, false);
            g.fill(left + 37, y, left + 38, y + ROW, 0xffd5aca0);
            g.fill(left + 7, y + ROW - 1, right - 7, y + ROW, 0xffc7d7ce);
            if (!editable[i] && mouseX >= left && mouseX < right && mouseY >= y && mouseY < y + ROW)
                setTooltipForNextRenderPass(Component.translatable("notice_board.read_only"));
        }
        if (visible < draft.length) {
            int height = visible * ROW;
            int size = Math.max(8, height * visible / draft.length);
            int y = top + 44 + (height - size) * first / (draft.length - visible);
            g.fill(right - 6, y, right - 3, y + size, JADE);
        }
        if (getFocused() instanceof EditBox) {
            String count = draft[selected].length() + " / " + layout.capacity(selected);
            g.drawString(font, count, left + 13, bottom + 15, JADE, false);
        }
        save.active = !java.util.Arrays.equals(original, draft);
    }

    private final class Action extends Button {
        private final boolean primary;

        Action(int x, Component label, boolean primary, Runnable press) {
            super(x, NoticeBoardScreen.this.bottom + 8, 78, 22, label, button -> press.run(), DEFAULT_NARRATION);
            this.primary = primary;
        }

        @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            int fill = primary ? JADE : 0xffdce6dc;
            if (isHoveredOrFocused()) fill = primary ? 0xff23564e : 0xffc4d8c8;
            badge(g, getX(), getY(), width, height, active ? fill : 0xffe0e4dc);
            g.drawString(font, getMessage(), getX() + (width - font.width(getMessage())) / 2, getY() + 7,
                    active ? (primary ? PAPER : INK) : 0xff778782, false);
        }
    }
}
