package dev.createserver.blockledger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;

/** One connection per world. Reads and writes share a FIFO so each read sees all preceding events. */
final class LedgerStore implements AutoCloseable {
    private static final int CAPACITY = 32768;
    private static final int WRITE_BATCH = 512;
    private static final String FIELDS = """
            event_time, dimension, px, py, pz, actor, actor_id, kind,
            before_state, after_state, detail, operation_id""";
    private static final String SELECT = "SELECT entry_id, " + FIELDS + " FROM ledger WHERE dimension = ?";
    private static final String AREA = SELECT
            + " AND event_time >= ? AND px BETWEEN ? AND ? AND py BETWEEN ? AND ? AND pz BETWEEN ? AND ?";

    private interface Job {}
    private record Insert(Entry entry) implements Job {}
    private interface SqlTask<T> { T run(Connection db) throws SQLException; }
    private record Request<T>(SqlTask<T> task, CompletableFuture<T> result) implements Job {
        void execute(Connection db) throws SQLException {
            try {
                T value = task.run(db);
                db.commit();
                result.complete(value);
            } catch (SQLException | RuntimeException e) {
                result.completeExceptionally(e);
                // A failed command need not stop recording if the connection is still usable.
                db.rollback();
            }
        }
    }

    private final ArrayDeque<Job> queue = new ArrayDeque<>();
    private final Thread worker;
    private boolean closing;
    private Exception failure;

    LedgerStore(Path directory) throws IOException, SQLException {
        Files.createDirectories(directory);
        Path file = directory.toAbsolutePath().normalize().resolve("history");
        if (file.toString().contains(";")) throw new IOException("Недопустимый путь к журналу");
        String url = "jdbc:h2:file:" + file + ";DB_CLOSE_ON_EXIT=FALSE;WRITE_DELAY=0";
        Connection db = new org.h2.Driver().connect(url, new Properties());
        try (var schema = db.createStatement()) {
            schema.execute("""
                    CREATE TABLE IF NOT EXISTS ledger (
                        entry_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                        event_time BIGINT NOT NULL, dimension VARCHAR NOT NULL,
                        px INT NOT NULL, py INT NOT NULL, pz INT NOT NULL,
                        actor VARCHAR NOT NULL, actor_id VARCHAR NOT NULL, kind VARCHAR NOT NULL,
                        before_state VARCHAR NOT NULL, after_state VARCHAR NOT NULL,
                        detail VARCHAR NOT NULL, operation_id VARCHAR NOT NULL
                    )""");
            schema.execute("CREATE INDEX IF NOT EXISTS ledger_area ON ledger(dimension, px, pz, py, event_time)");
            schema.execute("CREATE INDEX IF NOT EXISTS ledger_expiry ON ledger(event_time)");
            schema.execute("CREATE INDEX IF NOT EXISTS ledger_ops ON ledger(operation_id, dimension)");
            db.setAutoCommit(false);
        } catch (SQLException | RuntimeException e) {
            db.close();
            throw e;
        }
        worker = Thread.ofPlatform().daemon().name("BlockLedger-IO").start(() -> process(db));
    }

    synchronized boolean healthy() {
        return !closing && failure == null;
    }

    // Reserve room for normal player activity while the worker is catching up.
    synchronized boolean canEdit() {
        return healthy() && queue.size() < CAPACITY - WRITE_BATCH;
    }

    CompletableFuture<Void> committed() {
        return submit(db -> null);
    }

    synchronized String status() {
        String state = failure != null ? "ошибка, запись остановлена (" + failure.getClass().getSimpleName() + ")"
                : closing ? "закрыт" : "работает";
        return "Журнал " + state + ", очередь " + queue.size() + "/" + CAPACITY;
    }

    synchronized boolean append(Entry entry) {
        if (!healthy()) return false;
        if (queue.size() == CAPACITY) {
            // An incomplete timeline must never be treated as safe for further rollbacks.
            fail(new IllegalStateException("Переполнение очереди BlockLedger"));
            return false;
        }
        queue.add(new Insert(entry));
        notifyAll();
        return true;
    }

    private synchronized <T> CompletableFuture<T> submit(SqlTask<T> task) {
        if (!healthy() || queue.size() == CAPACITY) {
            return CompletableFuture.failedFuture(new IllegalStateException(status(), failure));
        }
        var result = new CompletableFuture<T>();
        queue.add(new Request<>(task, result));
        notifyAll();
        return result;
    }

    private synchronized Job take() throws InterruptedException {
        while (queue.isEmpty() && healthy()) wait();
        return queue.poll();
    }

    private synchronized Entry nextInsert() {
        if (!(queue.peek() instanceof Insert insert)) return null;
        queue.remove();
        return insert.entry();
    }

    private synchronized void fail(Exception e) {
        if (failure == null) {
            failure = e;
            System.getLogger("BlockLedger").log(System.Logger.Level.ERROR, "Запись журнала остановлена", e);
        }
        notifyAll();
    }

