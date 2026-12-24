package dev.createserver.backend.report;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class ReportThreads {
    private final long bugs, players, other;

    ReportThreads(@Value("${REPORT_THREAD_BUG:829}") long bugs,
                  @Value("${REPORT_THREAD_PLAYER:1647}") long players,
                  @Value("${REPORT_THREAD_OTHER:1649}") long other) {
        if (bugs != 0 || players != 0 || other != 0) {
            if (bugs <= 0 || players <= 0 || other <= 0 || bugs == players || players == other || bugs == other)
                throw new IllegalArgumentException("Configure three distinct positive REPORT_THREAD_* IDs");
        }
        this.bugs = bugs;
        this.players = players;
        this.other = other;
    }

    // Only game reports carry the form prefix. Telegram and support retain their destination.
    long resolve(long fallback, String gameText) {
        if (bugs == 0 || gameText == null) return fallback;
        if (gameText.startsWith("[Баг] ")) return bugs;
        if (gameText.startsWith("[Жалоба на игрока] ")) return players;
        return other;
    }
}
