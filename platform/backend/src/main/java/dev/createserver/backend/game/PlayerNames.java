package dev.createserver.backend.game;

import dev.createserver.backend.account.AccountFailure;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class PlayerNames {
    private PlayerNames() {}

    // Provisioning and renaming share the same transaction lock, including on PostgreSQL.
    private static void lock(JdbcTemplate db) {
        db.queryForObject("SELECT id FROM minecraft_name_lock WHERE id=1 FOR UPDATE", Integer.class);
    }

    private static boolean taken(JdbcTemplate db, UUID owner, String name) {
        String key = name.toLowerCase(Locale.ROOT);
        return db.queryForObject("""
            SELECT COUNT(*) FROM minecraft_identity
            WHERE platform_user_id<>? AND LOWER(current_name)=?
            """, Long.class, owner, key) > 0 ||
            db.queryForObject("""
            SELECT COUNT(*) FROM account_credentials
            WHERE platform_user_id<>? AND username=?
            """, Long.class, owner, key) > 0;
    }

    public static String initial(JdbcTemplate db, UUID owner, String preferred) {
        lock(db);
        if (!taken(db, owner, preferred)) return preferred;
        String prefix = preferred.substring(0, Math.min(9, preferred.length()));
        for (int attempt = 0; attempt < 10; attempt++) {
            String name = prefix + "_" + UUID.randomUUID().toString().substring(0, 6);
            if (!taken(db, owner, name)) return name;
        }
        throw new AccountFailure(409, "NAME_TAKEN");
    }

    public static void reserve(JdbcTemplate db, UUID owner, String name) {
        lock(db);
        if (taken(db, owner, name)) throw new AccountFailure(409, "NAME_TAKEN");
    }
}
