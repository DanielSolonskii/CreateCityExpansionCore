package dev.createserver.blockledger;

import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RollbackPlanTest {
    private static final Query ALEX = new Query("test", 0, 0, 0, 10, 0, "alex", null, "", 1);

    private Entry change(int x, String actor, Action action, String before, String after) {
        return new Entry(0, 0, "test", x, 0, 0, actor, "", action, before, after, "", "");
    }

    @Test
    void sameTickSequenceCollapsesAndNoOpsAreSkipped() {
        var plan = RollbackPlan.rollback(List.of(
                change(0, "Alex", Action.PLACE, "air", "dirt"),
                change(1, "Alex", Action.BREAK, "stone", "air"),
                change(0, "Alex", Action.BREAK, "oak_log[axis=x]", "air"),
                change(1, "Alex", Action.PLACE, "air", "stone")), ALEX);
        assertEquals(List.of(new RollbackPlan.Edit(new RollbackPlan.Position(0, 0, 0),
                "dirt", "oak_log[axis=x]")), plan.edits());
    }

    @Test
    void interveningActionsBlockEarlierEditsEvenIfTheyRestoredAnIdenticalState() {
        var plan = RollbackPlan.rollback(List.of(
                change(0, "Sam", Action.PLACE, "air", "stone"),
                change(0, "Sam", Action.BREAK, "stone", "air"),
                change(0, "Alex", Action.PLACE, "air", "stone"),
                change(1, "Alex", Action.ROLLBACK, "air", "stone"),
                change(1, "Alex", Action.BREAK, "stone", "air"),
                change(2, "Alex", Action.BREAK, "stone", "air"),
                change(2, "Sam", Action.PLACE, "air", "stone"),
                change(2, "Alex", Action.BREAK, "gold", "air")), ALEX);
        assertEquals(2, plan.conflicts());
        assertEquals(List.of(new RollbackPlan.Edit(new RollbackPlan.Position(2, 0, 0), "air", "stone")), plan.edits());
    }

    @Test
    void stopAtDiscontinuityAndRespectActionFilter() {
        var entries = List.of(change(0, "Alex", Action.PLACE, "air", "stone"),
                change(0, "Alex", Action.EXPLOSION, "gold", "water"));
        assertEquals("air", RollbackPlan.rollback(entries, ALEX).edits().getFirst().target());
        Query query = new Query("test", 0, 0, 0, 10, 0, "", Action.EXPLOSION, "", 1);
        assertTrue(RollbackPlan.rollback(entries, query).edits().isEmpty());
    }

    @Test
    void restoreInvertsOnlyAppliedRowsAndOversizedSelectionsFailEntirely() {
        var row = change(0, "Op", Action.ROLLBACK, "air", "stone");
        var restore = RollbackPlan.restore(List.of(row)).edits().getFirst();
        assertEquals("stone", restore.expected());
        assertEquals("air", restore.target());
        assertThrows(IllegalArgumentException.class, () ->
                RollbackPlan.rollback(Collections.nCopies(RollbackPlan.MAX_ROWS + 1, row), ALEX));
        var many = IntStream.rangeClosed(0, RollbackPlan.MAX_EDITS)
                .mapToObj(x -> change(x, "Alex", Action.BREAK, "stone", "air")).toList();
        assertThrows(IllegalArgumentException.class, () -> RollbackPlan.rollback(many, ALEX));
        assertThrows(IllegalArgumentException.class, () -> RollbackPlan.restore(many));
    }
}
