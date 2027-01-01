package dev.createserver.backend.newsroom;

import dev.createserver.backend.account.AccountFailure;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
public class ArticleController {
    private static final String DESK = "/api/newsroom/articles";
    private static final String SITE = "/api/website/articles";
    private final ArticleService articles;

    public ArticleController(ArticleService articles) {
        this.articles = articles;
    }

    private static String token(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) throw new AccountFailure(401, "NEWSROOM_SESSION_EXPIRED");
        return header.substring(7);
    }

    @GetMapping(DESK)
    public List<ArticleService.Entry> list(HttpServletRequest request) {
        return articles.list(token(request));
    }

    @PostMapping(DESK)
    public ArticleService.Entry create(HttpServletRequest request, @RequestBody JsonNode body) {
        return articles.create(token(request), body);
    }

    @PutMapping(DESK + "/{id}")
    public ArticleService.Entry edit(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return articles.change(token(request), id, body, ArticleService.Change.EDIT);
    }

    @PostMapping(DESK + "/{id}/publish")
    public ArticleService.Entry publish(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return articles.change(token(request), id, body, ArticleService.Change.PUBLISH);
    }

    @PostMapping(DESK + "/{id}/unpublish")
    public ArticleService.Entry unpublish(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return articles.change(token(request), id, body, ArticleService.Change.UNPUBLISH);
    }

    @PostMapping(DESK + "/{id}/discard")
    public ArticleService.Entry discard(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return articles.change(token(request), id, body, ArticleService.Change.DISCARD);
    }

    @DeleteMapping(DESK + "/{id}")
    public ResponseEntity<Void> delete(HttpServletRequest request, @PathVariable String id,
                                       @RequestParam(required = false) Long revision) {
        articles.delete(token(request), id, revision);
        return ResponseEntity.noContent().build();
    }

    @GetMapping(SITE)
    public List<ArticleService.Published> published() {
        return articles.published();
    }

    @GetMapping(SITE + "/{id}/image")
    public ResponseEntity<byte[]> image(@PathVariable String id, @RequestParam(name = "v", required = false) Long version)
            throws IOException {
        return articles.image(id, version);
    }

    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Map<String, String>> failure(AccountFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", failure.getMessage()));
    }

    @ExceptionHandler(IOException.class)
    public ResponseEntity<Map<String, String>> mediaUnavailable() {
        return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).body(Map.of("code", "MEDIA_UNAVAILABLE"));
    }
}
