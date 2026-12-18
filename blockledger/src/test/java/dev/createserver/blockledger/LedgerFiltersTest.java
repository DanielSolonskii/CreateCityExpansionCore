package dev.createserver.blockledger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LedgerFiltersTest {
    private static Query parse(String args, boolean rollback) {
        return LedgerFilters.parse(args, "test:world", -30, 30, 0, 100000000L, rollback);
    }

    @Test
    void defaultsAndCombinedFilters() {
        assertEquals(new Query("test:world", -30, 30, 0, 10, 13600000L, "", null, "", 1), parse("", false));
        assertEquals(new Query("test:world", -30, 30, 0, 0, 94600000L, "Bob", Action.PLACE, "example:log", 3),
                parse(" u:Bob t:1h30m a:+block  r:0 b:example:log p:3 ", false));
        assertEquals("minecraft:stone", parse("i:stone r:5 t:3d", true).block());
        assertEquals(Action.BREAK, parse("a:-block t:1s r:100", true).action());
        assertEquals(694861000L, LedgerFilters.duration("1w1d1h1m1s"));
    }

    @Test
    void invalidInputNeverWidensRollback() {
        for (String invalid : new String[] {"", "r:1", "t:1s", "r:3 t:1h u:", "t:1s r:1 foo:2",
                "r:1 t:1s a:container", "r:1 t:1s a:rollback", "r:1 t:1s a:restore", "r:1 t:1s p:1",
                "r:5 r:9 t:3d", "r:1 t:1s i:stone b:stone", "r:-1 t:1s", "r:101 t:1s", "r:1 t:1s b:%"}) {
            assertThrows(IllegalArgumentException.class, () -> parse(invalid, true), invalid);
        }
        for (String invalid : new String[]{"", "123", "3d!", "-1m", "1d-1s", "1m5", "0s", "99999999999w", "3651d"}) {
            assertThrows(IllegalArgumentException.class, () -> LedgerFilters.duration(invalid), invalid);
        }
    }
}
