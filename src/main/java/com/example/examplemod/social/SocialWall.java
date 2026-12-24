package com.example.examplemod.social;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.community.CommunityInbox;
import com.example.examplemod.network.WallRequestPayload;
import com.example.examplemod.network.WallRequestPayload.Action;
import com.example.examplemod.network.WallRequestPayload.Filter;
import com.example.examplemod.network.WallRequestPayload.LinkKind;
import com.example.examplemod.network.WallRequestPayload.Topic;
import com.example.examplemod.world.SnapshotSavedData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/** Public, newest-first posts shared across dimensions. Filters select a view, never an identity. */
public final class SocialWall extends SnapshotSavedData {
    public static final int MAX_POST = 480, MAX_COMMENT = 200, MAX_POST_LINES = 8, MAX_COMMENT_LINES = 4;
    public static final int MAX_COMMENTS = 32, PAGE_SIZE = 8;
    static final int MAX_POSTS = 512, MAX_LIKES = 512, MAX_BOOKMARKS = 512;
    private static final int MAX_RECEIPTS = 1024;
    private final LinkedHashMap<UUID, Post> posts = new LinkedHashMap<>();
    private final LinkedHashSet<Receipt> recent = new LinkedHashSet<>();
    private final LinkedHashMap<UUID, Budget> budgets = new LinkedHashMap<>(16, .75f, true);

    private record Entry(UUID id, UUID author, String name, long time, String text) {
        CompoundTag tag() {
            var tag = new CompoundTag();
            tag.putUUID("Id", id);
            tag.putUUID("Author", author);
            tag.putString("Name", name);
            tag.putLong("Time", time);
            tag.putString("Text", text);
            return tag;
        }

        static Entry read(CompoundTag tag, boolean comment) {
            String text = tag.getString("Text"), name = tag.getString("Name");
            if (!tag.hasUUID("Id") || !tag.hasUUID("Author") || !valid(text, comment)
                    || name.isBlank() || name.length() > 32 || tag.getLong("Time") < 0) return null;
            return new Entry(tag.getUUID("Id"), tag.getUUID("Author"), name, tag.getLong("Time"), text.strip());
        }
    }

    // Replace a single post on edits. A save can safely retain the previous version for the IO worker.
    private record Post(Entry body, Topic category, LinkKind linkKind, UUID linkId,
                        List<Entry> comments, Set<UUID> likes, Set<UUID> savedBy) {
        Post {
            comments = List.copyOf(comments);
            likes = Set.copyOf(likes);
            savedBy = Set.copyOf(savedBy);
        }

        Post withActivity(List<Entry> comments, Set<UUID> likes, Set<UUID> savedBy) {
            return new Post(body, category, linkKind, linkId, comments, likes, savedBy);
        }
    }
    private record Receipt(UUID actor, UUID request) {}
    private static final class Budget {
        long second, nextPost, nextComment;
        int requests;
    }

