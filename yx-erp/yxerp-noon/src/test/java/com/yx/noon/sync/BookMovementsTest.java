package com.yx.noon.sync;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class BookMovementsTest {
    static Map<String,Object> row(String type,String item,String sku,int qty) {
        return Map.of("transaction_type",type,"item_nr",item,"partner",sku,"quantity",qty,"posted_date","2026-10-08");
    }

    @Test void shipmentReplacesDeliveryAndOnlyRealReturnsCreditStock() {
        var db=mock(JdbcTemplate.class);
        when(db.queryForList(anyString(),eq("AE"),eq("AE"),any(LocalDate.class))).thenReturn(List.of(
                row("Customer Shipment","A","S",-1),row("Customer Shipment","B","S",-1),
                row("Return Reinbound","B","S",1),row("Relabel","","S",-1),row("Relabel","","T",1)));
        var end=Instant.parse("2026-10-10T00:00:00Z");
        var events=new ArrayList<>(List.of(new InventoryBookReplay.Event("SALE","A","S",-1,end)));
        BookMovements.apply(db,"AE",null,end,events,new ArrayList<>());
        assertEquals(5,events.size());
        assertEquals(Map.of("S",-2,"T",1),InventoryBookReplay.calculate(Map.of(),null,end,events).quantities());
        var copy=List.copyOf(events);
        events.clear();
        BookMovements.apply(db,"AE",null,end.plusSeconds(900),events,new ArrayList<>());
        assertEquals(copy,events);
        events.clear();
        var issues=new ArrayList<String>();
        BookMovements.apply(db,"AE",Instant.parse("2026-10-08T06:00:00Z"),end,events,issues);
        assertTrue(events.isEmpty());
        assertFalse(issues.isEmpty());
    }
}