    private void process(Connection db) {
        String sql = "INSERT INTO ledger (" + FIELDS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?)";
        try (db; var insert = db.prepareStatement(sql)) {
            Job job;
            while ((job = take()) != null) {
                if (job instanceof Request<?> request) {
                    request.execute(db);
                    continue;
                }
                Entry entry = ((Insert) job).entry();
                for (int count = 1; entry != null; count++) {
                    bind(insert, List.of(entry.time(), entry.dimension(), entry.x(), entry.y(), entry.z(),
                            entry.actor(), entry.uuid(), entry.action().name(), entry.before(), entry.after(),
                            entry.detail(), entry.batch()));
                    insert.addBatch();
                    if (count == WRITE_BATCH) break;
                    entry = nextInsert();
                }
                insert.executeBatch();
                db.commit();
            }
        } catch (Exception e) {
            fail(e);
            // fail() closed admission under the queue lock. Complete outstanding reads outside it.
            Job job;
            while ((job = discard()) != null) {
                if (job instanceof Request<?> request) request.result().completeExceptionally(e);
            }
        }
    }

    private synchronized Job discard() {
        return queue.poll();
    }

    @Override
    public void close() {
        synchronized (this) {
            closing = true;
            notifyAll();
        }
        if (Thread.currentThread() == worker) return;
        boolean interrupted = false;
        while (worker.isAlive()) {
            try {
                worker.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private static List<Object> area(Query q) {
        long r = q.radius();
        return new ArrayList<>(List.of(q.dimension(), q.since(),
                q.x() - r, q.x() + r, q.y() - r, q.y() + r, q.z() - r, q.z() + r));
    }

    CompletableFuture<List<Entry>> lookup(Query q, int pageSize) {
        return submit(db -> {
            var args = area(q);
            String sql = AREA;
            if (!q.user().isEmpty()) {
                sql += " AND (LOWER(actor) = LOWER(?) OR actor_id = ?)";
                args.add(q.user());
                args.add(q.user());
            }
            if (q.action() != null) {
                sql += " AND kind = ?";
                args.add(q.action().name());
            }
            if (!q.block().isEmpty()) {
                sql += " AND (before_state = ? OR LOCATE(?, before_state) = 1"
                        + " OR after_state = ? OR LOCATE(?, after_state) = 1)";
                args.addAll(List.of(q.block(), q.block() + "[", q.block(), q.block() + "["));
            }
            return select(db, sql, args, pageSize, (q.page() - 1L) * pageSize);
        });
    }

    CompletableFuture<List<Entry>> history(Query q, int limit) {
        // Keep intervening edits by other actors, even when the lookup filters would hide them.
        return submit(db -> select(db, AREA + " AND kind <> 'CONTAINER'", area(q), limit, 0));
    }

    CompletableFuture<List<Entry>> batch(String dimension, String batch, int limit) {
        // Even a later edit that put back the same state supersedes this rollback.
        String sql = SELECT + " AND operation_id = ? AND kind = 'ROLLBACK' AND NOT EXISTS (" + """
                SELECT 1 FROM ledger newer
                WHERE newer.dimension = ledger.dimension AND newer.px = ledger.px
                  AND newer.py = ledger.py AND newer.pz = ledger.pz
                  AND newer.entry_id > ledger.entry_id AND newer.kind <> 'CONTAINER'
                )""";
        return submit(db -> select(db, sql, List.of(dimension, batch), limit, 0));
    }

    CompletableFuture<Integer> purge(long beforeMillis) {
        return submit(db -> {
            try (var statement = db.prepareStatement("DELETE FROM ledger WHERE event_time < ?")) {
                statement.setLong(1, beforeMillis);
                return statement.executeUpdate();
            }
        });
    }

    private static void bind(PreparedStatement statement, List<?> values) throws SQLException {
        for (int i = 0; i < values.size(); i++) statement.setObject(i + 1, values.get(i));
    }

    private static List<Entry> select(Connection db, String sql, List<?> args, int limit, long offset)
            throws SQLException {
        try (var statement = db.prepareStatement(sql + " ORDER BY entry_id DESC LIMIT ? OFFSET ?")) {
            bind(statement, args);
            statement.setLong(args.size() + 1, limit + 1L);
            statement.setLong(args.size() + 2, offset);
            var entries = new ArrayList<Entry>();
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    entries.add(new Entry(rows.getLong(1), rows.getLong(2), rows.getString(3),
                            rows.getInt(4), rows.getInt(5), rows.getInt(6), rows.getString(7),
                            rows.getString(8), Action.valueOf(rows.getString(9)), rows.getString(10),
                            rows.getString(11), rows.getString(12), rows.getString(13)));
                }
            }
            return List.copyOf(entries);
        }
    }
}
