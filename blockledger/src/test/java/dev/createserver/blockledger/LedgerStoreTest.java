package dev.createserver.blockledger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class LedgerStoreTest {
    private static final String WORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final String UUID = "14e33358-ea69-4af4-8481-3d3faca5d89d";
    private static final String OAK = "minecraft:oak_log";

    @TempDir Path directory;

    private static Entry event(String dimension, int x, long time, Action action, String batch) {
        return new Entry(0, time, dimension, x, 64, -3, "Alex", UUID, action,
                "minecraft:air", OAK + "[axis=x]", "Пример", batch);
    }

    private static Query nearby(String user, Action action, String block, int page) {
        return new Query(WORLD, 0, 64, -3, 5, 100, user, action, block, page);
    }

    @Test
    void filtersUseLiteralNamesIdsAndPropertiesAndIncludeBoundary() throws Exception {
        try (var store = new LedgerStore(directory)) {
            store.append(event(WORLD, 5, 100, Action.PLACE, ""));
            store.append(event(WORLD, -6, 100, Action.PLACE, ""));
            store.append(event(NETHER, 5, 100, Action.PLACE, ""));
            store.append(event(WORLD, 0, 99, Action.PLACE, ""));
            store.append(new Entry(0, 101, WORLD, -5, 64, -3, "Alex", UUID, Action.BREAK,
                    OAK + "[axis=z]", "minecraft:air", "", ""));
            store.append(new Entry(0, 102, WORLD, 0, 64, -3, "Alex", UUID, Action.PLACE,
                    "minecraft:air", "minecraft:oakXlog", "", ""));

            var found = store.lookup(nearby("aLeX", Action.PLACE, OAK, 1), 10).join();
            assertEquals(1, found.size());
            assertEquals("Пример", found.getFirst().detail());
            assertEquals(5, found.getFirst().x());
            assertEquals(List.of(-5, 5), store.lookup(nearby(UUID, null, OAK, 1), 10).join()
                    .stream().map(Entry::x).toList());
            assertTrue(store.lookup(nearby("' OR 1=1 --", null, "", 1), 10).join().isEmpty());
            assertTrue(store.lookup(nearby("", null, "minecraft:oak", 1), 10).join().isEmpty());
        }
    }

    @Test
    void fifoPagesIncludeOneExtraRowAndHistoryPreservesInterveningChanges() throws Exception {
        try (var store = new LedgerStore(directory)) {
            store.append(event(WORLD, 0, 100, Action.PLACE, ""));
            var first = store.lookup(nearby("", null, "", 1), 1);
            store.append(new Entry(0, 100, WORLD, 0, 64, -3, "Sam", "", Action.BREAK,
                    OAK + "[axis=x]", "minecraft:air", "", ""));
            store.append(event(WORLD, 0, 100, Action.CONTAINER, ""));
            store.append(event(WORLD, 0, 100, Action.ROLLBACK, "op"));

            assertEquals(1, first.join().size());
            assertEquals(3, store.lookup(nearby("", null, "", 1), 2).join().size());
            assertEquals(List.of(Action.BREAK, Action.PLACE), store.lookup(nearby("", null, "", 2), 2).join()
                    .stream().map(Entry::action).toList());
            var filtered = nearby("Alex", Action.PLACE, "minecraft:stone", 2);
            assertEquals(List.of(Action.ROLLBACK, Action.BREAK, Action.PLACE), store.history(filtered, 10).join()
                    .stream().map(Entry::action).toList());
            assertEquals(2, store.history(filtered, 1).join().size());
        }
    }

    @Test
    void restoreRejectsEverySupersededPositionEvenWhenCurrentStateMatches() throws Exception {
        try (var store = new LedgerStore(directory)) {
            for (int x = 0; x < 5; x++) store.append(event(WORLD, x, 100, Action.ROLLBACK, "op"));
            store.append(event(WORLD, 0, 100, Action.RESTORE, "op"));
            store.append(event(WORLD, 1, 100, Action.PLACE, ""));
            store.append(event(WORLD, 2, 100, Action.ROLLBACK, "another"));
            store.append(event(WORLD, 3, 100, Action.CONTAINER, ""));
            store.append(event(NETHER, 4, 100, Action.ROLLBACK, "op"));
            store.append(event(WORLD, 5, 100, Action.ROLLBACK, "op"));
            assertEquals(List.of(5, 4, 3), store.batch(WORLD, "op", 10).join().stream().map(Entry::x).toList());
            assertEquals(2, store.batch(WORLD, "op", 1).join().size());
        }
    }

    @Test
    void closeDrainsBatchesAndReopenPreservesIdsAndPurgeBoundary() throws Exception {
        var original = new LedgerStore(directory);
        try (original) {
            for (int t = 100; t < 1200; t++) assertTrue(original.append(event(WORLD, 0, t, Action.PLACE, "")));
        }
        Query all = nearby("", null, "", 1);
        assertFalse(original.healthy());
        assertFalse(original.append(event(WORLD, 0, 1200, Action.PLACE, "")));
        assertThrows(CompletionException.class, () -> original.lookup(all, 1).join());
        try (var reopened = new LedgerStore(directory)) {
            var entries = reopened.history(all, 1200).join();
            assertEquals(1100, entries.size());
            assertTrue(entries.getFirst().id() > entries.getLast().id());
            assertEquals(1099, reopened.purge(1199).join());
            assertEquals(List.of(entries.getFirst()), reopened.history(all, 1200).join());
        }
    }

    @Test
    void badReadDoesNotStopSubsequentWrites() throws Exception {
        try (var store = new LedgerStore(directory)) {
            assertThrows(CompletionException.class, () -> store.batch(WORLD, null, 10).join());
            assertTrue(store.append(event(WORLD, 0, 100, Action.PLACE, "")));
            assertEquals(1, store.history(nearby("", null, "", 1), 10).join().size());
            assertTrue(store.healthy());
        }
    }

    @Test
    void commitBarrierIncludesAllEarlierWrites() throws Exception {
        try (var store = new LedgerStore(directory)) {
            assertTrue(store.canEdit());
            assertTrue(store.append(event(WORLD, 0, 100, Action.BREAK, "")));
            store.committed().join();
            try (var db = new org.h2.Driver().connect("jdbc:h2:file:" + directory.resolve("history"), new Properties());
                 var sql = db.createStatement(); var rows = sql.executeQuery("SELECT COUNT(*) FROM ledger")) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
            }
        }
    }

    @Test
    void rejectedWriteStopsLoggingAndFailsWaitingReads() throws Exception {
        try (var store = new LedgerStore(directory)) {
            String url = "jdbc:h2:file:" + directory.resolve("history");
            try (var db = new org.h2.Driver().connect(url, new Properties()); var sql = db.createStatement()) {
                sql.execute("ALTER TABLE ledger ADD CONSTRAINT reject_insert CHECK (event_time < 0)");
            }
            assertTrue(store.append(event(WORLD, 0, 100, Action.PLACE, "")));
            assertThrows(CompletionException.class, () -> store.committed().join());
            assertThrows(CompletionException.class, () -> store.history(nearby("", null, "", 1), 10).join());
            assertFalse(store.canEdit());
            assertFalse(store.healthy());
            assertFalse(store.append(event(WORLD, 0, 101, Action.BREAK, "")));
        }
    }
}