    public static SocialWall get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(SocialWall::new, SocialWall::load, null), "ccec_social_wall");
    }

    public static CompoundTag handle(ServerPlayer player, WallRequestPayload req) {
        if (player instanceof FakePlayer) return result(req, "permission");
        var server = player.getServer();
        String name = req.action() == Action.POST || req.action() == Action.COMMENT ? PlayerNames.name(player) : "";
        var page = get(server).process(player.getUUID(), name, player.hasPermissions(2),
                SocialSavedData.get(server).book, req, System.currentTimeMillis(),
                (kind, id) -> WallLinks.title(server, kind, id),
                req.action() == Action.COMMENT ? CommunityInbox.get(server) : null);
        // Resolve board positions only for this viewer's visible page, never the saved thread.
        if (page.contains("Posts", Tag.TAG_LIST)) WallLinks.enrich(server, page);
        return page;
    }

    public boolean hasComment(UUID owner, UUID post, UUID comment, UUID author) {
        var thread = posts.get(post);
        return thread != null && thread.body.author.equals(owner)
                && thread.comments.stream().anyMatch(c -> c.id.equals(comment) && c.author.equals(author));
    }

    private static CompoundTag result(WallRequestPayload req, String code) {
        var out = new CompoundTag();
        out.putUUID("Request", req.request());
        out.putString("Result", code);
        return out;
    }

    CompoundTag process(UUID actor, String name, boolean moderator, SocialBook book, WallRequestPayload req, long now) {
        return process(actor, name, moderator, book, req, now, (kind, id) -> "", null);
    }

    CompoundTag process(UUID actor, String name, boolean moderator, SocialBook book, WallRequestPayload req, long now,
                        BiFunction<LinkKind, UUID, String> titles, CommunityInbox inbox) {
        var budget = budgets.computeIfAbsent(actor, key -> new Budget());
        if (budgets.size() > 2048) budgets.pollFirstEntry();
        if (budget.second != now / 1000) {
            budget.second = now / 1000;
            budget.requests = 0;
        }
        if (++budget.requests > 6) return result(req, "busy");
        if (req.filter() == Filter.AUTHOR && req.author() == null) return result(req, "invalid");
        if (req.query() == null || req.query().length() > WallRequestPayload.MAX_QUERY
                || req.query().chars().anyMatch(Character::isISOControl)
                || !req.query().isBlank() && !valid(req.query(), true)) return result(req, "invalid");

        var receipt = new Receipt(actor, req.request());
        String code = "ok";
        if (req.action() != Action.LIST && !recent.contains(receipt)) {
            if (req.action() == Action.POST && now < budget.nextPost
                    || req.action() == Action.COMMENT && now < budget.nextComment) return result(req, "busy");
            if (req.action() == Action.POST) {
                if (req.category() == null || req.category() == Topic.ANY) return result(req, "invalid");
                if (req.linkKind() == null || (req.linkKind() == LinkKind.NONE) != (req.linkId() == null)
                        || req.linkId() != null && titles.apply(req.linkKind(), req.linkId()).isBlank())
                    return result(req, "invalid_link");
            }
            code = apply(actor, name, moderator, book, req, now);
            if (code.equals("ok")) {
                if (req.action() == Action.POST) budget.nextPost = now + 5000;
                if (req.action() == Action.COMMENT) budget.nextComment = now + 1000;
                // Replaying an acknowledged request must not publish twice or flip a like back.
                recent.add(receipt);
                if (recent.size() > MAX_RECEIPTS) recent.removeFirst();
                setDirty();
                if (req.action() == Action.COMMENT && inbox != null) {
                    var post = posts.get(req.post());
                    var comment = post.comments.getLast();
                    if (!post.body.author.equals(actor))
                        inbox.wallComment(post.body.author, post.body.id, comment.id, actor, name, now);
                }
            }
        }
        var out = result(req, code);
        if (code.equals("ok") || code.equals("missing")) view(out, actor, moderator, book, req, titles);
        return out;
    }

    private static boolean valid(String text, boolean comment) {
        if (text == null || text.length() > (comment ? MAX_COMMENT : MAX_POST)) return false;
        int lines = 1;
        boolean visible = false;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n') {
                if (++lines > (comment ? MAX_COMMENT_LINES : MAX_POST_LINES)) return false;
                continue;
            }
            if (cp == 0x200d) continue; // Emoji joiner.
            int type = Character.getType(cp);
            if (cp == '§' || Character.isISOControl(cp) || type == Character.FORMAT || type == Character.SURROGATE
                    || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) return false;
            if (!Character.isSpaceChar(cp) && type != Character.NON_SPACING_MARK) visible = true;
        }
        return visible;
    }

    // Blocking an operator cannot hide a public violation. An operator's own block still applies.
    private static boolean readable(SocialBook.Relation relation, boolean moderator) {
        return SocialBook.canMessage(relation) || moderator && relation == SocialBook.Relation.UNAVAILABLE;
    }

    private String apply(UUID actor, String name, boolean moderator, SocialBook book, WallRequestPayload req, long now) {
        if (req.action() == Action.POST) {
            if (!valid(req.text(), false)) return "invalid";
            var body = new Entry(UUID.randomUUID(), actor, name, now, req.text().strip());
            posts.putFirst(body.id, new Post(body, req.category(), req.linkKind(), req.linkId(), List.of(), Set.of(), Set.of()));
            if (posts.size() > MAX_POSTS) posts.pollLastEntry();
            return "ok";
        }
        var post = posts.get(req.post());
        if (post == null) return "missing";
        var relation = book.relation(actor, post.body.author);
        if (!readable(relation, moderator)) return "missing";
        if (!SocialBook.canMessage(relation) && req.action() != Action.DELETE_POST && req.action() != Action.DELETE_COMMENT)
            return "permission";
        switch (req.action()) {
            case LIKE, BOOKMARK -> {
                boolean like = req.action() == Action.LIKE;
                var ids = new HashSet<>(like ? post.likes : post.savedBy);
                if (!ids.remove(actor)) {
                    if (ids.size() >= (like ? MAX_LIKES : MAX_BOOKMARKS)) return "full";
                    ids.add(actor);
                }
                posts.put(post.body.id, post.withActivity(post.comments, like ? ids : post.likes, like ? post.savedBy : ids));
            }
            case COMMENT -> {
                if (!valid(req.text(), true)) return "invalid";
                if (post.comments.size() >= MAX_COMMENTS) return "full";
                var comments = new ArrayList<>(post.comments);
                comments.add(new Entry(UUID.randomUUID(), actor, name, now, req.text().strip()));
                posts.put(post.body.id, post.withActivity(comments, post.likes, post.savedBy));
            }
            case DELETE_COMMENT -> {
                var item = post.comments.stream().filter(c -> c.id.equals(req.comment())).findFirst().orElse(null);
                if (item == null || !readable(book.relation(actor, item.author), moderator)) return "missing";
                if (!moderator && !actor.equals(item.author)) return "permission";
                var comments = new ArrayList<>(post.comments);
                comments.remove(item);
                posts.put(post.body.id, post.withActivity(comments, post.likes, post.savedBy));
            }
            case DELETE_POST -> {
                if (!moderator && !actor.equals(post.body.author)) return "permission";
                posts.remove(post.body.id);
            }
            default -> { return "invalid"; }
        }
        return "ok";
    }

    private static String foldSearch(String value) {
        return value.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private void view(CompoundTag out, UUID viewer, boolean moderator, SocialBook book, WallRequestPayload req,
                      BiFunction<LinkKind, UUID, String> titles) {
        var visible = new ArrayList<Post>();
        int page = req.action() == Action.POST ? 0 : req.page();
        var query = foldSearch(req.query().strip());
        boolean locate = req.action() == Action.LIST && req.post() != null;
        boolean found = false;
        for (var post : posts.values()) {
            var author = post.body.author;
            if (req.filter() == Filter.AUTHOR && !author.equals(req.author())) continue;
            if (req.filter() == Filter.SAVED && !post.savedBy.contains(viewer)) continue;
            if (req.topic() != Topic.ANY && req.topic() != post.category) continue;
            var relation = book.relation(viewer, author);
            if (!readable(relation, moderator) || req.filter() == Filter.FRIENDS && relation != SocialBook.Relation.FRIEND) continue;
            if (!query.isEmpty() && !foldSearch(post.body.text).contains(query) && !foldSearch(post.body.name).contains(query)) continue;
            // Concurrent publications can move a thread onto a different page while someone writes a reply.
            if (req.action() != Action.POST && post.body.id.equals(req.post())) {
                page = visible.size() / PAGE_SIZE;
                found = true;
            }
            visible.add(post);
        }
        if (locate && !found) out.putString("Result", "missing");
        int pages = Math.max(1, Math.ceilDiv(visible.size(), PAGE_SIZE));
        page = Math.clamp(page, 0, pages - 1);
        var rows = new ListTag();
        for (var post : visible.subList(page * PAGE_SIZE, Math.min(visible.size(), (page + 1) * PAGE_SIZE))) {
            var row = post.body.tag();
            row.putString("Category", post.category.name());
            row.putBoolean("Saved", post.savedBy.contains(viewer));
            if (post.linkId != null) {
                // Public scope and title can change while a post is retained.
                String title = titles.apply(post.linkKind, post.linkId);
                if (!title.isBlank()) {
                    row.putString("LinkKind", post.linkKind.name());
                    row.putUUID("LinkId", post.linkId);
                    row.putString("LinkName", title);
                }
            }
            row.putBoolean("CanDelete", moderator || viewer.equals(post.body.author));
            if (moderator && !SocialBook.canMessage(book.relation(viewer, post.body.author))) row.putBoolean("ReadOnly", true);
            row.putBoolean("Liked", post.likes.contains(viewer));
            int likes = 0;
            for (var id : post.likes) if (SocialBook.canMessage(book.relation(viewer, id))) likes++;
            row.putInt("Likes", likes);
            var comments = new ListTag();
            for (var item : post.comments) {
                if (!readable(book.relation(viewer, item.author), moderator)) continue;
                var comment = item.tag();
                comment.putBoolean("CanDelete", moderator || viewer.equals(item.author));
                comments.add(comment);
            }
            row.put("Comments", comments);
            rows.add(row);
        }
        out.put("Posts", rows);
        out.putInt("Total", visible.size());
        out.putInt("Page", page);
        out.putInt("Pages", pages);
    }

    @Override protected Supplier<CompoundTag> diskSnapshot(HolderLookup.Provider lookup) {
        var content = List.copyOf(posts.values());
        var receipts = List.copyOf(recent);
        return () -> encode(new CompoundTag(), content, receipts);
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        return encode(root, posts.values(), recent);
    }

    private static CompoundTag encode(CompoundTag root, Collection<Post> content, Collection<Receipt> receipts) {
        var list = new ListTag();
        for (var post : content) {
            var row = post.body.tag();
            row.putString("Category", post.category.name());
            if (post.linkId != null) {
                row.putString("LinkKind", post.linkKind.name());
                row.putUUID("LinkId", post.linkId);
            }
            var comments = new ListTag();
            post.comments.forEach(c -> comments.add(c.tag()));
            row.put("Comments", comments);
            row.put("LikedBy", writeIds(post.likes));
            row.put("SavedBy", writeIds(post.savedBy));
            list.add(row);
        }
        root.put("Posts", list);
        var applied = new ListTag();
        for (var entry : receipts) {
            var receipt = new CompoundTag();
            receipt.putUUID("Actor", entry.actor);
            receipt.putUUID("Request", entry.request);
            applied.add(receipt);
        }
        root.put("Recent", applied);
        return root;
    }

    private static ListTag writeIds(Set<UUID> ids) {
        var values = new ListTag();
        ids.forEach(id -> values.add(NbtUtils.createUUID(id)));
        return values;
    }

    private static Set<UUID> readIds(CompoundTag row, String key, int limit) {
        var ids = new HashSet<UUID>();
        for (var tag : row.getList(key, Tag.TAG_INT_ARRAY)) {
            if (((IntArrayTag) tag).size() == 4) ids.add(NbtUtils.loadUUID(tag));
            if (ids.size() == limit) break;
        }
        return ids;
    }

    private static <T extends Enum<T>> T readEnum(CompoundTag row, String key, T fallback) {
        if (!row.contains(key)) return fallback;
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), row.getString(key));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    static SocialWall load(CompoundTag root, HolderLookup.Provider lookup) {
        var wall = new SocialWall();
        for (var raw : root.getList("Posts", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            var body = Entry.read(row, false);
            if (body == null || wall.posts.containsKey(body.id)) continue;
            var comments = new LinkedHashMap<UUID, Entry>();
            for (var tag : row.getList("Comments", Tag.TAG_COMPOUND)) {
                var entry = Entry.read((CompoundTag) tag, true);
                if (entry != null) comments.putIfAbsent(entry.id, entry);
                if (comments.size() == MAX_COMMENTS) break;
            }
            var category = readEnum(row, "Category", Topic.GENERAL);
            var kind = row.hasUUID("LinkId") ? readEnum(row, "LinkKind", LinkKind.NONE) : LinkKind.NONE;
            wall.posts.put(body.id, new Post(body, category == Topic.ANY ? Topic.GENERAL : category,
                    kind, kind == LinkKind.NONE ? null : row.getUUID("LinkId"), List.copyOf(comments.values()),
                    readIds(row, "LikedBy", MAX_LIKES), readIds(row, "SavedBy", MAX_BOOKMARKS)));
            if (wall.posts.size() == MAX_POSTS) break;
        }
        for (var raw : root.getList("Recent", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            if (row.hasUUID("Actor") && row.hasUUID("Request"))
                wall.recent.add(new Receipt(row.getUUID("Actor"), row.getUUID("Request")));
            if (wall.recent.size() == MAX_RECEIPTS) break;
        }
        return wall;
    }
}
