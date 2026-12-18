package com.example.examplemod.client.screen;

import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.screen.CommunityStyle.TEXT;

/** EditBox measures plain strings even with a formatter. Use the same styled advances for
 * drawing, horizontal scrolling, selection and hit testing when the draft includes emoji. */
final class ChatInput extends EditBox {
    private final Font font;
    private String measured = "";
    private int[] advances = new int[0];
    private int first, anchor;

    ChatInput(Font font, int x, int y, int width, int height, Component hint) {
        super(font, x, y, width - 24, height, hint);
        this.font = font;
        setTextShadow(false);
    }

    private boolean measure() {
        String value = getValue();
        if (!value.equals(measured)) {
            measured = value;
            if (value.codePoints().noneMatch(ChatEmoji::hasGlyph)) {
                advances = new int[0];
                first = 0;
                return false;
            }
            advances = new int[value.length() + 1];
            for (int i = 0; i < value.length();) {
                int next = value.offsetByCodePoints(i, 1);
                int width = value.charAt(i) == '\uFE0F' ? 0 : font.width(ChatEmoji.formatted(value.substring(i,next)));
                advances[next] = advances[i] + width;
                i = next;
            }
            first = 0;
        }
        if (advances.length == 0) return false;
        int cursor = getCursorPosition();
        first = Math.min(first, cursor);
        while (advances[cursor] - advances[first] > getInnerWidth() - 2)
            first = value.offsetByCodePoints(first, 1);
        return true;
    }

    @Override public void setHighlightPos(int position) {
        super.setHighlightPos(position);
        anchor = Math.clamp(position, 0, getValue().length());
    }

    @Override public void onClick(double x, double y) {
        if (!measure()) {
            super.onClick(x, y);
            return;
        }
        int i = first;
        while (i < measured.length()) {
            int next = measured.offsetByCodePoints(i, 1);
            if ((advances[i] + advances[next]) / 2.0 - advances[first] > x - getX()) break;
            i = next;
        }
        moveCursorTo(i, Screen.hasShiftDown());
    }

    @Override public void renderWidget(GuiGraphics g, int mx, int my, float partialTick) {
        if (!measure()) {
            super.renderWidget(g, mx, my, partialTick);
            return;
        }
        int end = first;
        while (end < measured.length()) {
            int next = measured.offsetByCodePoints(end, 1);
            if (advances[next] - advances[first] > getInnerWidth()) break;
            end = next;
        }
        int origin = getX() - advances[first], y = getY();
        int caret = origin + advances[getCursorPosition()];
        int mark = origin + advances[Math.clamp(anchor, first, end)];
        if (mark != caret) g.fill(Math.min(mark, caret), y-1, Math.max(mark, caret), y+10, CommunityPalette.PRIMARY);
        g.drawString(font, ChatEmoji.formatted(measured.substring(first, end)), getX(), y, TEXT, false);
        if (isFocused() && Util.getMillis() / 300 % 2 == 0) g.fill(caret, y-1, caret+1, y+10, TEXT);
    }
}
