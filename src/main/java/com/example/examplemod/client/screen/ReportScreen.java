package com.example.examplemod.client.screen;

import com.example.examplemod.auth.ReportForm;
import com.example.examplemod.auth.ReportForm.Kind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.example.examplemod.client.screen.CommunityStyle.*;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;

public final class ReportScreen extends Screen {
    private Kind selected;
    private MultiLineEditBox description;
    private Button send;
    private int x, y, w, h;

    private ReportScreen() { super(Component.literal("Сообщить о проблеме")); }

    public static void open() {
        var client = Minecraft.getInstance();
        if (!(client.screen instanceof ReportScreen)) client.setScreen(new ReportScreen());
    }

    @Override protected void init() {
        w = Math.min(400, width - 44);
        h = Math.min(286, height - 40);
        x = (width - w) / 2;
        y = (height - h) / 2;
        int side = (w - 136) / 2;
        int left = x;
        for (Kind kind : Kind.values()) {
            int size = kind == Kind.PLAYER ? w - side * 2 - 8 : side;
            Icon icon = switch (kind) {
                case BUG -> Icon.SETTINGS;
                case PLAYER -> Icon.PROFILE;
                case OTHER -> Icon.CHAT_MORE;
            };
            addRenderableWidget(new ReportButton(left, y + 32, size, kind.label, icon, kind, false, b -> {
                selected = kind;
                validate(description.getValue());
                setFocused(description);
            }));
            left += size + 4;
        }

        String previous = description == null ? "" : description.getValue();
        description = addRenderableWidget(new MultiLineEditBox(font, x, y + 78, w - 8, h - 126,
            Component.literal("Опишите ситуацию подробнее…"), Component.literal("Описание")) {
            @Override protected void renderBackground(GuiGraphics g) {
                WorldMapChrome.rounded(g, getX(), getY(), getWidth(), getHeight(), 4,
                    isFocused() ? CommunityPalette.PRIMARY_EDGE : EDGE);
                WorldMapChrome.rounded(g, getX()+1, getY()+1, getWidth()-2, getHeight()-2, 3, INSET);
            }
        });
        // Reserve room for the longest category prefix even when switching tabs.
        description.setCharacterLimit(980);
        description.setValue(previous);
        addRenderableWidget(new ReportButton(x, y + h - 22, w / 2 - 3, "Отмена", Icon.CLOSE, null, false, b -> onClose()));
        send = addRenderableWidget(new ReportButton(x + w / 2 + 3, y + h - 22, w / 2 - 3,
            "Отправить", Icon.CHAT_SEND, null, true, b -> {
            PacketDistributor.sendToServer(new ReportForm.Submit(selected, description.getValue().strip()));
            onClose();
        }));
        description.setValueListener(this::validate);
        validate(previous);
        setInitialFocus(description);
    }

    private void validate(String value) {
        send.active = selected != null && selected.valid(value.strip());
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, CommunityPalette.SCRIM);
        panel(g, x - 12, y - 10, w + 24, h + 20);
        Icon.MESSAGES.draw(g, x, y + 2, true, 0);
        g.drawString(font, title, x + 23, y + 6, TEXT, false);
        String section = "Сообщество";
        g.drawString(font, section, x + w - font.width(section), y + 6, ACCENT, false);
        g.fill(x, y + 23, x + w, y + 24, EDGE);
        String prompt = selected == null ? "Выберите тип проблемы" : switch (selected) {
            case BUG -> "Что вы сделали и что пошло не так?";
            case PLAYER -> "Укажите ник, время и суть нарушения";
            case OTHER -> "Что случилось и какая помощь нужна?";
        };
        g.drawString(font, prompt, x, y + 62, TEXT, false);
        if (selected != null) {
            String hint = send.active ? "Текст увидят модераторы" : "Введите хотя бы 5 символов";
            g.drawString(font, hint, x, y + h - 40, send.active ? MUTED : ACCENT, false);
        }
    }

    private final class ReportButton extends CommunityButton {
        private final Icon icon;
        private final Kind kind;
        private final boolean primary;

        ReportButton(int x, int y, int width, String label, Icon icon, Kind kind, boolean primary, OnPress action) {
            super(x, y, width, 22, Component.literal(label), action);
            this.icon = icon;
            this.kind = kind;
            this.primary = primary;
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float delta) {
            boolean chosen = kind != null && kind == selected;
            boolean hover = isHoveredOrFocused();
            var bounds = new WorldMapUiLayout.Rect(getX(), getY(), getWidth(), getHeight());
            control(g, bounds, chosen, hover, active, primary);
            int labelWidth = font.width(getMessage());
            boolean showIcon = getWidth() >= labelWidth + 30;
            int start = getX() + (getWidth() - labelWidth - (showIcon ? 20 : 0)) / 2;
            if (showIcon) icon.draw(g, start, getY() + 3, active && (chosen || hover || primary), 0);
            int color = !active ? CommunityPalette.DISABLED_TEXT : chosen || hover ? ACCENT
                : primary ? CommunityPalette.PRIMARY_TEXT : TEXT;
            g.drawString(font, getMessage(), start + (showIcon ? 20 : 0), getY() + 7, color, false);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
}
