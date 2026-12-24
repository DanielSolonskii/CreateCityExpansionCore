package com.example.examplemod.social;

import com.example.examplemod.community.CommunityInbox;
import com.example.examplemod.network.WallRequestPayload;
import com.example.examplemod.network.WallRequestPayload.Action;
import com.example.examplemod.network.WallRequestPayload.Filter;
import com.example.examplemod.network.WallRequestPayload.LinkKind;
import com.example.examplemod.network.WallRequestPayload.Topic;
import com.example.examplemod.network.WallRequestPayload.WallStatePayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import java.util.UUID;
import java.util.function.BiFunction;
import static com.example.examplemod.network.WallRequestPayload.Action.*;
import static com.example.examplemod.network.WallRequestPayload.Filter.*;
import static com.example.examplemod.social.SocialWall.*;

/** Runs with the mineVisualTest classpath, without a live world. */
public final class SocialWallCheck {
    private static final UUID OWNER = UUID.randomUUID(), FRIEND = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID(), OP = UUID.randomUUID();
    private static final WallRequestPayload FEED = list(ALL, null, 0);
    private final SocialBook book = new SocialBook();
    private final CommunityInbox inbox = new CommunityInbox();
    private BiFunction<LinkKind, UUID, String> titles = (kind, id) -> "";
    private SocialWall wall = new SocialWall();
    private long now = 1_800_000_000_000L;

