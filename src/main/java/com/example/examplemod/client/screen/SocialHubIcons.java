package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/** Approved native 16px artwork. Both palettes keep identical silhouettes and transparent padding. */
public final class SocialHubIcons {
    public static final int SIZE=16,INSET=8,LABEL_OFFSET=INSET+SIZE+8;
    enum Icon {
        PROFILE, STATISTICS, PROJECTS, SEARCH, EDIT, SAVE, REFRESH, SETTINGS, FRIENDS, MESSAGES, NOTIFICATIONS,
        CHAT_MORE, CHAT_SEND, CHAT_BACK, CHAT_BLOCK, CLOSE, NEXT, CHECK, ACTION, CITY, HOME, ALLIANCE, BANK(BankIcons.Icon.CARD), GIFT,
        REPRESENTATIVE,
        ACCESS(BankIcons.Icon.LOCK), TRANSFER(BankIcons.Icon.TRANSFER), REQUEST(BankIcons.Icon.REQUEST),
        RECEIPT(BankIcons.Icon.RECEIPT), SAVINGS(BankIcons.Icon.SAVINGS),
        MEDAL(HubGlyph.MEDAL), LEAVE(HubGlyph.LEAVE), DISSOLVE(HubGlyph.DISSOLVE), OWNERSHIP(HubGlyph.CROWN),
        EXPAND(HubGlyph.DOWN), COLLAPSE(HubGlyph.UP), COMPLETED(HubGlyph.COMPLETED),
        JUMP(HubGlyph.JUMP), ADD_ACCOUNT(HubGlyph.ADD_ACCOUNT), CHEVRON(HubGlyph.RIGHT),
        DIRECT(HubGlyph.DIRECT), REPLY(HubGlyph.REPLY), WALL(HubGlyph.WALL), TRASH(HubGlyph.TRASH),
        BOOKMARK(HubGlyph.BOOKMARK), BOOKMARKED(HubGlyph.BOOKMARKED), FRIEND_REQUEST(HubGlyph.FRIEND_REQUEST),
        TASKS(HubGlyph.TASKS), WALLET(HubGlyph.WALLET), FILTER(HubGlyph.FILTER), HISTORY(HubGlyph.HISTORY);

        private final BankIcons.Icon bankGlyph;
        private final HubGlyph glyph;
        Icon(BankIcons.Icon bankGlyph) {
            this.bankGlyph = bankGlyph;
            glyph = null;
            idle = active = null;
        }
        Icon(HubGlyph glyph) {
            this.glyph = glyph;
            bankGlyph = null;
            idle = active = null;
        }

        private final ResourceLocation idle;
        private final ResourceLocation active;

        Icon() {
            bankGlyph = null;
            glyph = null;
            String name = name().toLowerCase(java.util.Locale.ROOT);
            if (this.name().equals("GIFT")) {
                idle = active = ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "textures/gui/community/gift.png");
            } else {
                idle = texture("idle", name);
                active = texture("active", name);
            }
        }

        // The map and machine panels share these controls and retain their original textures.
        HubGlyph glyphFor(boolean community) {
            if (!community) return glyph;
            return switch (this) {
                case PROJECTS -> HubGlyph.BLUEPRINT;
                case SEARCH -> HubGlyph.SEARCH;
                case SETTINGS -> HubGlyph.SETTINGS;
                case REFRESH -> HubGlyph.REFRESH;
                case STATISTICS -> HubGlyph.STATISTICS;
                case EDIT -> HubGlyph.EDIT;
                case SAVE -> HubGlyph.SAVE;
                case CHECK -> HubGlyph.CHECK;
                case CHAT_SEND -> HubGlyph.SEND;
                case CHAT_BLOCK -> HubGlyph.BLOCK;
                case CHAT_MORE -> HubGlyph.MORE;
                case CHAT_BACK -> HubGlyph.BACK;
                case ACTION, NEXT -> HubGlyph.NEXT;
                default -> glyph;
            };
        }

