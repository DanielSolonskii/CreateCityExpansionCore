package dev.createserver.backend.account;

import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public record ReferralVisits(JdbcTemplate db) {
    public void recordVisit(String source, UUID visitId) {
        // The V27 unique constraint serializes retries. Legacy NULL IDs remain distinct.
        db.update("INSERT INTO referral_visit (referral, visit_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
                source, visitId);
    }

    public void recordPending(String referral, Object visitId) {
        String source = ReferralSource.normalize(referral);
        if (source == null || !(visitId instanceof String id) || id.length() != 36) return;
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException invalid) {
            return;
        }
        if (!uuid.toString().equalsIgnoreCase(id) || uuid.version() != 4 || uuid.variant() != 2) return;
        try {
            recordVisit(source, uuid);
        } catch (DataAccessException unavailable) {
            // Registration is already committed. The site keeps the pending ID for retry.
        }
    }
}