    public static void main(String[] args) {
        new SocialWallCheck().lifecycle();
        new SocialWallCheck().pages();
        new SocialWallCheck().discover();
        new SocialWallCheck().attachments();
        WallLinkCheck.run();
        new SocialWallCheck().validation();
        new SocialWallCheck().packets();
        System.out.println("PASS: public wall, privacy, moderation, persistence, limits and packet roundtrip");
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static WallRequestPayload list(Filter filter, UUID author, int page) {
        return new WallRequestPayload(UUID.randomUUID(), LIST, filter, author, null, null, page, "");
    }

    private static WallRequestPayload action(Action action, UUID post, UUID comment, String text) {
        return new WallRequestPayload(UUID.randomUUID(), action, ALL, null, post, comment, 0, text);
    }

    private CompoundTag send(UUID actor, WallRequestPayload req, String expected) {
        now += 6000;
        var response = wall.process(actor, actor.equals(OWNER) ? "Builder" : "Reader", actor.equals(OP), book,
                req, now, titles, inbox);
        require(req.request().equals(response.getUUID("Request")), "request correlation");
        require(response.getString("Result").equals(expected), req.action() + " expected " + expected + ", got " + response.getString("Result"));
        return response;
    }

    private static CompoundTag first(CompoundTag page) {
        return page.getList("Posts", Tag.TAG_COMPOUND).getCompound(0);
    }

    private static ListTag comments(CompoundTag post) {
        return post.getList("Comments", Tag.TAG_COMPOUND);
    }

    private void lifecycle() {
        var publish = new WallRequestPayload(UUID.randomUUID(), POST, ALL, OTHER, FRIEND, null, 99, "  Город\nоткрыт! 🚂  ");
        var row = first(send(OWNER, publish, "ok"));
        UUID id = row.getUUID("Id");
        require(!id.equals(FRIEND) && row.getUUID("Author").equals(OWNER) && row.getString("Name").equals("Builder")
                && row.getLong("Time") == now && row.getString("Text").equals("Город\nоткрыт! 🚂"), "identity and timestamp are server-owned");
        require(row.getBoolean("CanDelete") && !first(send(OTHER, FEED, "ok")).getBoolean("CanDelete"), "ownership per viewer");
        var snapshot = wall.diskSnapshot(null);
        var like = action(LIKE, id, null, "");
        var reply = action(COMMENT, id, null, "До встречи!");
        send(FRIEND, like, "ok");
        var liked = first(send(FRIEND, reply, "ok"));
        UUID replyId = comments(liked).getCompound(0).getUUID("Id");
        var event = inbox.history(OWNER).getFirst();
        require(event.id().equals(replyId) && !event.id().equals(reply.request()) && event.post().equals(id)
                && event.peer().equals(FRIEND), "inbox uses server-generated comment ID");
        require(wall.hasComment(OWNER, id, replyId, FRIEND) && !wall.hasComment(OTHER, id, replyId, FRIEND)
                && !wall.hasComment(OWNER, OTHER, replyId, FRIEND) && !wall.hasComment(OWNER, id, OTHER, FRIEND)
                && !wall.hasComment(OWNER, id, replyId, OTHER), "inbox validates every ID");
        require(liked.getBoolean("Liked") && liked.getInt("Likes") == 1 && !liked.contains("LikedBy"), "only count and viewer's like");
        require(comments(liked).getCompound(0).getBoolean("CanDelete"), "commenter can delete");
        require(comments(first(snapshot.get())).isEmpty(), "disk snapshot remains detached after a comment");
        var saved = wall.save(new CompoundTag(), null);
        wall = SocialWall.load(saved, null);
        first(saved).putString("Text", "mutated");
        require(send(OWNER, publish, "ok").getInt("Total") == 1, "post retry after restart");
        require(first(send(FRIEND, like, "ok")).getBoolean("Liked"), "like retry after restart");
        require(comments(first(send(FRIEND, reply, "ok"))).size() == 1, "comment retry after restart");
        require(inbox.history(OWNER).size() == 1 && wall.hasComment(OWNER, id, replyId, FRIEND), "no repeated comment alert");
        var ownerView = first(send(OWNER, FEED, "ok"));
        require(ownerView.getString("Text").equals(row.getString("Text")) && ownerView.getInt("Likes") == 1
                && !ownerView.getBoolean("Liked"), "detached persistence and viewer-specific like");

        var removeReply = action(DELETE_COMMENT, id, replyId, "");
        var removePost = action(DELETE_POST, id, null, "");
        send(OTHER, removePost, "permission");
        send(OWNER, removeReply, "permission");
        send(FRIEND, action(DELETE_COMMENT, OTHER, replyId, ""), "missing");
        for (boolean reversed : new boolean[]{true, false}) {
            book.blocks.add(reversed ? new SocialBook.Edge(FRIEND, OTHER) : new SocialBook.Edge(OTHER, FRIEND));
            var filtered = first(send(OTHER, FEED, "ok"));
            require(comments(filtered).isEmpty() && filtered.getInt("Likes") == 0, "block hides comments and likes");
            send(OTHER, removeReply, "missing");
            book.blocks.clear();
            book.blocks.add(reversed ? new SocialBook.Edge(OWNER, OTHER) : new SocialBook.Edge(OTHER, OWNER));
            require(send(OTHER, list(AUTHOR, OWNER, 0), "ok").getInt("Total") == 0, "block hides author's posts");
            send(OTHER, action(COMMENT, id, null, "blocked"), "missing");
            send(OTHER, action(LIKE, id, null, ""), "missing");
            book.blocks.clear();
        }
        require(first(send(FRIEND, action(LIKE, id, null, ""), "ok")).getInt("Likes") == 0, "unlike");
        require(comments(first(send(FRIEND, removeReply, "ok"))).isEmpty(), "delete own comment");
        require(!wall.hasComment(OWNER, id, replyId, FRIEND), "deleted comment invalidates inbox entry");
        var newReply = first(send(OTHER, action(COMMENT, id, null, "ещё"), "ok"));
        var moderateReply = action(DELETE_COMMENT, id, comments(newReply).getCompound(0).getUUID("Id"), "");
        book.blocks.add(new SocialBook.Edge(OWNER, OP));
        book.blocks.add(new SocialBook.Edge(OTHER, OP));
        var evidence = first(send(OP, FEED, "ok"));
        require(evidence.getBoolean("ReadOnly") && evidence.getBoolean("CanDelete")
                && comments(evidence).getCompound(0).getBoolean("CanDelete"), "blocking an operator cannot evade moderation");
        send(OP, action(LIKE, id, null, ""), "permission");
        send(OP, action(BOOKMARK, id, null, ""), "permission");
        send(OP, action(COMMENT, id, null, "blocked"), "permission");
        book.blocks.add(new SocialBook.Edge(OP, OTHER));
        require(comments(first(send(OP, FEED, "ok"))).isEmpty(), "operator's own block hides a comment");
        send(OP, moderateReply, "missing");
        book.blocks.add(new SocialBook.Edge(OP, OWNER));
        require(send(OP, FEED, "ok").getInt("Total") == 0, "operator's own block hides the post");
        send(OP, removePost, "missing");
        book.blocks.removeIf(edge -> edge.from().equals(OP));
        send(OP, moderateReply, "ok");
        require(send(OP, removePost, "ok").getInt("Total") == 0, "moderator can delete");
        send(OWNER, removePost, "missing");
    }

    private void discover() {
        var post = new WallRequestPayload(UUID.randomUUID(), POST, ALL, null, null, null, 0, "Ищем шахтёров",
                "", Topic.ANY, Topic.TEAM, LinkKind.NONE, null);
        var id = first(send(OWNER, post, "ok")).getUUID("Id");
        var bookmark = action(BOOKMARK, id, null, "");
        var row = first(send(FRIEND, bookmark, "ok"));
        require(row.getBoolean("Saved") && row.getString("Category").equals("TEAM")
                && !row.contains("SavedBy") && row.getInt("Likes") == 0, "private bookmark independent of like");
        require(!first(send(OWNER, FEED, "ok")).getBoolean("Saved"), "author cannot see someone else's bookmark");
        wall = SocialWall.load(wall.save(new CompoundTag(), null), null);
        require(first(send(FRIEND, bookmark, "ok")).getBoolean("Saved"), "bookmark survives restart and replay");
        for (int i = 0; i < PAGE_SIZE; i++) send(OTHER, action(POST, null, null, "Дорога " + i), "ok");
        var locate = action(LIST, id, null, "");
        var page = send(FRIEND, locate, "ok");
        require(page.getInt("Page") == 1 && first(page).getUUID("Id").equals(id), "open post from inbox on next page");
        for (String query : new String[]{"  ШАХтер  ", "bUiLdEr", ""}) {
            var search = new WallRequestPayload(UUID.randomUUID(), LIST, ALL, null, null, null, 0,
                    "", query, query.isEmpty() ? Topic.TEAM : Topic.ANY, Topic.GENERAL, LinkKind.NONE, null);
            var result = send(FRIEND, search, "ok");
            require(result.getInt("Total") == 1 && first(result).getUUID("Id").equals(id), "search before paging: " + query);
        }
        var saved = list(SAVED, null, 0);
        require(send(FRIEND, saved, "ok").getInt("Total") == 1 && send(OWNER, saved, "ok").getInt("Total") == 0,
                "saved feed scoped to viewer");
        send(FRIEND, new WallRequestPayload(UUID.randomUUID(), LIST, SAVED, null, null, null, 0, "",
                "x".repeat(WallRequestPayload.MAX_QUERY + 1), Topic.ANY, Topic.GENERAL, LinkKind.NONE, null), "invalid");
        book.blocks.add(new SocialBook.Edge(OWNER, FRIEND));
        require(send(FRIEND, saved, "ok").getInt("Total") == 0, "private bookmarks still respect blocking");
        send(FRIEND, locate, "missing");
        send(FRIEND, action(BOOKMARK, id, null, ""), "missing");
        book.blocks.clear();
        var remove = new WallRequestPayload(UUID.randomUUID(), BOOKMARK, SAVED, null, id, null, 0, "");
        require(send(FRIEND, remove, "ok").getInt("Total") == 0, "removing last bookmark clears saved feed");
        send(OWNER, action(DELETE_POST, id, null, ""), "ok");
        send(FRIEND, locate, "missing");
        var old = wall.save(new CompoundTag(), null);
        first(old).remove("Category");
        first(old).remove("SavedBy");
        wall = SocialWall.load(old, null);
        var legacy = first(send(OWNER, FEED, "ok"));
        require(legacy.getString("Category").equals("GENERAL") && !legacy.getBoolean("Saved"), "legacy world data");
    }

    private void attachments() {
        for (var kind : new LinkKind[]{LinkKind.CITY, LinkKind.PROJECT, LinkKind.BOARD}) {
            UUID id = UUID.randomUUID();
            var publish = new WallRequestPayload(UUID.randomUUID(), POST, ALL, null, null, null, 0,
                    "Открытие вокзала", "", Topic.ANY, Topic.EVENT, kind, id);
            send(OWNER, publish, "invalid_link");
            send(OWNER, new WallRequestPayload(UUID.randomUUID(), POST, ALL, null, null, null, 0,
                    "Вокзал", "", Topic.ANY, Topic.EVENT, kind, null), "invalid_link");
            titles = (type, key) -> type == kind && id.equals(key) ? "Маяк" : "";
            var row = first(send(OWNER, publish, "ok"));
            require(row.getString("LinkKind").equals(kind.name()) && row.getUUID("LinkId").equals(id)
                    && row.getString("LinkName").equals("Маяк"), "public attachment from verified title");
            var disk = wall.save(new CompoundTag(), null);
            require(!first(disk).contains("LinkName") && first(disk).getString("LinkKind").equals(kind.name())
                    && first(disk).getUUID("LinkId").equals(id), "persist the reference without its title");
            wall = SocialWall.load(disk, null);
            book.blocks.add(new SocialBook.Edge(OWNER, OTHER));
            titles = (type, key) -> { throw new AssertionError("resolved link on blocked post"); };
            require(send(OTHER, FEED, "ok").getInt("Total") == 0, "block applies before attachment resolution");
            book.blocks.clear();
            titles = (type, key) -> type == kind && id.equals(key) ? "Порт" : "";
            var restored = first(send(OTHER, FEED, "ok"));
            require(restored.getString("LinkName").equals("Порт") && restored.getUUID("LinkId").equals(id),
                    "live attachment after reload");
            titles = (type, key) -> "";
            var hidden = first(send(OTHER, FEED, "ok"));
            require(!hidden.contains("LinkKind") && !hidden.contains("LinkId") && !hidden.contains("LinkName"),
                    "unavailable attachment does not expose identifiers");
        }
    }

    private void pages() {
        book.friends.add(SocialBook.Pair.of(OWNER, FRIEND));
        var empty = send(OWNER, list(AUTHOR, OWNER, -1), "ok");
        require(empty.getInt("Page") == 0 && empty.getInt("Pages") == 1, "empty page");
        for (int i = 0; i <= PAGE_SIZE; i++) send(i == 0 ? FRIEND : OWNER, action(POST, null, null, "Post " + i), "ok");
        var last = send(OWNER, list(ALL, null, Integer.MAX_VALUE), "ok");
        require(last.getInt("Pages") == 2 && last.getInt("Page") == 1 && first(last).getString("Text").equals("Post 0"), "last page clamped");
        require(send(OWNER, list(FRIENDS, null, 0), "ok").getInt("Total") == 1, "friends only");
        require(send(OTHER, list(AUTHOR, OWNER, 0), "ok").getInt("Total") == PAGE_SIZE, "author only");
        UUID moved = first(last).getUUID("Id");
        var reply = send(OTHER, action(COMMENT, moved, null, "still here"), "ok");
        require(reply.getInt("Page") == 1 && first(reply).getUUID("Id").equals(moved), "follow reply across page boundary");
        require(send(OTHER, action(LIKE, moved, null, ""), "ok").getInt("Page") == 1, "follow like across page boundary");
        var remove = action(DELETE_COMMENT, moved, comments(first(reply)).getCompound(0).getUUID("Id"), "");
        require(send(OTHER, remove, "ok").getInt("Page") == 1, "stay with moved thread after deletion");
        var deleted = send(FRIEND, new WallRequestPayload(UUID.randomUUID(), DELETE_POST, ALL,
                null, first(last).getUUID("Id"), null, 1, ""), "ok");
        require(deleted.getInt("Page") == 0 && deleted.getInt("Pages") == 1, "deleting only row clamps page");
        for (int i = PAGE_SIZE + 1; i <= MAX_POSTS + 1; i++) send(OWNER, action(POST, null, null, "Post " + i), "ok");
        var newest = send(OWNER, FEED, "ok");
        require(newest.getInt("Total") == MAX_POSTS && first(newest).getString("Text").equals("Post " + (MAX_POSTS + 1)), "bounded newest-first posts");
        require(send(OWNER, list(ALL, null, -1), "ok").getInt("Page") == 0, "negative page clamped");
    }

    private void validation() {
        send(OWNER, list(AUTHOR, null, 0), "invalid");
        for (String invalid : new String[]{"  \n ", "§aFake", "X\u202eY", "\u200d", "X\tY", "x".repeat(MAX_POST + 1),
                "a\n".repeat(MAX_POST_LINES) + "b"}) send(OWNER, action(POST, null, null, invalid), "invalid");
        var publish = action(POST, null, null, "hello");
        var id = first(send(OWNER, publish, "ok")).getUUID("Id");
        require(wall.process(OWNER, "Builder", false, book, action(POST, null, null, "spam"), now + 4999)
                .getString("Result").equals("busy"), "post cooldown");
        send(OWNER, action(COMMENT, id, null, "a\n".repeat(MAX_COMMENT_LINES) + "b"), "invalid");
        send(OWNER, action(COMMENT, id, null, "x".repeat(MAX_COMMENT + 1)), "invalid");
        send(OWNER, action(COMMENT, id, null, "hello"), "ok");
        require(wall.process(OWNER, "Builder", false, book, action(COMMENT, id, null, "spam"), now + 999)
                .getString("Result").equals("busy"), "comment cooldown");
        for (int i = 0; i < 6; i++) wall.process(OTHER, "Reader", false, book, FEED, now);
        require(wall.process(OTHER, "Reader", false, book, FEED, now).getString("Result").equals("busy"), "read limit");
        for (int i = 0; i < MAX_LIKES; i++) send(UUID.randomUUID(), action(LIKE, id, null, ""), "ok");
        send(FRIEND, action(LIKE, id, null, ""), "full");
    }

    private void packets() {
        var publish = action(POST, null, null, "広".repeat(MAX_POST));
        for (int i = 0; i < PAGE_SIZE; i++) {
            var id = first(send(OWNER, action(POST, null, null, publish.text()), "ok")).getUUID("Id");
            for (int j = 0; j < MAX_COMMENTS; j++) send(FRIEND, action(COMMENT, id, null, "広".repeat(MAX_COMMENT)), "ok");
            send(FRIEND, action(COMMENT, id, null, "extra"), "full");
        }
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var req : new WallRequestPayload[]{publish, new WallRequestPayload(UUID.randomUUID(),
                    DELETE_COMMENT, AUTHOR, OWNER, FRIEND, OTHER, 3, "")}) {
                WallRequestPayload.CODEC.encode(buffer, req);
                require(req.equals(WallRequestPayload.CODEC.decode(buffer)), "request roundtrip");
                buffer.clear();
            }
            for (var kind : new LinkKind[]{LinkKind.CITY, LinkKind.PROJECT, LinkKind.BOARD}) {
                var extended = new WallRequestPayload.Extended(new WallRequestPayload(UUID.randomUUID(), POST, ALL,
                        null, null, null, 0, "Порт", "склад", Topic.TRADE, Topic.TRADE, kind, OTHER));
                WallRequestPayload.Extended.CODEC.encode(buffer, extended);
                require(extended.equals(WallRequestPayload.Extended.CODEC.decode(buffer)), "extended request roundtrip");
                buffer.clear();
            }
            var state = new WallStatePayload(send(OWNER, FEED, "ok"));
            WallStatePayload.CODEC.encode(buffer, state);
            require(buffer.readableBytes() < 1024 * 1024, "full page fits clientbound limit");
            require(state.equals(WallStatePayload.CODEC.decode(buffer)), "state roundtrip");
        } finally {
            buffer.release();
        }
    }
}
