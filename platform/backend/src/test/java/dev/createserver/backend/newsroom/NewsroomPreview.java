package dev.createserver.backend.newsroom;

import dev.createserver.backend.BackendApplication;
import dev.createserver.backend.account.AccountFailure;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.context.support.StandardServletEnvironment;

/**
 * Explicit test runtime only. See platform/website/tests/newsroom-preview.gradle.
 * No component stereotype: this source must never be picked up by component scanning.
 */
public final class NewsroomPreview {
    private static final long EDITOR = 910000000001L;
    private static final Set<String> HOSTS = Set.of("127.0.0.1:4188", "localhost:4188");

    public static void main(String[] args) throws IOException {
        Path website = Path.of("../website/public").toRealPath();
        Path media = Files.createTempDirectory("recreated-newsroom-preview-");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                FileSystemUtils.deleteRecursively(media);
            } catch (IOException e) {
                System.err.println("Could not remove temporary preview images in " + media);
            }
        }));

        // Use the packaged application config, never developer DB, bot or game settings.
        var env = new StandardServletEnvironment();
        var sources = env.getPropertySources();
        sources.remove("systemEnvironment");
        sources.remove("systemProperties");
        sources.addFirst(new MapPropertySource("preview", previewProperties(website, media)));
        var app = new SpringApplication(BackendApplication.class, NewsroomPreview.class);
        app.setEnvironment(env);
        app.setAddCommandLineProperties(false);
        app.run();
    }

    private static Map<String, Object> previewProperties(Path website, Path media) {
        return Map.ofEntries(
            Map.entry("spring.config.location", "classpath:/application.yaml"),
            Map.entry("spring.profiles.active", "test"),
            Map.entry("server.address", "127.0.0.1"),
            Map.entry("server.port", "4188"),
            Map.entry("server.forward-headers-strategy", "none"),
            Map.entry("spring.datasource.url", "jdbc:h2:mem:newsroom;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"),
            Map.entry("spring.datasource.driver-class-name", "org.h2.Driver"),
            Map.entry("spring.datasource.username", "sa"),
            Map.entry("spring.datasource.password", ""),
            Map.entry("spring.flyway.locations", "classpath:h2-migrations"),
            Map.entry("spring.web.resources.static-locations", "classpath:/static/," + website.toUri()),
            Map.entry("REPORT_ADMIN_TELEGRAM_IDS", Long.toString(EDITOR)),
            Map.entry("COMPANION_MEDIA_DIR", media.toString())
        );
    }

    @Bean
    ApplicationRunner seedPreview(JdbcTemplate db) {
        return args -> {
            UUID id = UUID.randomUUID();
            Timestamp now = Timestamp.from(Instant.now());
            db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)", id, now, now);
            db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(?,?,?)",
                    EDITOR, id, now);
            System.out.println("Local editor (temporary data): http://127.0.0.1:4188/preview");
        };
    }

    @Bean
    FilterRegistrationBean<Filter> previewFilter(ObjectProvider<NewsroomAccess> access) {
        var registration = new FilterRegistrationBean<Filter>((req, res, chain) -> {
            var request = (HttpServletRequest) req;
            var response = (HttpServletResponse) res;
            String host = request.getHeader("Host");
            String origin = request.getHeader("Origin");
            if (!"127.0.0.1".equals(request.getRemoteAddr()) || host == null || !HOSTS.contains(host)
                    || (origin != null && !origin.equals("http://" + host))) {
                response.setStatus(403);
                return;
            }

            String path = request.getServletPath();
            boolean read = "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
            if (path.equals("/preview") && "GET".equals(request.getMethod())) {
                response.setHeader("Cache-Control", "no-store");
                response.setHeader("Referrer-Policy", "no-referrer");
                try {
                    // A fresh one-time ticket. The actual editor must still exchange it for a session.
                    String ticket = URI.create(access.getObject().link(EDITOR).url()).getRawFragment();
                    response.setStatus(302);
                    response.setHeader("Location", "/newsroom/?tab=articles#" + ticket);
                } catch (AccountFailure failure) {
                    response.sendError(failure.status());
                }
                return;
            }
            if (!path.startsWith("/api/newsroom/")) {
                boolean publicFeed = path.equals("/api/website/articles") || path.equals("/api/launcher/news")
                        || path.matches("/api/(website/articles|launcher/news)/[a-z0-9-]+/image");
                if (!read || (path.startsWith("/api/") && !publicFeed)) {
                    response.setStatus(404);
                    return;
                }
                response.setHeader("Content-Security-Policy", "default-src 'self'; img-src 'self' blob: data:; "
                        + "style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; form-action 'self'; base-uri 'none'");
            }
            chain.doFilter(req, res);
        });
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
