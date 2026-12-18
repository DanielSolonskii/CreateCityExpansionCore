package dev.createserver.blockledger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/** Input is newest first, from one dimension. Never jump over unrelated edits at a position. */
record RollbackPlan(List<Edit> edits, int conflicts) {
    static final int MAX_ROWS = 30_000;
    static final int MAX_EDITS = 4096;

    record Position(int x, int y, int z) {
        static Position of(Entry row) {
            return new Position(row.x(), row.y(), row.z());
        }
    }

    record Edit(Position pos, String expected, String target) {}

    static RollbackPlan rollback(List<Entry> history, Query query) {
        if (history.size() > MAX_ROWS) throw new IllegalArgumentException("Слишком много событий. Уменьшите время или радиус.");
        var edits = new LinkedHashMap<Position, Edit>();
        var closed = new HashSet<Position>();
        var conflicts = new HashSet<Position>();
        for (Entry row : history) {
            if (!row.action().changesBlock()) continue;
            var pos = Position.of(row);
            boolean matches = row.action().reversible() && query.matches(row);
            Edit current = edits.get(pos);
            if (!matches || closed.contains(pos) || current != null && !current.target.equals(row.after())) {
                closed.add(pos);
                if (matches && current == null) conflicts.add(pos);
                continue;
            }
            String expected = current == null ? row.after() : current.expected;
            edits.put(pos, new Edit(pos, expected, row.before()));
        }
        var changes = new ArrayList<>(edits.values());
        changes.removeIf(edit -> edit.expected.equals(edit.target));
        return checked(changes, conflicts.size());
    }

    static RollbackPlan restore(List<Entry> batch) {
        var edits = batch.stream().map(row -> new Edit(Position.of(row), row.after(), row.before())).toList();
        return checked(edits, 0);
    }

    private static RollbackPlan checked(List<Edit> edits, int conflicts) {
        if (edits.size() > MAX_EDITS) {
            throw new IllegalArgumentException("Лимит одной операции — " + MAX_EDITS + " блоков. Сузьте выборку.");
        }
        return new RollbackPlan(List.copyOf(edits), conflicts);
    }
}
