package com.yx.noon.sync;

import com.yx.noon.asn.AsnItemRow;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class AsnReceiptMatcherTest {
    private AsnItemRow line(long id, String sku, int sent) {
        return new AsnItemRow(id, 9L, sku, "batch", sent, 0, 0, 4L, "child", "IN_TRANSIT", 1);
    }
    private AsnGrnClassifier.Item grn(int sent, int received, int rejected, boolean review) {
        return new AsnGrnClassifier.Item("SKU_1", "NOON1", sent, received, rejected, review, "数量异常");
    }
    @Test void mapsShortReceiptWithoutCountingRejectedAsAvailable() {
        var result = AsnReceiptMatcher.match(List.of(grn(7, 5, 2, false)), List.of(line(1, "SKU_1", 7)));
        assertEquals(5, result.get(0).received()); assertEquals(2, result.get(0).rejected());
    }
    @Test void refusesAmbiguousLotsAndAnomalies() {
        assertThrows(IllegalArgumentException.class, () -> AsnReceiptMatcher.match(List.of(grn(7, 1, 10, true)), List.of(line(1, "SKU_1", 7))));
        assertThrows(IllegalArgumentException.class, () -> AsnReceiptMatcher.match(List.of(grn(7, 5, 2, false)), List.of(line(1, "SKU_1", 7), line(2, "SKU_1", 7))));
        assertThrows(IllegalArgumentException.class, () -> AsnReceiptMatcher.match(List.of(grn(7, 5, 2, false)), List.of(line(1, "SKU_1", 6))));
    }
    @Test void reviewedChoiceRequiresExplicitDecisionAndNeverTruncatesOverage() {
        var exception=grn(7,1,10,true);
        assertEquals(1,AsnReceiptMatcher.matchReviewed(List.of(exception),List.of(line(1,"SKU_1",7)),java.util.Map.of("SKU_1","PLATFORM")).get(0).received());
        assertEquals(7,AsnReceiptMatcher.matchReviewed(List.of(exception),List.of(line(1,"SKU_1",7)),java.util.Map.of("SKU_1","SHIPPED")).get(0).received());
        assertThrows(IllegalArgumentException.class,()->AsnReceiptMatcher.matchReviewed(List.of(grn(7,8,0,true)),List.of(line(1,"SKU_1",7)),java.util.Map.of("SKU_1","PLATFORM")));
    }

    @Test void independentPlatformReceiptCanMatchAnAlreadyReceivedSystemAsn() {
        var received = new AsnItemRow(1L, 9L, "SKU_1", "batch", 7, 7, 0, 4L, "child", "OPEN", 1);
        assertEquals(5, AsnReceiptMatcher.matchIndependent(List.of(grn(7, 5, 2, false)), List.of(received), null).get(0).received());
        assertThrows(IllegalArgumentException.class, () -> AsnReceiptMatcher.match(List.of(grn(7, 5, 2, false)), List.of(received)));
    }
}
