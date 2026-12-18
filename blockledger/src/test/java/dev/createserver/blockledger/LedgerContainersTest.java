package dev.createserver.blockledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LedgerContainersTest {
    @Test
    void swappingAndTakingItemsUsesSignedTotalsByItemId() {
        var changes = new ArrayList<String>();
        LedgerContainers.changes(Map.of("minecraft:dirt", 64L), Map.of("mod:ingot", 9L), changes::add);
        LedgerContainers.changes(Map.of("mod:ingot", 9L), Map.of("mod:ingot", 2L), changes::add);
        assertEquals(List.of("добавлено 9 × mod:ingot", "взято 64 × minecraft:dirt", "взято 7 × mod:ingot"), changes);
    }

    @Test
    void movingItemsInsideContainerOrAutomatingBetweenClicksIsNotAnItemTransfer() {
        var changes = new ArrayList<String>();
        LedgerContainers.changes(Map.of("a", 9L), Map.of("a", 9L), changes::add);
        LedgerContainers.changes(Map.of("a", 8L), Map.of("a", 8L), changes::add);
        assertTrue(changes.isEmpty());
    }
}