        void draw(GuiGraphics graphics, int x, int y, boolean highlighted, float hover) {
            graphics.pose().pushPose();
            try {
                var sprite = glyphFor(SocialHubScreen.current() != null);
                CommunityMotion.animate(graphics, this, x, y, hover);
                if (bankGlyph != null) BankIcons.draw(graphics, bankGlyph, x, y);
                else if (sprite != null) sprite.draw(graphics, x, y, highlighted);
                else graphics.blit(highlighted ? active : idle, x, y, 0, 0, SIZE, SIZE, SIZE, SIZE);
            } finally {
                graphics.pose().popPose();
            }
        }
    }

    static Icon navigationIcon(SocialHubScreen.Section section) {
        return switch (section) {
            case HOME -> Icon.HOME;
            case MESSAGES -> Icon.MESSAGES;
            case FRIENDS, COMMUNITY -> Icon.FRIENDS;
            case CITY -> Icon.CITY;
            case ALLIANCE -> Icon.ALLIANCE;
            case INBOX -> Icon.NOTIFICATIONS;
            case PROFILE -> Icon.PROFILE;
            case FINANCES -> Icon.WALLET;
        };
    }

    static Icon buttonIcon(Component label) {
        String value = label.getString();
        switch (value) {
            case "×", "✕" -> { return Icon.CLOSE; }
            case "‹", "←" -> { return Icon.CHAT_BACK; }
            case "›", "→" -> { return Icon.NEXT; }
            case "↻" -> { return Icon.REFRESH; }
            case "⚙" -> { return Icon.SETTINGS; }
        }
        if (!(label.getContents() instanceof TranslatableContents translation)) return Icon.ACTION;
        String key = translation.getKey();
        // Identical suffixes can describe unrelated actions in different sections.
        switch (key) {
            case "gui.createcityexpansioncore.alliance.representative" -> { return Icon.REPRESENTATIVE; }
            case "gui.createcityexpansioncore.alliance.create" -> { return Icon.ALLIANCE; }
            case "gui.createcityexpansioncore.alliance.leave",
                 "gui.createcityexpansioncore.community.membership.leave" -> { return Icon.LEAVE; }
            case "gui.createcityexpansioncore.alliance.dissolve" -> { return Icon.DISSOLVE; }
            case "gui.createcityexpansioncore.community.membership.transfer" -> { return Icon.OWNERSHIP; }
            case "gui.createcityexpansioncore.hub.city_relations" -> { return Icon.ACCESS; }
            case "gui.createcityexpansioncore.bank.create" -> { return Icon.ADD_ACCOUNT; }
            case "gui.createcityexpansioncore.bank.transfer",
                 "gui.createcityexpansioncore.bank.send_money" -> { return Icon.TRANSFER; }
            case "gui.createcityexpansioncore.bank.requests",
                 "gui.createcityexpansioncore.bank.request_money" -> { return Icon.REQUEST; }
            case "gui.createcityexpansioncore.bank.history" -> { return Icon.RECEIPT; }
            case "gui.createcityexpansioncore.bank.accounts",
                 "gui.createcityexpansioncore.bank.pay_from" -> { return Icon.BANK; }
        }
        String action = key.substring(key.lastIndexOf('.') + 1);
        return switch (action) {
            case "back", "search_back", "members_back" -> Icon.CHAT_BACK;
            case "older", "newer", "history", "no_history", "active", "legacy_record", "verified_record" -> Icon.PROJECTS;
            case "close", "cancel", "cancel_request", "decline", "revoke", "exclude", "vote_no" -> Icon.CLOSE;
            case "refresh", "retry" -> Icon.REFRESH;
            case "settings", "reduced", "volume", "quiet", "offline", "preview", "telegram" -> Icon.SETTINGS;
            case "find", "search", "search_submit", "search_profile", "search_button", "players", "browse_cities" -> Icon.SEARCH;
            case "save", "saving" -> Icon.SAVE;
            case "edit", "rename", "description_label", "change_role", "assign_role", "propose" -> Icon.EDIT;
            case "confirm", "accept", "join", "proceed", "apply", "claim", "submit", "assign", "vote_yes" -> Icon.CHECK;
            case "collect" -> Icon.GIFT;
            case "invite", "invitation", "invite_city", "invite_player", "friend_requests", "friends",
                    "add", "request", "apply_city", "representative" -> Icon.FRIENDS;
            case "blocked", "block", "unblock", "kick", "deny_land" -> Icon.CHAT_BLOCK;
            case "profile", "open_profile", "full_profile", "identity" -> Icon.PROFILE;
            case "write", "chat", "alliance_chat", "discussion", "messages", "dialogs", "chats", "open_messages",
                    "open_peer", "latest", "new_messages" -> Icon.MESSAGES;
            case "send", "reply", "post" -> Icon.CHAT_SEND;
            case "city", "cities", "open_city", "my_city", "on_map", "allow_land" -> Icon.CITY;
            case "alliance", "city_entry", "your_alliance", "council" -> Icon.ALLIANCE;
            case "tasks", "home", "overview", "center" -> Icon.HOME;
            case "workspace", "find_project", "projects", "plan", "passport", "create", "new", "present",
                    "continue", "view" -> Icon.PROJECTS;
            case "notifications", "requests", "invitations", "mute", "unmute", "later" -> Icon.NOTIFICATIONS;
            case "send_money", "request_money", "balance", "deposit", "withdraw", "transfer", "fund", "return",
                    "account_name" -> Icon.BANK;
            case "all_categories", "category" -> Icon.SEARCH;
            case "next_members" -> Icon.NEXT;
            default -> Icon.ACTION;
        };
    }

    static Component buttonCaption(Component label) {
        return switch (label.getString()) {
            case "×", "✕", "‹", "←", "›", "→", "↻", "⚙" -> Component.empty();
            default -> label;
        };
    }

    static void paintButton(GuiGraphics g, Font font, WorldMapUiLayout.Rect bounds, Component label, Icon icon,
            HoverMotion hoverMotion, boolean hovered, boolean enabled, boolean selected, boolean primary) {
        paintButton(g, font, bounds, label, icon, hoverMotion, hovered, enabled, selected, primary,
                SocialHubScreen.current() != null);
    }

    /** Embedded Community pages can choose the same style without replacing the active screen. */
    static void paintButton(GuiGraphics g, Font font, WorldMapUiLayout.Rect bounds, Component label, Icon icon,
            HoverMotion hoverMotion, boolean hovered, boolean enabled, boolean selected, boolean primary,
            boolean community) {
        float motion = hoverMotion.amount(bounds, enabled && hovered);
        g.pose().pushPose();
        try {
            scaleButton(g, bounds, motion);
            if (community) CommunityStyle.control(g, bounds, selected, enabled && hovered, enabled, primary);
            else WorldMapChrome.control(g, bounds, selected, enabled && hovered, enabled, primary);
            boolean iconOnly = label.getString().isEmpty() || bounds.width() < 32;
            if (icon == Icon.CLOSE && iconOnly && enabled) {
                WorldMapChrome.rounded(g, bounds.x(), bounds.y(), bounds.width(), bounds.height(), 4, 0xFF806747);
                WorldMapChrome.rounded(g, bounds.x()+1, bounds.y()+1, bounds.width()-2, bounds.height()-2, 3,
                        hovered ? 0xFF493924 : 0xFF343027);
            }
            int iconX = iconOnly ? bounds.x() + (bounds.width() - SIZE) / 2 : bounds.x() + 5;
            icon.draw(g, iconX, bounds.y() + (bounds.height() - SIZE) / 2, enabled && (hovered || selected), motion);
            if (!iconOnly) {
                int x = bounds.x() + SIZE + 10;
                int y = bounds.y() + (bounds.height() - font.lineHeight) / 2;
                int color = !enabled ? WorldMapChrome.MUTED : selected ? WorldMapChrome.ACCENT : WorldMapChrome.TEXT;
                if (community) color = !enabled ? CommunityStyle.MUTED : selected ? CommunityStyle.ACCENT : CommunityStyle.TEXT;
                if (enabled && (icon == Icon.LEAVE || icon == Icon.DISSOLVE)) color = 0xFFFFAB93;
                g.drawString(font, WorldMapChrome.fit(font, label, Math.max(1, bounds.right()-x-5)), x, y, color, false);
            }
        } finally {
            g.pose().popPose();
        }
    }

    static final class HoverMotion {
        private record Sample(float amount, long lastSeen) {}
        private final Map<WorldMapUiLayout.Rect, Sample> samples = new HashMap<>();
        private long frameTime;
        private float blend;

        void beginFrame() {
            long now = Util.getMillis();
            blend = (float) (1 - Math.exp(-Math.min(50, frameTime == 0 ? 16 : now - frameTime) / 65.0));
            frameTime = now;
            samples.values().removeIf(sample -> now - sample.lastSeen() > 300);
        }

        float amount(WorldMapUiLayout.Rect bounds, boolean hovered) {
            if (CommunityFx.reduced) {
                samples.remove(bounds);
                return 0;
            }
            var previous = samples.get(bounds);
            float current = previous == null ? 0 : previous.amount();
            float next = current + ((hovered ? 1 : 0) - current) * blend;
            if (next < 0.01f && !hovered) {
                samples.remove(bounds);
                return 0;
            }
            samples.put(bounds, new Sample(next, frameTime));
            return next;
        }
    }

    static void scaleButton(GuiGraphics graphics, WorldMapUiLayout.Rect bounds, float hover) {
        float scale = 1 + Math.min(0.06f, 4f / Math.max(1, bounds.width())) * hover;
        scaleAround(graphics, bounds.x() + bounds.width() / 2f, bounds.y() + bounds.height() / 2f, scale);
    }

    private static void scaleAround(GuiGraphics graphics, float x, float y, float scale) {
        if (scale == 1) return;
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.pose().translate(-x, -y, 0);
    }

    private SocialHubIcons(){}
    private static ResourceLocation texture(String state,String name){return ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","textures/gui/community/"+state+"/"+name+".png");}
    public static void navigation(GuiGraphics graphics, SocialHubLayout.Rect row, SocialHubScreen.Section section,
            boolean highlighted) {
        navigation(graphics, row, section, highlighted, 0);
    }

    static void navigation(GuiGraphics graphics, SocialHubLayout.Rect row, SocialHubScreen.Section section,
            boolean highlighted, float hover) {
        int x = row.x() + INSET;
        int y = row.y() + (row.height() - SIZE) / 2;
        navigationIcon(section).draw(graphics, x, y, highlighted, hover);
    }
}
