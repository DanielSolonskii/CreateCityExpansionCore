package com.example.examplemod.client.screen;

import com.example.examplemod.client.CityInviteClientHandler;
import com.example.examplemod.network.CityInviteResultPayload;
import com.example.examplemod.network.CityPlayerSearchResultPayload;
import com.example.examplemod.network.InvitePlayerPayload;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Inviting a player, driven entirely by the server.
 *
 * <p>The previous version listed {@code getConnection().getOnlinePlayers()} on the client, which is
 * why an offline player could not be invited and why every server rule stayed invisible until a
 * button silently did nothing. Candidate rows now come from
 * {@link com.example.examplemod.network.CityPlayerSearchResultPayload}, so each row already carries
 * the server's own verdict and the exact reason for it.
 *
 * <p>Layout lives in {@link CityInviteUiLayout}, so the row a player sees and the row they can click
 * cannot drift apart.
 */
public class CityInvitePlayerScreen extends CityPylonPageScreen {

    /** Debounce for the search box: long enough not to spam, short enough to feel live. */
    static final long SEARCH_DEBOUNCE_MILLIS = 300L;

    private final Screen parent;

    private EditBox search;

    private long lastEditAt;

    private String lastSentQuery = "";

    private int scroll;

    private int hoverRow = -1;

    private int lastMouseX;

    private int lastMouseY;

    private static final int PANEL_HEIGHT = 250;

    private static final int PANEL_TOP = 46;

    private final ItemStack playerIcon = new ItemStack(Items.PLAYER_HEAD);

