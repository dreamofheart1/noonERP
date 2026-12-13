package com.yx.noon.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AsnGrnClassifierTest {
    private final ObjectMapper json=new ObjectMapper();
    @Test void separatesRejectedAndFlagsInconsistentTotals() throws Exception {
        var declared=json.readTree("[{\"partner_sku\":\"P\",\"sku\":\"N\",\"qty\":7}]");
        var grn=json.readTree("[{\"partner_sku\":\"P\",\"sku\":\"N\",\"qty_received\":1,\"id_partner_asn_received_line\":1,\"reject_reason_code\":null,\"reject_reasons\":[]},{\"partner_sku\":\"P\",\"sku\":\"N\",\"qty_received\":10,\"id_partner_asn_received_line\":2,\"reject_reason_code\":\"rr_damaged_packing\",\"reject_reasons\":[\"rr_damaged_packing\"]}]");
        var item=AsnGrnClassifier.classify(declared,grn).get(0);
        assertEquals(1,item.received()); assertEquals(10,item.rejected()); assertTrue(item.review());

        var bookItem = AsnGrnClassifier.classifyForInventoryBook(declared, grn).get(0);
        assertFalse(bookItem.review());
        assertEquals(1, bookItem.received());
        ((com.fasterxml.jackson.databind.node.ObjectNode) grn.get(0)).put("qty_received", 8);
        var overReceived = AsnGrnClassifier.classifyForInventoryBook(declared, grn).get(0);
        assertTrue(overReceived.review());
        assertEquals("正常实收数量超过申报，需核对", overReceived.note());
    }
    @Test void inventoryBookIncludesUnlistedRejectedItemButFlagsUnlistedAcceptedItem() throws Exception {
        var declared = json.readTree("""
                [{"partner_sku":"P","sku":"N","qty":40}]
                """);
        var received = json.readTree("""
                [{"partner_sku":"P","sku":"N","qty_received":40,"id_partner_asn_received_line":1,"reject_reason_code":null,"reject_reasons":[]},
                 {"partner_sku":"EXTRA","sku":"OTHER","qty_received":27,"id_partner_asn_received_line":2,"reject_reason_code":"rr_extra_item","reject_reasons":[]}]
                """);
        var rows = AsnGrnClassifier.classifyForInventoryBook(declared, received);
        assertEquals(2, rows.size());
        assertEquals(40, rows.get(0).received());
        assertEquals("EXTRA", rows.get(1).partnerSku());
        assertEquals(27, rows.get(1).rejected());
        var extra = (com.fasterxml.jackson.databind.node.ObjectNode) received.get(1);
        extra.putNull("reject_reason_code");
        assertThrows(IllegalArgumentException.class, () -> AsnGrnClassifier.classifyForInventoryBook(declared, received));
    }

    @Test void rejectsMissingOrDuplicateEvidence() throws Exception {
        var declared=json.readTree("[{\"partner_sku\":\"P\",\"sku\":\"N\",\"qty\":3}]");
        var missing=json.readTree("[{\"partner_sku\":\"P\",\"sku\":\"N\",\"qty_received\":3}]");
        assertThrows(IllegalArgumentException.class,()->AsnGrnClassifier.classify(declared,missing));
        assertThrows(IllegalArgumentException.class,()->AsnGrnClassifier.classify(declared,null));
    }
}
