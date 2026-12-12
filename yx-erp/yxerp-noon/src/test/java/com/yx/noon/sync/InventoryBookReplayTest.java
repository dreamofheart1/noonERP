package com.yx.noon.sync;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InventoryBookReplayTest {
    @Test void independentStartsAndDuplicateEvents() {
        Instant first = Instant.parse("2026-01-01T00:00:00Z"), second = Instant.parse("2026-01-02T00:00:00Z"), end = Instant.parse("2026-01-03T00:00:00Z");
        var receipt = new InventoryBookReplay.Event("ASN", "1", "SKU", 5, second);
        var sale = new InventoryBookReplay.Event("SALE", "1", "SKU", -2, end);
        var events = List.of(receipt, receipt, sale);
        assertEquals(13, InventoryBookReplay.calculate(Map.of("SKU", 10), first, end, events).quantities().get("SKU"));
        assertEquals(18, InventoryBookReplay.calculate(Map.of("SKU", 20), second, end, events).quantities().get("SKU"));
        assertEquals(3, InventoryBookReplay.calculate(Map.of(), null, end, events).quantities().get("SKU"));
    }
    @Test void rejectsConflictingDuplicate() {
        var first = new InventoryBookReplay.Event("ASN", "1", "SKU", 5, Instant.EPOCH);
        var conflict = new InventoryBookReplay.Event("ASN", "1", "SKU", 6, Instant.EPOCH);
        assertThrows(IllegalArgumentException.class, () -> InventoryBookReplay.calculate(Map.of(), null, Instant.now(), List.of(first, conflict)));
    }
    @Test void rejectsIncompleteEvent() {
        var event = new InventoryBookReplay.Event("SALE", "", "SKU", -1, Instant.EPOCH);
        assertThrows(IllegalArgumentException.class, () -> InventoryBookReplay.calculate(Map.of(), null, Instant.now(), List.of(event)));
    }
}
