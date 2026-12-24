package com.example.examplemod.client.screen;

import com.example.examplemod.client.screen.SocialHubLayout.Rect;
import com.example.examplemod.social.SocialWall;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.network.chat.Component;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;

/** MultiLineEditBox uses screen-space scissors, while the hub draws in scaled page coordinates. */
final class WallEditor extends MultiLineEditBox {
    private final CommunityV2Layout layout;
    private final int lineLimit;

    WallEditor(Font font, CommunityV2Layout layout, boolean reply, String draft, Component title) {
        super(font, 92, layout.height() / 2 - 54, 436, 94, Component.empty(), title);
        this.layout = layout;
        lineLimit = reply ? SocialWall.MAX_COMMENT_LINES : SocialWall.MAX_POST_LINES;
        setCharacterLimit(reply ? SocialWall.MAX_COMMENT : SocialWall.MAX_POST);
        setValue(draft);
        setFocused(true);
    }

    boolean tooManyLines() {
        return getValue().chars().filter(c -> c == '\n').count() >= lineLimit;
    }

    @Override public void renderWidget(GuiGraphics g, int x, int y, float partial) {
        rounded(g, getX() - 3, getY() - 3, width + 6, height + 6, 4, CommunityPalette.PRIMARY_EDGE);
        rounded(g, getX() - 2, getY() - 2, width + 4, height + 4, 3, INSET);
        var clip = layout.screen(new Rect(getX(), getY(), width, height));
        g.enableScissor(clip.x(), clip.y(), clip.right(), clip.bottom());
        g.pose().pushPose();
        g.pose().translate(0, -scrollAmount(), 0);
        renderContents(g, x, y, partial);
        g.pose().popPose();
        g.disableScissor();
        renderDecorations(g);
    }
}
