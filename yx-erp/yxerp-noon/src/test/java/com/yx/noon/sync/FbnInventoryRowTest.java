package com.yx.noon.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FbnInventoryRowTest {
    @Test void trimsPlatformSkuWithoutAlteringOtherFields() throws Exception {
        var row = FbnInventoryRow.from(new ObjectMapper().readTree("{\"partner_sku\":\" NM000028 \",\"sku\":\" N123 \",\"warehouse_code\":\"W1\",\"saleable\":0,\"non_saleable\":1,\"qty\":1}"), "AE");
        assertEquals("NM000028", row.partnerSku());
        assertEquals("N123", row.sku());
        assertEquals(1, row.nonSaleable());
    }
    private final ObjectMapper json = new ObjectMapper();
    @Test void invalidOrMissingNumbersCannotBecomeZero() throws Exception {
        assertThrows(IllegalStateException.class, () -> FbnInventoryRow.from(json.readTree("{\"saleable\":3,\"qty\":3}"), "AE"));
        assertThrows(IllegalStateException.class, () -> FbnInventoryRow.from(json.readTree("{\"saleable\":-1,\"non_saleable\":0,\"qty\":0}"), "AE"));
        assertEquals(0, FbnInventoryRow.from(json.readTree("{\"saleable\":0,\"non_saleable\":0,\"qty\":0}"), "AE").saleable());
    }
}
