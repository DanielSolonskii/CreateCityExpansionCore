package dev.createserver.backend.newsroom;

import dev.createserver.backend.account.AccountFailure;
import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ArticleService {
    public record Entry(String id, long revision, Instant updatedAt, Instant publishedAt,
                        ArticleContent draft, ArticleContent published, boolean dirty) {}

    public record Published(String id, String title, String topic, String summary, String image,
                            List<List<String>> sections, List<String> action, Instant publishedAt, long revision) {}

    enum Change { EDIT, PUBLISH, UNPUBLISH, DISCARD }

    private static final String ENTRY = """
            SELECT id, revision, updated_at, published_at, draft, published FROM website_article
            """;
    private static final String UPDATE = "UPDATE website_article SET revision=revision+1, updated_at=?, ";
    private static final String SEED_ORDER = """
            , CASE id WHEN 'rail' THEN 1 WHEN 'neighbors' THEN 2 WHEN 'workshop' THEN 3 WHEN 'walk' THEN 4 ELSE 5 END, id
            """;
    private final NewsroomAccess access;
    private final JdbcTemplate db;
    private final NewsroomMedia media;
    private final JsonMapper json;
    private final Clock clock;

    public ArticleService(NewsroomAccess access, JdbcTemplate db, NewsroomMedia media, JsonMapper json, Clock clock) {
        this.access = access;
        this.db = db;
        this.media = media;
        this.json = json;
        this.clock = clock;
    }

    private Entry entry(ResultSet row, int index) throws SQLException {
        ArticleContent draft = json.readValue(row.getString("draft"), ArticleContent.class);
        String snapshot = row.getString("published");
        ArticleContent published = snapshot == null ? null : json.readValue(snapshot, ArticleContent.class);
        Timestamp date = row.getTimestamp("published_at");
        return new Entry(row.getString("id"), row.getLong("revision"), row.getTimestamp("updated_at").toInstant(),
                date == null ? null : date.toInstant(), draft, published, !draft.equals(published));
    }

    public List<Entry> list(String token) {
        access.authorize(token);
        return db.query(ENTRY + " ORDER BY updated_at DESC" + SEED_ORDER, this::entry);
    }

    @Transactional
    public Entry create(String token, JsonNode body) {
        access.authorize(token);
        ArticleContent draft = ArticleContent.draft(body, media);
        String id = "a-" + UUID.randomUUID();
        db.update("INSERT INTO website_article (id, updated_at, draft) VALUES (?, ?, ?)",
                id, Timestamp.from(clock.instant()), json.writeValueAsString(draft));
        return db.queryForObject(ENTRY + " WHERE id=?", this::entry, id);
    }

    private Entry lock(String id, long revision) {
        if (revision < 1) throw new AccountFailure(400, "INVALID_REVISION");
        var rows = db.query(ENTRY + " WHERE id=? FOR UPDATE", this::entry, id);
        if (rows.isEmpty()) throw new AccountFailure(404, "ARTICLE_NOT_FOUND");
        Entry current = rows.getFirst();
        if (current.revision() != revision) throw new AccountFailure(409, "ARTICLE_CONFLICT");
        return current;
    }

    @Transactional
    public Entry change(String token, String id, JsonNode body, Change change) {
        access.authorize(token);
        JsonNode revision = body.path("revision");
        if (!revision.isIntegralNumber() || !revision.canConvertToLong()) {
            throw new AccountFailure(400, "INVALID_REVISION");
        }
        Entry current = lock(id, revision.asLong());
        Timestamp now = Timestamp.from(clock.instant());
        if ((change == Change.UNPUBLISH || change == Change.DISCARD) && current.published() == null) {
            throw new AccountFailure(409, "ARTICLE_NOT_PUBLISHED");
        }
        switch (change) {
            case EDIT -> {
                ArticleContent draft = ArticleContent.draft(body.get("draft"), media);
                db.update(UPDATE + "draft=? WHERE id=?", now, json.writeValueAsString(draft), id);
            }
            case PUBLISH -> {
                current.draft().requireComplete(media);
                // Only a release advances the reader-visible version, even after an unpublish.
                db.update(UPDATE + "published=draft, published_at=?, published_revision=published_revision+1 WHERE id=?",
                        now, now, id);
            }
            case UNPUBLISH -> db.update(UPDATE + "published=NULL, published_at=NULL WHERE id=?", now, id);
            case DISCARD -> db.update(UPDATE + "draft=published WHERE id=?", now, id);
        }
        return db.queryForObject(ENTRY + " WHERE id=?", this::entry, id);
    }

    @Transactional
    public void delete(String token, String id, Long revision) {
        access.authorize(token);
        if (revision == null) throw new AccountFailure(400, "INVALID_REVISION");
        if (lock(id, revision).published() != null) throw new AccountFailure(409, "ARTICLE_PUBLISHED");
        db.update("DELETE FROM website_article WHERE id=?", id);
    }

    public List<Published> published() {
        return db.query("""
                SELECT id, published, published_at, published_revision FROM website_article
                WHERE published IS NOT NULL ORDER BY published_at DESC
                """ + SEED_ORDER, (row, index) -> {
            String id = row.getString("id");
            long revision = row.getLong("published_revision");
            ArticleContent story = json.readValue(row.getString("published"), ArticleContent.class);
            String image = story.image().startsWith("upload_")
                    ? "/api/website/articles/" + id + "/image?v=" + revision : story.image();
            return new Published(id, story.title(), story.topic(), story.summary(), image,
                    story.sections(), story.action(), row.getTimestamp("published_at").toInstant(), revision);
        });
    }

    public ResponseEntity<byte[]> image(String id, Long revision) throws IOException {
        if (revision == null || revision < 1) return ResponseEntity.notFound().build();
        var images = db.query("""
                SELECT published FROM website_article WHERE id=? AND published_revision=? AND published IS NOT NULL
                """, (row, index) -> json.readValue(row.getString(1), ArticleContent.class).image(), id, revision);
        if (images.isEmpty() || !images.getFirst().startsWith("upload_")) return ResponseEntity.notFound().build();
        return media.file(UUID.fromString(images.getFirst().substring("upload_".length())));
    }
}
