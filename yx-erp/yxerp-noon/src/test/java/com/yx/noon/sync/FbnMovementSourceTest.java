package com.yx.noon.sync;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;

class FbnMovementSourceTest {
    private final LocalDate day=LocalDate.of(2026,10,8);
    private final FbnMovementSource source=new FbnMovementSource(null,null);
    private final String header="\uFEFFcountry_code,posted_date,warehouse_code,transaction_type,title,sku,partner_sku,item_nr,document_number,reason,quantity\r\n";
    private final String row="AE,2026-10-08,AUH01S,Lost and Found,\"Lamp, \"\"red\"\"\nbox\",Z1, NM000022 ,,,rr_extra_item,-27\r\n";

    @Test void preservesRepeatedRowsAndSignedMovements() throws Exception {
        var entries=source.parse(header+row+row,"AE",day,day,2);
        assertEquals(2,entries.size());
        assertEquals(-27,entries.get(0).quantity());
        assertEquals("NM000022",entries.get(0).get("partner_sku"));
        assertEquals("Lamp, \"red\"\nbox",entries.get(0).get("title"));
    }

    @Test void validatesScopeAndCompletenessBeforeReplacement() {
        assertThrows(IOException.class,()->source.parse(header+row,"SA",day,day,1));
        assertThrows(IOException.class,()->source.parse(header+row,"AE",day.minusDays(1),day.minusDays(1),1));
        assertThrows(IOException.class,()->source.parse(header+row,"AE",day,day,2));
        assertThrows(IOException.class,()->source.parse(header+row+"\"truncated","AE",day,day,1));
        assertThrows(IOException.class,()->source.parse("","AE",day,day,0));
    }

    @Test void emptyDayAndRecovery() throws Exception {
        assertTrue(source.parse(header,"AE",day,day,0).isEmpty());
        assertEquals(27,source.parse(header+row.replace("-27","27"),"AE",day,day,1).get(0).quantity());
    }
}
