package com.yx.noon.sync;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.yx.framework.security.site.SiteAuthGuard;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
class InventoryBookSalesSourceTest {
 @Test void translatesKnownBeijingTimeAndFlagsUnknown() {
  var db=mock(JdbcTemplate.class); var guard=mock(SiteAuthGuard.class);
  when(db.queryForList(anyString(),eq("AE"))).thenReturn(List.of(
   Map.of("item_nr","1","partner_sku","S","delivered_ts",Timestamp.valueOf("2026-01-01 08:00:00"),"delivered_basis","EXPLICIT"),
   Map.of("item_nr","2","partner_sku","S","delivered_ts",Timestamp.valueOf("2026-01-01 08:00:00"),"delivered_basis","UNKNOWN")));
  var result=new InventoryBookSalesSource(db,guard).load("AE");
  assertEquals(1,result.events().size());assertEquals(Instant.parse("2026-01-01T00:00:00Z"),result.events().get(0).occurredAt());
  assertEquals(-1,result.events().get(0).change());assertEquals(1,result.issues().size());verify(guard).requireSite("AE");
 }
}
