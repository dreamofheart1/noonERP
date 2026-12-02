package com.yx.noon.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FbnInventoryRowTest {
    private final ObjectMapper json = new ObjectMapper();
    @Test void invalidOrMissingNumbersCannotBecomeZero() throws Exception {
        assertThrows(IllegalStateException.class, () -> FbnInventoryRow.from(json.readTree("{\"saleable\":3,\"qty\":3}"), "AE"));
        assertThrows(IllegalStateException.class, () -> FbnInventoryRow.from(json.readTree("{\"saleable\":-1,\"non_saleable\":0,\"qty\":0}"), "AE"));
        assertEquals(0, FbnInventoryRow.from(json.readTree("{\"saleable\":0,\"non_saleable\":0,\"qty\":0}"), "AE").saleable());
    }
}
