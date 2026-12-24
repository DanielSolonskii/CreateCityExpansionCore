package dev.createserver.backend.api;

import dev.createserver.backend.account.RateLimits;
import dev.createserver.backend.account.ReferralSource;
import dev.createserver.backend.account.ReferralVisits;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public record ReferralController(ReferralVisits visits, RateLimits limits) {
    public record Visit(String referral, UUID visitId) {
        public Visit(String referral) { this(referral, null); }
    }

    @PostMapping("/api/website/referrals")
    public ResponseEntity<Void> visit(@RequestBody Visit visit, HttpServletRequest request) {
        String source = ReferralSource.normalize(visit.referral());
        if (source == null) return ResponseEntity.badRequest().build();
        if (!limits.allow("referral:" + request.getRemoteAddr(), 120, Duration.ofMinutes(1))) {
            return ResponseEntity.status(429).build();
        }
        visits.recordVisit(source, visit.visitId());
        return ResponseEntity.noContent().build();
    }
}