    public CityInvitePlayerScreen(Screen parent) {
        super(Component.translatable("gui.createcityexpansioncore.city.invite_player"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        CityInviteClientHandler.resetSearch();
        var field = CityInviteUiLayout.searchField(this.width, PANEL_TOP);
        this.search = AtlasFormStyle.field(this.font, field.x() + 2, field.y(), field.width() - 4, 16,
                Component.translatable("gui.createcityexpansioncore.city.invite.search"));
        this.search.setMaxLength(64);
        this.search.setHint(Component.translatable("gui.createcityexpansioncore.city.invite.search.hint"));
        this.search.setResponder(query -> this.lastEditAt = System.currentTimeMillis());
        addRenderableWidget(this.search);
        setFocused(this.search);
        // The list opens on whatever the server considers recent, not on an empty box.
        CityInviteClientHandler.requestSearch(pylonPos(), "");
        this.lastSentQuery = "";
    }

    private net.minecraft.core.BlockPos pylonPos() {
        return this.parent instanceof com.example.examplemod.client.screen.CityPylonScreen pylon
                ? pylon.getMenu().getPylonPos()
                : net.minecraft.core.BlockPos.ZERO;
    }

    @Override
    public void tick() {
        // Debounced: the query is only sent once typing has paused, never every tick.
        if (this.search == null) {
            return;
        }
        String query = this.search.getValue().trim();
        long now = System.currentTimeMillis();
        if (!query.equals(this.lastSentQuery) && now - this.lastEditAt >= SEARCH_DEBOUNCE_MILLIS) {
            CityInviteClientHandler.requestSearch(pylonPos(), query);
            this.lastSentQuery = query;
        }
        int rows = visibleRowCount();
        int max = Math.max(0, rows - visibleCapacity());
        if (this.scroll > max) {
            this.scroll = max;
        }
    }

    private int visibleCapacity() {
        int bottom = Math.min(this.height - 40, PANEL_TOP + PANEL_HEIGHT - 30);
        return Math.max(1, (bottom - CityInviteUiLayout.listTop(this.width, PANEL_TOP, feedback()))
                / CityInviteUiLayout.ROW_HEIGHT);
    }

    private int visibleRowCount() {
        return CityInviteClientHandler.results().size();
    }

    private boolean feedback() {
        return CityInviteClientHandler.hasFeedback();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.lastMouseX = mouseX;
        this.lastMouseY = mouseY;
        int left = CityInviteUiLayout.panelLeft(this.width);
        graphics.fill(0, 0, this.width, this.height, CommunityStyle.INSET);
        CityPylonTheme.dialog(graphics, left, PANEL_TOP - 8, CityInviteUiLayout.panelWidth(this.width),
                PANEL_HEIGHT + 8, 28);
        graphics.drawString(this.font,
                Component.translatable("gui.createcityexpansioncore.city.invite.search"),
                left + CityInviteUiLayout.EDGE, PANEL_TOP + 2, CommunityStyle.ACCENT, false);

        this.hoverRow = -1;
        renderFeedback(graphics);
        renderRows(graphics, mouseX, mouseY);
        renderFooter(graphics);
        // Screen.render would paint its own background over the page.
        for (var widget : this.renderables) widget.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderFeedback(GuiGraphics graphics) {
        if (!feedback()) {
            return;
        }
        CityInviteUiLayout.Rect bounds = CityInviteUiLayout.feedback(this.width, PANEL_TOP);
        int colour = CityInviteClientHandler.feedbackOk() ? 0xFF9FE1C0 : 0xFFFFA7A0;
        Component text = CityInviteClientHandler.feedbackOk()
                ? Component.translatable("gui.createcityexpansioncore.city.invite.sent",
                        CityInviteClientHandler.feedbackTarget())
                : Component.translatable(CityInviteClientHandler.feedback());
        graphics.drawString(this.font,
                CityPylonTheme.fit(this.font, text, bounds.width()), bounds.x(), bounds.y() + 4, colour, false);
    }

    private void renderRows(GuiGraphics graphics, int mouseX, int mouseY) {
        List<CityPlayerSearchResultPayload.Entry> results = CityInviteClientHandler.results();
        int capacity = visibleCapacity();
        if (results.isEmpty()) {
            Component text = CityInviteClientHandler.searching()
                    ? Component.translatable("gui.createcityexpansioncore.city.invite.search.pending")
                    : this.search.getValue().isBlank()
                            ? Component.translatable("gui.createcityexpansioncore.city.invite.search.hint")
                            : Component.translatable("gui.createcityexpansioncore.city.invite.search.empty");
            graphics.drawString(this.font, text,
                    CityInviteUiLayout.panelLeft(this.width) + CityInviteUiLayout.EDGE,
                    CityInviteUiLayout.listTop(this.width, PANEL_TOP, feedback()) + 4, CommunityStyle.MUTED, false);
            return;
        }
        for (int index = this.scroll; index < results.size() && index - this.scroll < capacity; index++) {
            CityInviteUiLayout.Rect bounds =
                    CityInviteUiLayout.row(this.width, PANEL_TOP, feedback(), index - this.scroll, results.size());
            if (!bounds.contains(mouseX, mouseY)) {
                continue;
            }
            this.hoverRow = index - this.scroll;
            break;
        }
        for (int index = this.scroll; index < results.size() && index - this.scroll < capacity; index++) {
            drawRow(graphics, results.get(index), index - this.scroll);
        }
    }

    private void drawRow(GuiGraphics graphics, CityPlayerSearchResultPayload.Entry entry, int visibleIndex) {
        CityPlayerSearchResultPayload.State state = entry.state();
        boolean actionable = state == CityPlayerSearchResultPayload.State.AVAILABLE
                || state == CityPlayerSearchResultPayload.State.INVITED;
        CityInviteUiLayout.Rect bounds =
                CityInviteUiLayout.row(this.width, PANEL_TOP, feedback(), visibleIndex, visibleRowCount());
        WorldMapChrome.rounded(graphics, bounds.x(), bounds.y(), bounds.width(), bounds.height(), 4,
                this.hoverRow == visibleIndex ? CommunityStyle.RAISED : CommunityStyle.INSET);
        graphics.renderItem(this.playerIcon, bounds.x() + 3, bounds.y() + 3);
        int nameWidth = actionable ? CityInviteUiLayout.nameColumnWidth(this.width, true) - 22
                : Math.max(24, bounds.width() / 2 - 22);
        graphics.drawString(this.font, this.font.plainSubstrByWidth(ClientPlayerNames.display(entry.playerId(),entry.name()), nameWidth),
                bounds.x() + 19, bounds.y() + 3, actionable ? CommunityStyle.TEXT : CommunityStyle.MUTED, false);
        graphics.drawString(this.font,
                Component.translatable(entry.online()
                        ? "gui.createcityexpansioncore.city.invite.search.online"
                        : "gui.createcityexpansioncore.city.invite.search.offline"),
                bounds.x() + 19, bounds.y() + 13, CommunityStyle.MUTED, false);

        if (!actionable) {
            Component reason = entry.cityName().isBlank()
                    ? Component.translatable(entry.reasonKey())
                    : Component.translatable(entry.reasonKey(), entry.cityName());
            int available = bounds.width() / 2 - 6;
            graphics.drawString(this.font, this.font.plainSubstrByWidth(reason.getString(), available),
                    bounds.right() - available - 4, bounds.y() + 7, CommunityStyle.MUTED, false);
            return;
        }
        CityInviteUiLayout.Rect action =
                actionControl(visibleIndex, visibleRowCount());
        boolean hover = action.contains(this.lastMouseX, this.lastMouseY);
        CommunityStyle.control(graphics, new WorldMapUiLayout.Rect(action.x(), action.y(), action.width(), action.height()),
                false, hover, true, true);
        graphics.drawCenteredString(this.font,
                Component.translatable(state == CityPlayerSearchResultPayload.State.INVITED
                        ? "gui.createcityexpansioncore.city.invite.state.resend"
                        : "gui.createcityexpansioncore.city.invite.state.invite"),
                action.x() + action.width() / 2, action.y() + (action.height() - this.font.lineHeight) / 2 + 1, CommunityStyle.TEXT);
    }

    private CityInviteUiLayout.Rect actionControl(int index, int count) {
        var bounds = CityInviteUiLayout.rowAction(this.width, PANEL_TOP, feedback(), index, count);
        return CityPylonWorkspace.pageControl(this, "invite[" + index + "]",
                bounds.x(), bounds.y(), bounds.width(), bounds.height(), CityInviteUiLayout.Rect::new);
    }

    private CityInviteUiLayout.Rect backControl() {
        int left = CityInviteUiLayout.panelLeft(this.width);
        return CityPylonWorkspace.pageControl(this, "back", left + CityInviteUiLayout.EDGE,
                PANEL_TOP + PANEL_HEIGHT - 30, 100 - CityInviteUiLayout.EDGE, 18, CityInviteUiLayout.Rect::new);
    }

    private void renderFooter(GuiGraphics graphics) {
        int left = CityInviteUiLayout.panelLeft(this.width);
        int y = PANEL_TOP + PANEL_HEIGHT - 26;
        var back = backControl();
        CityPylonTheme.button(graphics, this.font, back.x(), back.y(), back.width(), back.height(),
                Component.translatable("gui.createcityexpansioncore.common.back"), false,
                back.contains(this.lastMouseX, this.lastMouseY));
        if (visibleRowCount() > visibleCapacity()) {
            graphics.drawString(this.font,
                    Component.literal(this.scroll + 1 + " / " + visibleRowCount()),
                    left + CityInviteUiLayout.panelWidth(this.width) - CityInviteUiLayout.EDGE - 48, y, CommunityStyle.MUTED, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (backControl().contains(mouseX, mouseY)) {
            onClose();
            return true;
        }
        List<CityPlayerSearchResultPayload.Entry> results = CityInviteClientHandler.results();
        for (int index = this.scroll; index < results.size() && index - this.scroll < visibleCapacity(); index++) {
            CityPlayerSearchResultPayload.Entry entry = results.get(index);
            if ((entry.state() == CityPlayerSearchResultPayload.State.AVAILABLE
                    || entry.state() == CityPlayerSearchResultPayload.State.INVITED)
                    && actionControl(index - this.scroll, results.size()).contains(mouseX, mouseY)) {
                sendInvite(entry);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * The server decides whether this is allowed. The row is not marked as invited here: the
     * authoritative answer arrives through {@link CityInviteResultPayload}, which is also what
     * covers the race where the player joined another city in between.
     */
    private void sendInvite(CityPlayerSearchResultPayload.Entry entry) {
        PacketDistributor.sendToServer(new InvitePlayerPayload(pylonPos(), entry.playerId()));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int capacity = visibleCapacity();
        int max = Math.max(0, visibleRowCount() - capacity);
        this.scroll = Math.max(0, Math.min(max, this.scroll - (int) scrollY));
        return true;
    }

    @Override
    public void onClose() {
        CityInviteClientHandler.resetSearch();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }
}
