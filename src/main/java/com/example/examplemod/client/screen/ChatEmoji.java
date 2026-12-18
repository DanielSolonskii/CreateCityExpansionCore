package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.network.SocialReactions;
import com.example.examplemod.social.ChatReactions;
import com.example.examplemod.social.ChatReactions.Chip;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.SocialLayout.Rect;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** Coordinates are local to the hosting page, including hit tests and the clipped history. */
final class ChatEmoji<K> {
    private static final ResourceLocation FONT = ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "chat_emoji");
    private static final ResourceLocation SHEET = FONT.withPath("textures/font/chat_emoji.png");
    private static final Style EMOJI = Style.EMPTY.withFont(FONT).withColor(0xffffff);
    private static final String GLYPHS = "👍❤🔥😂😮😢👎🎉😀😊😍😎😉😅😡😭🤔😴😋😇💙💚⭐💎";
    private static final List<String> ALL = GLYPHS.codePoints().mapToObj(Character::toString).toList();
    private static final int STEP = 23, WIDTH = 8 * STEP + 8;
    private record Bubble<K>(K id, Rect bounds, List<Chip> chips) {}
    private final List<Bubble<K>> bubbles = new ArrayList<>();
    private Rect body, button, popup;
    private K selected;
    private long opened;
    private boolean enabled;
    private double mouseX, mouseY;

    static boolean supported() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(SocialReactions.TYPE);
    }

    // Only the supported code points use the bitmap font. The actual draft and wire text stay Unicode.
    static Component formatted(String value) {
        var result = Component.empty();
        int start = 0;
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            int next = i + Character.charCount(cp);
            if (hasGlyph(cp)) {
                if (start < i) result.append(value.substring(start, i));
                result.append(Component.literal(value.substring(i, next)).setStyle(EMOJI));
                if (next < value.length() && value.charAt(next) == '\uFE0F') next++;
                start = next;
            }
            i = next;
        }
        if (start == 0) return Component.literal(value);
        if (start < value.length()) result.append(value.substring(start));
        return result;
    }

    static boolean hasGlyph(int codePoint) {
        return GLYPHS.indexOf(codePoint) >= 0;
    }

    /** One to three emoji make a large message. Mixed text keeps normal wrapping and spacing. */
    record MessageText(List<FormattedCharSequence> lines, List<String> icons, int width, int height) {
        void draw(GuiGraphics g, Font font, int x, int y) {
            for (int i = 0; i < icons.size(); i++) glyph(g, icons.get(i), x + i * 26, y, 24);
            for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), x, y + i * 11, TEXT, false);
        }
    }

    static List<String> largeIcons(String value) {
        if (value.isEmpty() || value.length() > 9) return List.of();
        String plain = value.replace("\uFE0F", "");
        if (plain.isEmpty() || plain.codePointCount(0,plain.length()) > 3
                || !plain.codePoints().allMatch(ChatEmoji::hasGlyph)) return List.of();
        return plain.codePoints().mapToObj(Character::toString).toList();
    }

    static MessageText wrap(Font font, String value, int width) {
        var icons = largeIcons(value);
        if (!icons.isEmpty()) return new MessageText(List.of(), icons, icons.size()*26, 25);
        var lines = font.split(formatted(value), width);
        return new MessageText(lines, icons, lines.stream().mapToInt(font::width).max().orElse(0), lines.size()*11);
    }

    boolean open() {
        return popup != null;
    }

    private static int chipWidth(Chip chip) {
        return 22 + 6 * Integer.toString(chip.count()).length();
    }

    static int chipWidth(List<Chip> chips) {
        int width = 0;
        for (var chip : chips) width += chipWidth(chip);
        return width;
    }

    void begin(Rect viewport, boolean canReact, double mx, double my) {
        body = viewport;
        enabled = canReact && supported();
        mouseX = mx;
        mouseY = my;
        bubbles.clear();
        button = null;
    }

    void bubble(GuiGraphics g, Font font, K id, Rect bounds, List<Chip> chips) {
        if (bounds.bottom() <= body.y() || bounds.y() >= body.bottom()) return;
        if (enabled) bubbles.add(new Bubble<>(id, bounds, chips));
        boolean hovered = enabled && popup == null && body.contains(mouseX, mouseY) && bounds.contains(mouseX, mouseY);
        if (hovered || id.equals(selected)) {
            rounded(g, bounds.x(), bounds.y(), bounds.width(), bounds.height(), 5, 0x18ffffff);
        }
        int x = bounds.x() + 6, y = bounds.bottom() - 19;
        for (var chip : chips) {
            int width = chipWidth(chip);
            boolean hot = hovered && new Rect(x, y, width - 2, 16).contains(mouseX, mouseY);
            rounded(g, x, y, width - 2, 16, 7, chip.mine() ? 0xff956127 : hot ? EDGE : INSET);
            glyph(g, chip.emoji(), x + 3, y + 2, 12);
            g.drawString(font, Integer.toString(chip.count()), x + 17, y + 4, chip.mine() ? 0xffffffff : TEXT, false);
            x += width;
        }
    }

    void composer(GuiGraphics g, int right, int top) {
        button = new Rect(right - 24, top + 1, 22, 22);
        if (button.contains(mouseX, mouseY) || popup != null && selected == null)
            rounded(g, button.x(), button.y(), 22, 22, 6, EDGE);
        glyph(g, "😀", button.x() + 3, button.y() + 3, 16);
    }

    private static void glyph(GuiGraphics g, String emoji, int x, int y, int size) {
        int index = ALL.indexOf(emoji);
        if (index >= 0) g.blit(SHEET, x, y, size, size, (index % 8) * 16f, (index / 8) * 16f, 16, 16, 128, 48);
    }

    private Bubble<K> selection() {
        for (var bubble : bubbles) if (bubble.id.equals(selected)) return bubble;
        return null;
    }

    private static boolean mine(List<Chip> chips, String emoji) {
        return chips.stream().anyMatch(chip -> chip.mine() && chip.emoji().equals(emoji));
    }

    private Rect cell(int index) {
        return new Rect(popup.x() + 4 + index % 8 * STEP, popup.y() + 4 + index / 8 * STEP, STEP, STEP);
    }

    void overlay(GuiGraphics g) {
        if (popup == null) return;
        var row = selection();
        if (selected == null ? button == null : row == null) {
            close();
            return;
        }
        var palette = row == null ? ALL : ChatReactions.QUICK;
        panel(g, popup.x(), popup.y(), popup.width(), popup.height());
        for (int i = 0; i < palette.size(); i++) {
            var r = cell(i);
            var emoji = palette.get(i);
            boolean hot = r.contains(mouseX, mouseY);
            if (row != null && mine(row.chips, emoji) || hot)
                rounded(g, r.x(), r.y(), STEP, STEP, 6, hot ? EDGE : 0xff956127);
            int size = hot && !CommunityFx.reduced ? 20 : 16;
            int inset = (STEP - size) / 2;
            glyph(g, emoji, r.x() + inset, r.y() + inset, size);
        }
    }

    boolean close() {
        if (popup == null) return false;
        popup = null;
        selected = null;
        return true;
    }

    static Rect reactionBounds(Rect body, int x, int y) {
        int top = y - STEP - 14;
        if (top < body.y()) top = y + 6;
        return new Rect(Math.clamp(x - WIDTH / 2, body.x() + 2, body.right() - WIDTH - 2),
                top, WIDTH, STEP + 8);
    }

    boolean click(double x, double y, int key, EditBox field, int limit, Runnable focus, BiConsumer<K, String> react) {
        if (key != 0 && key != 1) return false;
        if (popup != null) {
            var row = selection();
            var palette = selected == null ? ALL : ChatReactions.QUICK;
            if (key == 0) {
                for (int i = 0; i < palette.size(); i++) {
                    if (!cell(i).contains(x, y)) continue;
                    String emoji = palette.get(i);
                    if (selected == null && field.isVisible()) {
                        if (field.getValue().length() - field.getHighlighted().length() + emoji.length() <= limit) {
                            field.insertText(emoji);
                            focus.run();
                        } else CommunityFx.sound("error");
                    } else if (row != null) {
                        react.accept(row.id, mine(row.chips, emoji) ? "" : emoji);
                    }
                    return close();
                }
                if (row != null && row.bounds.contains(x, y) && body.contains(x, y) && Util.getMillis() - opened < 350)
                    react.accept(row.id, mine(row.chips, "❤") ? "" : "❤");
            }
            return close();
        }
        if (button != null && button.contains(x, y) && key == 0) {
            popup = new Rect(button.right() - WIDTH, button.y() - 3 * STEP - 13, WIDTH, 3 * STEP + 8);
            return true;
        }
        if (!enabled || !body.contains(x, y)) return false;
        for (var row : bubbles) {
            var r = row.bounds;
            if (!r.contains(x, y)) continue;
            int left = r.x() + 6;
            for (var chip : row.chips) {
                int width = chipWidth(chip);
                if (key == 0 && new Rect(left, r.bottom() - 19, width - 2, 16).contains(x, y)) {
                    react.accept(row.id, chip.mine() ? "" : chip.emoji());
                    return true;
                }
                left += width;
            }
            selected = row.id;
            opened = key == 0 ? Util.getMillis() : -1000;
            popup = reactionBounds(body, (int)x, (int)y);
            return true;
        }
        return false;
    }
}
