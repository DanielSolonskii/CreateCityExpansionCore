package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.client.LauncherSkins;
import com.example.examplemod.client.screen.SocialHubIcons.Icon;
import com.example.examplemod.client.screen.SocialHubLayout.Rect;
import com.example.examplemod.network.WallRequestPayload;
import com.example.examplemod.network.WallRequestPayload.Action;
import com.example.examplemod.network.WallRequestPayload.Filter;
import com.example.examplemod.network.WallRequestPayload.LinkKind;
import com.example.examplemod.network.WallRequestPayload.Topic;
import com.example.examplemod.social.SocialWall;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import static com.example.examplemod.client.screen.CommunityStyle.*;
import static com.example.examplemod.client.screen.WorldMapChrome.rounded;
import static org.lwjgl.glfw.GLFW.*;

/** Server-authoritative public feed, mounted like other community pages. */
public final class WallScreen extends CommunityPage {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy  ·  HH:mm")
            .withZone(ZoneId.systemDefault());
    private static final int ROSE = 0xfff59180, MINT = 0xff8cc7aa;
    private final UUID profile;
    private final String profileName;
    private Filter filter;
    private UUID author, expanded;
    private CompoundTag feed = new CompoundTag();
    private WallRequestPayload pending, retry;
    private long sentAt, updatedAt;
    private String result = "ok";
    private WallEditor editor;
    private UUID replyingTo;
    private String replyingName;
    private final Map<UUID, String> drafts = new HashMap<>();
    private record Removal(UUID post, UUID comment) {}
    private Removal removal;
    private boolean revealReply;
    private UUID threadTarget;
    private EditBox search;
    private String appliedQuery = "";
    private long searchChanged;
    private Topic topic = Topic.ANY, category = Topic.GENERAL;
    private record Attachment(LinkKind kind, UUID id, String label) {}
    private Attachment attachment;

    private WallScreen(Screen parent, UUID profile, String name) {
        super(parent, "wall");
        this.profile = profile;
        profileName = name;
        filter = profile == null ? Filter.ALL : Filter.AUTHOR;
        author = profile;
    }

