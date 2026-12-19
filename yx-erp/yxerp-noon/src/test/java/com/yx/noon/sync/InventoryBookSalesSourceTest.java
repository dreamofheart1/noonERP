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

 @Test void countsOnlyDeliveredOfficialWarehouseSalesWithinSite() {
  var ds=new org.h2.jdbcx.JdbcDataSource();
  ds.setURL("jdbc:h2:mem:sales"+System.nanoTime()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
  var db=new JdbcTemplate(ds);
  db.execute("create table noon_sales_item(site_code varchar,item_nr varchar,partner_sku varchar,delivered_ts timestamp,status varchar,fulfillment_model varchar)");
  db.execute("create table noon_sales_time_basis(site_code varchar,item_nr varchar,delivered_basis varchar)");
  db.execute("""
      insert into noon_sales_item(site_code,item_nr,status,fulfillment_model) values
      ('AE','1','Delivered','Fulfilled by Noon (FBN)'),('AE','2','Delivered','Supermall'),
      ('AE','3','Shipped','Supermall'),('AE','4','CIR','Supermall'),
      ('AE','5','Delivered','Fulfilled by Partner (FBP)'),('SA','6','Delivered','Supermall'),
      ('AE','7','Delivered',' Supermall '),('AE','8','Processing','Supermall')
      """);
  db.execute("update noon_sales_item set partner_sku='SKU',delivered_ts='2026-12-12 08:00:00'");
  db.execute("insert into noon_sales_time_basis select site_code,item_nr,'EXPLICIT' from noon_sales_item");
  var source=new InventoryBookSalesSource(db,mock(SiteAuthGuard.class));
  assertEquals(List.of("1","2","7"),source.load("AE").events().stream().map(e->e.id()).sorted().toList());
  assertEquals(List.of("6"),source.load("SA").events().stream().map(e->e.id()).toList());
 }
}
