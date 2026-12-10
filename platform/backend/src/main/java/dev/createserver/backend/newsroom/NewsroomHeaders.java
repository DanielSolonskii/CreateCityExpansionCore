package dev.createserver.backend.newsroom;

import dev.createserver.backend.account.RateLimits;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(-90)
public class NewsroomHeaders extends OncePerRequestFilter {
   private final RateLimits limits;

   public NewsroomHeaders(RateLimits limits) {
      this.limits = limits;
   }

   protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
      String path = request.getServletPath();
      if (path.equals("/newsroom") || path.startsWith("/newsroom/") || path.startsWith("/api/newsroom/")) {
         response.setHeader("Cache-Control", "no-store");
         response.setHeader("Referrer-Policy", "no-referrer");
         response.setHeader("X-Content-Type-Options", "nosniff");
         response.setHeader("X-Frame-Options", "DENY");
         response.setHeader(
            "Content-Security-Policy",
            "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"
         );
         if (path.startsWith("/api/newsroom/")
            && !this.limits
               .allow(
                  "newsroom:ip:" + request.getRemoteAddr() + ":" + (path.equals("/api/newsroom/session") ? "session" : "api"),
                  path.equals("/api/newsroom/session") ? 30 : 180,
                  Duration.ofMinutes(path.equals("/api/newsroom/session") ? 5L : 1L)
               )) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType("application/json");
            response.getWriter().write("{\"code\":\"NEWSROOM_LIMIT\"}");
            return;
         }

         if (path.equals("/api/newsroom/media") && request.getContentLengthLong() > 8388608L) {
            response.setStatus(413);
            response.setContentType("application/json");
            response.getWriter().write("{\"code\":\"IMAGE_TOO_LARGE\"}");
            return;
         }
      }

      chain.doFilter(request, response);
   }
}