    static boolean available() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(WallRequestPayload.TYPE)
                && connection.hasChannel(WallRequestPayload.WallStatePayload.TYPE);
    }

    public static void open(Screen parent) {
        openAuthor(parent, null, "");
    }

    public static boolean enhanced() {
        return available() && Minecraft.getInstance().getConnection().hasChannel(WallRequestPayload.Extended.TYPE);
    }

    public static void openThread(Screen parent, UUID post) {
        if (!enhanced() || post == null) return;
        var page = new WallScreen(parent, null, "");
        page.threadTarget = post;
        SocialHubScreen.show(parent, page, SocialHubScreen.Section.COMMUNITY);
    }

    public static void share(Screen parent, LinkKind kind, UUID id, String name) {
        if (!enhanced() || id == null || kind == LinkKind.NONE) return;
        var page = new WallScreen(parent, null, "");
        page.attachment = new Attachment(kind, id, name);
        page.category = kind == LinkKind.CITY ? Topic.GENERAL : Topic.TEAM;
        SocialHubScreen.show(parent, page, SocialHubScreen.Section.COMMUNITY);
    }

    static void openAuthor(Screen parent, UUID profile, String name) {
        if (available()) SocialHubScreen.show(parent, new WallScreen(parent, profile, name), SocialHubScreen.Section.COMMUNITY);
    }

    @Override protected void init() {
        super.init();
        if (enhanced()) {
            String value = search == null ? "" : search.getValue();
            boolean focused = search != null && search.isFocused();
            search = new EditBox(font, 246, 37, 121, 12, tr("wall.search"));
            search.setBordered(false);
            search.setMaxLength(WallRequestPayload.MAX_QUERY);
            search.setTextColor(TEXT);
            search.setHint(tr("wall.search"));
            search.setValue(value);
            search.setFocused(focused);
            search.setResponder(s -> searchChanged = Util.getMillis());
        }
        if (editor != null) editor = new WallEditor(font, layout, replyingTo != null, editor.getValue(), editorTitle());
        else if (pending == null && updatedAt == 0) {
            if (attachment != null) compose(null);
            else requestPage(filter, author, 0, topic, threadTarget);
        }
    }

    public static void accept(CompoundTag data) {
        var view = SocialHubScreen.find(WallScreen.class, screen ->
                screen.pending != null && screen.pending.request().equals(data.getUUID("Request")));
        if (view != null) view.receive(data);
    }

    private void receive(CompoundTag data) {
        var request = pending;
        pending = null;
        updatedAt = Util.getMillis();
        result = data.getString("Result");
        if (data.contains("Posts")) {
            if (!request.query().equals(appliedQuery) || request.topic() != topic
                    || request.filter() != filter || !java.util.Objects.equals(author, request.author())
                    || feed.getInt("Page") != data.getInt("Page") || request.action() == Action.POST) {
                scroll = 0;
                expanded = null;
                changed = updatedAt;
            }
            filter = request.filter();
            author = request.author();
            topic = request.topic();
            appliedQuery = request.query();
            feed = data;
            if (expanded != null && !hasDiscussion(expanded)) expanded = null;
        }
        clearHits();
        if (request.action() == Action.LIST) {
            if (request.post() != null) {
                threadTarget = result.equals("ok") ? request.post() : null;
                expanded = threadTarget != null && hasDiscussion(threadTarget) ? threadTarget : null;
                revealReply = expanded != null;
            }
            return;
        }
        removal = null;
        if (!result.equals("ok")) {
            CommunityFx.sound("error");
            return;
        }
        CommunityFx.sound("success");
        if (request.action() == Action.COMMENT || request.action() == Action.POST) {
            if (request.action() == Action.POST) {
                category = Topic.GENERAL;
                attachment = null;
                if (search != null) search.setValue("");
            }
            drafts.remove(replyingTo);
            editor = null;
            replyingTo = null;
            retry = null;
            expanded = request.post() != null && hasDiscussion(request.post()) ? request.post() : null;
            revealReply = expanded != null;
        } else if (request.action() == Action.DELETE_POST) {
            drafts.remove(request.post());
            if (request.post().equals(expanded)) expanded = null;
        }
    }

    private boolean hasDiscussion(UUID id) {
        var posts = feed.getList("Posts", Tag.TAG_COMPOUND);
        for (int i = 0; i < posts.size(); i++) {
            var post = posts.getCompound(i);
            if (id.equals(post.getUUID("Id"))) return !post.getList("Comments", Tag.TAG_COMPOUND).isEmpty();
        }
        return false;
    }

    private void send(WallRequestPayload request) {
        if (pending != null) return;
        pending = request;
        sentAt = Util.getMillis();
        result = "ok";
        clearHits();
        if (search == null) PacketDistributor.sendToServer(request);
        else PacketDistributor.sendToServer(new WallRequestPayload.Extended(request));
    }

    private void load(Filter next, UUID target, int page) {
        requestPage(next, target, page, topic, null);
    }

    private String query() {
        return search == null ? "" : search.getValue().strip();
    }

    private void requestPage(Filter next, UUID target, int page, Topic selected, UUID post) {
        send(new WallRequestPayload(UUID.randomUUID(), Action.LIST, next, target, post, null,
                query().equals(appliedQuery) ? page : 0, "", query(), selected, Topic.GENERAL, LinkKind.NONE, null));
    }

    private void change(Action action, UUID post, UUID comment) {
        send(new WallRequestPayload(UUID.randomUUID(), action, filter, author, post, comment, feed.getInt("Page"),
                "", appliedQuery, topic, Topic.GENERAL, LinkKind.NONE, null));
    }

    @Override public void tick() {
        long now = Util.getMillis();
        if (pending != null && now - sentAt > 8000) {
            // A lost acknowledgement must not make a second click undo a successful like.
            if (pending.action() == Action.LIKE || pending.action() == Action.BOOKMARK) {
                pending = null;
                load(filter, author, feed.getInt("Page"));
                return;
            }
            if (editor != null) retry = pending;
            pending = null;
            removal = null;
            result = "timeout";
            updatedAt = now;
            clearHits();
        }
        if (pending == null && editor == null && removal == null && searchChanged != 0 && now - searchChanged > 450) {
            searchChanged = 0;
            if (!query().equals(appliedQuery)) load(filter, author, 0);
        }
        // Never move a discussion or the reader's scroll position under the pointer.
        if (pending == null && editor == null && removal == null && expanded == null && scroll == 0
                && feed.getInt("Page") == 0 && now - updatedAt > 15000 && SocialHubScreen.unobstructed(this))
            load(filter, author, 0);
    }

    private Component editorTitle() {
        return replyingTo == null ? tr("wall.new") : tr("wall.respond", replyingName);
    }

    private void compose(CompoundTag post) {
        if (pending != null) return;
        if (search != null) search.setFocused(false);
        if (post == null && attachment == null && !drafts.containsKey(null))
            category = topic == Topic.ANY ? Topic.GENERAL : topic;
        replyingTo = post == null ? null : post.getUUID("Id");
        replyingName = post == null ? "" : name(post);
        editor = new WallEditor(font, layout, post != null, drafts.getOrDefault(replyingTo, ""), editorTitle());
        result = "ok";
        clearHits();
    }

    private boolean canPublish() {
        return pending == null && !editor.getValue().isBlank() && !editor.tooManyLines();
    }

    private void publish() {
        if (!canPublish()) return;
        String text = editor.getValue();
        boolean posting = replyingTo == null;
        boolean own = minecraft.player.getUUID().equals(author);
        var link = posting ? attachment : null;
        if (retry != null && java.util.Objects.equals(replyingTo, retry.post()) && text.equals(retry.text())
                && (!posting || retry.category() == category && java.util.Objects.equals(retry.linkId(), link == null ? null : link.id()))) {
            send(retry);
            return;
        }
        retry = null;
        // A post is always public. Return to the public feed if the current filter would hide it.
        send(new WallRequestPayload(UUID.randomUUID(), posting ? Action.POST : Action.COMMENT,
                posting && !own ? Filter.ALL : filter, posting && !own ? null : author,
                replyingTo, null, feed.getInt("Page"), text, posting ? "" : appliedQuery, posting ? Topic.ANY : topic,
                posting ? category : Topic.GENERAL, link == null ? LinkKind.NONE : link.kind(), link == null ? null : link.id()));
    }

    private void dismiss() {
        if (pending != null) return;
        if (editor != null) {
            if (editor.getValue().isBlank()) {
                drafts.remove(replyingTo);
                if (replyingTo == null) attachment = null;
            }
            else drafts.put(replyingTo, editor.getValue());
            editor = null;
        }
        removal = null;
        result = "ok";
        clearHits();
        if (feed.isEmpty()) load(filter, author, 0);
    }

    @Override protected Rect body() {
        var r = super.body();
        return search == null ? r : new Rect(r.x(), r.y() + 27, r.width(), r.height() - 27);
    }

    @Override protected void draw(GuiGraphics g, float partial) {
        boolean ready = pending == null;
        boolean other = profile != null && !profile.equals(minecraft.player.getUUID());
        int tabs = 3 + (other ? 1 : 0) + (search != null ? 1 : 0);
        header(g, ready, partial);
        tabButton(g, 0, tabs, tr("wall.all"), Icon.HOME, () -> load(Filter.ALL, null, 0), ready, filter == Filter.ALL);
        tabButton(g, 1, tabs, tr("wall.friends"), Icon.FRIENDS, () -> load(Filter.FRIENDS, null, 0), ready, filter == Filter.FRIENDS);
        tabButton(g, 2, tabs, tr("wall.mine"), Icon.PROFILE, () -> load(Filter.AUTHOR, minecraft.player.getUUID(), 0),
                ready, minecraft.player.getUUID().equals(author));
        if (other) tabButton(g, 3, tabs, Component.literal(profileName), Icon.PROFILE, () -> load(Filter.AUTHOR, profile, 0),
                ready, profile.equals(author));
        if (search != null) {
            tabButton(g, tabs - 1, tabs, tr("wall.saved"), Icon.BOOKMARK, () -> load(Filter.SAVED, null, 0), ready, filter == Filter.SAVED);
            topics(g, 16, 118, 588, false);
        }

        clip(g);
        var posts = feed.getList("Posts", Tag.TAG_COMPOUND);
        if (posts.isEmpty()) empty(g);
        int y = 0;
        for (int i = 0; i < posts.size(); i++) {
            var post = posts.getCompound(i);
            if (threadTarget != null && pending == null && threadTarget.equals(post.getUUID("Id"))) {
                scroll = y;
                threadTarget = null;
            }
            y = drawPost(g, post, y, ready);
        }
        if (pending == null) threadTarget = null;
        unclip(g);
        revealReply = false;
        footer(g, ready);
        if (editor != null || removal != null) {
            clearHits();
            // Text shadows in the underlying feed sit slightly above the page surface.
            g.pose().pushPose();
            g.pose().translate(0, 0, 50);
            g.fill(0, 0, CommunityV2Layout.WIDTH, layout.height(), WorldMapChrome.MODAL_SCRIM);
            if (editor != null) drawEditor(g, partial);
            else confirm(g, ready);
            g.pose().popPose();
        }
    }

    private void header(GuiGraphics g, boolean ready, float partial) {
        rounded(g, 12, 12, 596, 60, 6, RAISED);
        rounded(g, 22, 20, 44, 44, 5, INSET);
        // A pinned sheet with a brass clip, in the same palette as the dashboard skyline.
        g.fill(32, 29, 55, 55, 0xff846642);
        g.fill(34, 30, 57, 57, 0xffefd7a7);
        g.fill(39, 27, 52, 33, ACCENT);
        g.fill(41, 28, 50, 30, CommunityPalette.PRIMARY);
        for (int i = 0; i < 4; i++) g.fill(38, 37 + i * 4, i == 3 ? 47 : 53, 39 + i * 4, 0xff846642);
        g.pose().pushPose();
        g.pose().translate(78, 26, 0);
        float scale = search == null ? 1.25f : Math.min(1.25f, 130f / Math.max(1, font.width(tr("wall.title"))));
        g.pose().scale(scale, scale, 1);
        text(g, tr("wall.title"), 0, 0, 250, TEXT);
        g.pose().popPose();
        Component sub = filter == Filter.AUTHOR && profile != null && profile.equals(author)
                ? tr("wall.author", profileName) : tr(search != null ? "wall.subtitle_short" : "wall.subtitle");
        text(g, sub, 78, 47, search != null ? 126 : 310, MUTED);
        if (search != null) {
            var box = new Rect(219, 28, 176, 28);
            rounded(g, box.x(), box.y(), box.width(), box.height(), 4, search.isFocused() ? ACCENT : EDGE);
            rounded(g, box.x()+1, box.y()+1, box.width()-2, box.height()-2, 3, INSET);
            Icon.SEARCH.draw(g, 224, 34, search.isFocused(), 0);
            search.render(g, (int) mx, (int) my, partial);
            buttonArea(box, () -> {
                search.setFocused(true);
                search.mouseClicked(mx, my, 0);
            });
            if (!search.getValue().isEmpty()) {
                var clear = new Rect(370, 30, 23, 24);
                Icon.CLOSE.draw(g, 374, 34, clear.contains(mx, my), 0);
                buttonArea(clear, () -> {
                    search.setValue("");
                    search.setFocused(false);
                    if (pending == null) load(filter, author, 0);
                });
                hint(clear, tr("wall.clear"));
            }
        }
        var refresh = new Rect(403, 28, 30, 28);
        button(g, refresh, Component.empty(), Icon.REFRESH, () -> load(filter, author, feed.getInt("Page")), ready, false);
        hint(refresh, tr("refresh"));
        button(g, new Rect(441, 28, 154, 28), tr(drafts.containsKey(null) ? "wall.draft" : "wall.new"),
                Icon.EDIT, () -> compose(null), ready, true);
    }

    private void topics(GuiGraphics g, int x, int y, int width, boolean editing) {
        int skip = editing ? 1 : 0;
        var choices = Topic.values();
        int count = choices.length - skip;
        for (int i = 0; i < count; i++) {
            Topic value = choices[i + skip];
            int left = x + (width + 4) * i / count;
            int right = x + (width + 4) * (i + 1) / count - 4;
            chip(g, new Rect(left, y, right - left, 21), value, value == (editing ? category : topic),
                    pending == null, () -> {
                        if (editing) category = value;
                        else requestPage(filter, author, 0, value, null);
                    });
        }
    }

    private void chip(GuiGraphics g, Rect r, Topic value, boolean selected, boolean enabled, Runnable choose) {
        int color = switch (value) {
            case ANY -> ACCENT;
            case GENERAL -> 0xffafc4ce;
            case TEAM -> MINT;
            case TRADE -> 0xffefb96c;
            case EVENT -> 0xffc7a6e8;
            case HELP -> ROSE;
        };
        boolean over = enabled && r.contains(mx, my);
        rounded(g, r.x(), r.y(), r.width(), r.height(), 4, selected || over ? color : EDGE);
        rounded(g, r.x() + 1, r.y() + 1, r.width() - 2, r.height() - 2, 3, selected || over ? RAISED : INSET);
        var label = tr("wall.topic." + value.name().toLowerCase(java.util.Locale.ROOT));
        int left = r.x() + Math.max(4, (r.width() - font.width(label) - 10) / 2);
        rounded(g, left, r.y() + 8, 5, 5, 2, color);
        text(g, label, left + 10, r.y() + 7, r.width() - 17, selected || over ? color : TEXT);
        if (enabled && !selected) buttonArea(r, choose);
        if (font.width(label) > r.width() - 17) hint(r, label);
    }

    private void empty(GuiGraphics g) {
        var r = row(0, body().height());
        int y = r.y() + r.height() / 2;
        rounded(g, r.x(), r.y(), r.width(), r.height(), 6, INSET);
        if (!feed.contains("Posts")) {
            if (editor != null) return;
            g.drawCenteredString(font, pending != null ? tr("loading") : tr("wall." + result), 310, y - 4, MUTED);
            return;
        }
        boolean filtered = !appliedQuery.isEmpty() || topic != Topic.ANY;
        String key = filtered ? "no_match" : switch (filter) {
            case ALL -> "empty";
            case FRIENDS -> "empty_friends";
            case AUTHOR -> "empty_author";
            case SAVED -> "empty_saved";
        };
        Icon.MESSAGES.draw(g, 302, y - 39, true, 0);
        g.drawCenteredString(font, tr("wall." + key), 310, y - 6, TEXT);
        if (filtered) {
            button(g, new Rect(230, y + 14, 160, 24), tr("wall.reset"), Icon.REFRESH, () -> {
                search.setValue("");
                requestPage(filter, author, 0, Topic.ANY, null);
            }, pending == null, false);
        } else {
            String hint = filter == Filter.ALL ? "wall.first" : filter == Filter.SAVED ? "wall.save_hint" : "wall.try_all";
            g.drawCenteredString(font, tr(hint), 310, y + 14, MUTED);
        }
    }

    private void footer(GuiGraphics g, boolean ready) {
        int y = layout.height() - 31;
        int page = feed.getInt("Page"), pages = Math.max(1, feed.getInt("Pages"));
        button(g, new Rect(16, y, 95, 23), tr("back"), this::onClose, true, false);
        boolean error = !result.equals("ok");
        Component status = !ready ? tr("loading") : error ? tr("wall." + result) : tr("wall.total", feed.getInt("Total"));
        text(g, status, 123, y + 7, 328, error ? ROSE : MUTED);
        button(g, new Rect(469, y, 31, 23), Component.empty(), Icon.CHAT_BACK,
                () -> load(filter, author, page - 1), ready && page > 0, false);
        g.drawCenteredString(font, (page + 1) + " / " + pages, 536, y + 7, MUTED);
        button(g, new Rect(573, y, 31, 23), Component.empty(), Icon.NEXT,
                () -> load(filter, author, page + 1), ready && page + 1 < pages, false);
    }

    private static String name(CompoundTag entry) {
        return ClientPlayerNames.display(entry.getUUID("Author"), entry.getString("Name"));
    }

    private boolean visible(Rect area) {
        return area.bottom() > body().y() && area.y() < body().bottom();
    }

    private void byline(GuiGraphics g, Rect r, CompoundTag entry, UUID post, boolean comment, boolean ready) {
        UUID player = entry.getUUID("Author");
        String label = name(entry);
        int size = comment ? 20 : 28;
        int left = r.x() + 13, top = r.y() + 9;
        var link = new Rect(left, top, size + 10 + font.width(label), size);
        boolean over = link.contains(mx, my) && body().contains(mx, my);
        var info = minecraft.getConnection().getPlayerInfo(player);
        var skin = info == null ? LauncherSkins.resolve(player, DefaultPlayerSkin.get(player)) : info.getSkin();
        rounded(g, left - 2, top - 2, size + 4, size + 4, 3, over ? ACCENT : EDGE);
        PlayerFaceRenderer.draw(g, skin, left, top, size);
        text(g, Component.literal(label), left + size + 10, top + (comment ? 5 : 2), 300, over ? ACCENT : TEXT);
        text(g, Component.literal(TIME.format(Instant.ofEpochMilli(entry.getLong("Time")))),
                comment ? r.right() - 166 : left + size + 10, top + (comment ? 5 : 17), 124, MUTED);
        buttonArea(link, () -> PlayerProfileScreen.open(this, player));
        hint(link, tr("wall.profile", label));
        if (entry.getBoolean("CanDelete")) {
            var remove = new Rect(r.right() - 36, top, 24, 21);
            button(g, remove, Component.empty(), Icon.TRASH, () -> {
                removal = new Removal(post, comment ? entry.getUUID("Id") : null);
                clearHits();
            }, ready, false);
            hint(remove, tr(comment ? "wall.remove_comment" : "wall.remove_post"));
        }
    }

    private int drawPost(GuiGraphics g, CompoundTag post, int y, boolean ready) {
        UUID id = post.getUUID("Id");
        var lines = font.split(Component.literal(post.getString("Text")), 516);
        var comments = post.getList("Comments", Tag.TAG_COMPOUND);
        String kind = post.getString("LinkKind");
        var dimension = "BOARD".equals(kind) && post.contains("Pos", Tag.TAG_LONG)
                ? net.minecraft.resources.ResourceLocation.tryParse(post.getString("Dimension")) : null;
        boolean linked = search != null && post.hasUUID("LinkId") && !post.getString("LinkName").isBlank()
                && ("PROJECT".equals(kind) || "CITY".equals(kind) || dimension != null);
        var r = row(y, 78 + lines.size() * 12 + (linked ? 29 : 0));
        boolean open = id.equals(expanded);
        if (threadTarget == null && visible(r)) {
            card(g, r, minecraft.player.getUUID().equals(post.getUUID("Author")) ? ACCENT : MINT);
            byline(g, r, post, id, false, ready);
            if (search != null) {
                for (Topic value : Topic.values()) {
                    if (value != Topic.ANY && value.name().equals(post.getString("Category"))) {
                        chip(g, new Rect(r.right() - 147, r.y() + 9, 100, 21), value, false, ready,
                                () -> requestPage(filter, author, 0, value, null));
                        break;
                    }
                }
            }
            int top = r.y() + 43;
            for (var line : lines) {
                g.drawString(font, line, r.x() + 51, top, TEXT, false);
                top += 12;
            }
            top += 5;
            if (linked) {
                boolean city = "CITY".equals(kind);
                var target = post.getUUID("LinkId");
                var go = new Rect(67, top, 512, 23);
                var label = tr(city ? "wall.city" : dimension != null ? "wall.board" : "wall.project", post.getString("LinkName"));
                button(g, go, label, city ? Icon.CITY : dimension != null ? Icon.JUMP : Icon.PROJECTS, () -> {
                    if (dimension != null) PolishedWorldMapScreen.showCommunityBoard(dimension,
                            net.minecraft.core.BlockPos.of(post.getLong("Pos")));
                    else if (city) CommunityScreen.openCity(this, target);
                    else ProjectWorkspaceScreen.open(this, target);
                }, true, false);
                if (font.width(label) > go.width() - 31) hint(go, label);
                top += 29;
            }
            boolean writable = ready && !post.getBoolean("ReadOnly");
            like(g, new Rect(30, top, 65, 22), post, writable);
            var thread = new Rect(103, top, 131, 22);
            button(g, thread, tr(open ? "wall.collapse" : "wall.comments", comments.size()),
                    open ? Icon.COLLAPSE : Icon.MESSAGES, () -> {
                        expanded = open ? null : id;
                        if (!open) scroll = y;
                        clearHits();
                    }, ready && !comments.isEmpty(), open);
            var respond = new Rect(242, top, 117, 22);
            button(g, respond, tr(drafts.containsKey(id) ? "wall.draft" : "wall.reply"), Icon.REPLY,
                    () -> compose(post), writable && comments.size() < SocialWall.MAX_COMMENTS, false);
            if (post.getBoolean("ReadOnly")) hint(respond, tr("wall.read_only"));
            else if (comments.size() >= SocialWall.MAX_COMMENTS) hint(respond, tr("wall.full"));
            else hint(respond, tr("wall.public"));
            if (search != null) {
                boolean saved = post.getBoolean("Saved");
                var bookmark = new Rect(367, top, 116, 22);
                button(g, bookmark, tr(saved ? "wall.bookmarked" : "wall.save"), saved ? Icon.BOOKMARKED : Icon.BOOKMARK,
                        () -> change(Action.BOOKMARK, id, null), writable, saved);
                hint(bookmark, tr(saved ? "wall.unsave" : "wall.save_hint"));
                UUID writer = post.getUUID("Author");
                if (!writer.equals(minecraft.player.getUUID()) && !post.getBoolean("ReadOnly")) {
                    g.fill(491, top + 3, 492, top + 19, EDGE);
                    var message = new Rect(499, top, 93, 22);
                    button(g, message, tr("wall.dm"), Icon.DIRECT, () -> SocialScreen.openFromWall(this, writer, name(post)), true, false);
                    hint(message, tr("wall.dm_hint", name(post)));
                }
            }
        }
        int next = y + r.height();
        if (open) next = discussion(g, id, comments, next, ready);
        return next + 8;
    }

    private int discussion(GuiGraphics g, UUID id, ListTag comments, int y, boolean ready) {
        for (int i = 0; i < comments.size(); i++) {
            var entry = comments.getCompound(i);
            var lines = font.split(Component.literal(entry.getString("Text")), 488);
            var row = row(y + 4, 42 + lines.size() * 12);
            var r = new Rect(row.x() + 41, row.y(), row.width() - 41, row.height());
            if (visible(r)) {
                g.fill(r.x() - 21, r.y() - 4, r.x() - 19, r.bottom(), EDGE);
                g.fill(r.x() - 20, r.y() + 19, r.x() - 6, r.y() + 21, EDGE);
                rounded(g, r.x(), r.y(), r.width(), r.height(), 4, INSET);
                byline(g, r, entry, id, true, ready);
                int top = r.y() + 32;
                for (var line : lines) {
                    g.drawString(font, line, r.x() + 43, top, TEXT, false);
                    top += 12;
                }
            }
            y += row.height() + 4;
        }
        if (revealReply) scroll = Math.max(scroll, y - body().height());
        return y;
    }

    private void like(GuiGraphics g, Rect r, CompoundTag post, boolean ready) {
        boolean liked = post.getBoolean("Liked");
        boolean over = r.contains(mx, my) && body().contains(mx, my);
        int color = liked || over ? ROSE : MUTED;
        rounded(g, r.x(), r.y(), r.width(), r.height(), 4, liked || over ? 0xff874e42 : EDGE);
        rounded(g, r.x() + 1, r.y() + 1, r.width() - 2, r.height() - 2, 3, liked ? 0xff492b25 : CommunityPalette.CONTROL);
        int x = r.x() + 8, y = r.y() + 5;
        g.fill(x + 2, y, x + 6, y + 2, color);
        g.fill(x + 8, y, x + 12, y + 2, color);
        g.fill(x, y + 2, x + 14, y + 6, color);
        for (int i = 1; i <= 3; i++) g.fill(x + 2 * i, y + 4 + 2 * i, x + 14 - 2 * i, y + 6 + 2 * i, color);
        if (liked) g.fill(x + 2, y + 2, x + 5, y + 4, TEXT);
        text(g, Component.literal(Integer.toString(post.getInt("Likes"))), r.x() + 30, r.y() + 7, 31, color);
        if (ready) buttonArea(r, () -> change(Action.LIKE, post.getUUID("Id"), null));
        hint(r, tr(post.getBoolean("ReadOnly") ? "wall.read_only" : liked ? "wall.unlike" : "wall.like"));
    }

    private void drawEditor(GuiGraphics g, float partial) {
        int mid = layout.height() / 2;
        boolean reply = replyingTo != null;
        boolean choose = search != null && !reply;
        int extra = !choose ? 0 : attachment == null ? 29 : 58;
        rounded(g, 72, mid - 112 - extra, 476, 224 + extra, 7, EDGE);
        rounded(g, 73, mid - 111 - extra, 474, 222 + extra, 6, SURFACE);
        (reply ? Icon.REPLY : Icon.EDIT).draw(g, 90, mid - 99 - extra, true, 0);
        text(g, editorTitle(), 114, mid - 95 - extra, 406, ACCENT);
        text(g, tr("wall.public"), 90, mid - 76 - extra, 434, MUTED);
        if (choose) {
            topics(g, 90, mid - 88, 440, true);
            if (attachment != null) {
                var target = attachment;
                boolean city = target.kind() == LinkKind.CITY;
                var link = new Rect(90, mid - 117, 440, 23);
                rounded(g, link.x(), link.y(), link.width(), link.height(), 4, INSET);
                (city ? Icon.CITY : Icon.PROJECTS).draw(g, 96, link.y() + 3, true, 0);
                var label = tr(city ? "wall.city" : target.kind() == LinkKind.BOARD ? "wall.board" : "wall.project", target.label());
                text(g, label, 118, link.y() + 7, 374, TEXT);
                if (font.width(label) > 374) hint(link, label);
                var remove = new Rect(504, link.y(), 26, 23);
                button(g, remove, Component.empty(), Icon.CLOSE, () -> {
                    attachment = null;
                    result = "ok";
                    clearHits();
                }, pending == null, false);
                hint(remove, tr("wall.detach"));
            }
        }
        editor.render(g, (int) mx, (int) my, partial);
        boolean error = !result.equals("ok") || editor.tooManyLines();
        var note = editor.tooManyLines() ? tr("wall.lines", reply ? SocialWall.MAX_COMMENT_LINES : SocialWall.MAX_POST_LINES)
                : !result.equals("ok") ? tr("wall." + result) : tr("wall.shortcut");
        text(g, note, 91, mid + 49, 357, error ? ROSE : MUTED);
        button(g, new Rect(90, mid + 70, 116, 26), tr("cancel"), this::dismiss, pending == null, false);
        button(g, new Rect(369, mid + 70, 161, 26), tr(pending != null ? "wall.sending" : "wall.publish"),
                Icon.CHAT_SEND, this::publish, canPublish(), true);
    }

    private void confirm(GuiGraphics g, boolean ready) {
        int mid = layout.height() / 2;
        rounded(g, 136, mid - 53, 348, 106, 6, EDGE);
        rounded(g, 137, mid - 52, 346, 104, 5, SURFACE);
        text(g, tr(removal.comment() != null ? "wall.confirm_comment" : "wall.confirm_post"), 153, mid - 37, 314, TEXT);
        text(g, tr("wall.permanent"), 153, mid - 17, 314, MUTED);
        button(g, new Rect(153, mid + 11, 146, 26), tr("cancel"), this::dismiss, ready, false);
        button(g, new Rect(321, mid + 11, 146, 26), tr("wall.remove"), Icon.DISSOLVE, () ->
                change(removal.comment() == null ? Action.DELETE_POST : Action.DELETE_COMMENT,
                        removal.post(), removal.comment()), ready, false);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (search != null) search.setFocused(false);
        if (editor != null && pending == null && editor.mouseClicked(layout.localX(x), layout.localY(y), button))
            return true;
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int b, double dx, double dy) {
        if (search != null && search.isFocused())
            return search.mouseDragged(layout.localX(x), layout.localY(y), b, dx / layout.scale(), dy / layout.scale());
        return editor != null && pending == null && editor.mouseDragged(layout.localX(x), layout.localY(y),
                b, dx / layout.scale(), dy / layout.scale());
    }

    @Override public boolean mouseReleased(double x, double y, int b) {
        return editor != null && editor.mouseReleased(layout.localX(x), layout.localY(y), b);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (editor != null) return editor.mouseScrolled(layout.localX(x), layout.localY(y), dx, dy);
        return removal != null || super.mouseScrolled(x, y, dx, dy);
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (editor == null && removal == null && search != null) {
            if (key == GLFW_KEY_F && (mods & GLFW_MOD_CONTROL) != 0) {
                search.setFocused(true);
                return true;
            }
            if (search.isFocused()) {
                if (key == GLFW_KEY_ESCAPE) search.setFocused(false);
                else if (key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER) {
                    search.setFocused(false);
                    if (pending == null) load(filter, author, 0);
                } else search.keyPressed(key, scan, mods);
                return true;
            }
        }
        if (editor == null && removal == null) return super.keyPressed(key, scan, mods);
        if (key == GLFW_KEY_ESCAPE) dismiss();
        else if (editor != null && pending == null) {
            if ((key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER)
                    && ((mods & GLFW_MOD_CONTROL) != 0 || Screen.hasControlDown())) publish();
            else editor.keyPressed(key, scan, mods);
        }
        return true;
    }

    @Override public boolean charTyped(char c, int mods) {
        if (search != null && search.isFocused()) return search.charTyped(c, mods);
        return editor != null && pending == null && editor.charTyped(c, mods);
    }
}
