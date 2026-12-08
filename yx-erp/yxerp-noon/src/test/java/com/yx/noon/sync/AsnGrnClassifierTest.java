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
    }
    @Test void rejectsMissingOrDuplicateEvidence() throws Exception {
        var declared=json.readTree("[{\"partner_sku\":\"P\",\"sku\":\"N\",\"qty\":3}]");
        var missing=json.readTree("[{\"partner_sku\":\"P\",\"sku\":\"N\",\"qty_received\":3}]");
        assertThrows(IllegalArgumentException.class,()->AsnGrnClassifier.classify(declared,missing));
        assertThrows(IllegalArgumentException.class,()->AsnGrnClassifier.classify(declared,null));
    }
}
