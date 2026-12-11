package com.yx.noon.sync;

import com.yx.noon.asn.*;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoonWarehousePostingServiceTest {
 @Test void postsToNoonWarehouseOnceWithoutChangingSystemWarehouse() {
  JdbcDataSource ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
  var db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_asn_platform(id BIGINT PRIMARY KEY)");db.update("INSERT INTO noon_asn_platform VALUES(1)");
  db.execute("CREATE TABLE md_warehouse(id BIGINT,site_code VARCHAR,status VARCHAR)");
  db.execute("CREATE TABLE noon_fbn_ledger_binding(site_code VARCHAR,system_warehouse_id BIGINT,noon_warehouse_id BIGINT)");
  db.execute("CREATE TABLE noon_fbn_receipt_posting(platform_asn_id BIGINT PRIMARY KEY,system_asn_id BIGINT,site_code VARCHAR,warehouse_id BIGINT,snapshot_hash VARCHAR,result_json VARCHAR)");
  db.execute("CREATE TABLE inv_batch(id BIGINT AUTO_INCREMENT PRIMARY KEY,batch_no VARCHAR,sku_id BIGINT,pur_order_item_id BIGINT,warehouse_id BIGINT,site_code VARCHAR,received_at TIMESTAMP,qty_in INT,qty_remaining INT,unit_cost DECIMAL(18,4),currency VARCHAR,fx_rate DECIMAL(18,8),source_type VARCHAR,status VARCHAR)");
  db.execute("CREATE TABLE inv_stock_ledger(sku_id BIGINT,warehouse_id BIGINT,site_code VARCHAR,qty_available INT,qty_in_transit INT,qty_reserved INT,qty_unsellable INT,PRIMARY KEY(sku_id,warehouse_id))");
  db.execute("CREATE TABLE inv_stock_move(move_no VARCHAR,sku_id BIGINT,warehouse_id BIGINT,batch_id BIGINT,change_type VARCHAR,qty_delta INT,ref_doc_type VARCHAR,ref_doc_no VARCHAR,created_at TIMESTAMP)");
  db.update("INSERT INTO md_warehouse VALUES (2,'AE','ACTIVE')");db.update("INSERT INTO noon_fbn_ledger_binding VALUES('AE',1,2)");
  db.update("INSERT INTO inv_stock_ledger VALUES(9,1,'AE',7,0,0,0)");
  db.update("INSERT INTO inv_batch(id,batch_no,sku_id,warehouse_id,site_code,qty_in,qty_remaining,unit_cost,currency,fx_rate,status) VALUES(4,'source',9,1,'AE',7,7,37,'CNY',1,'OPEN')");
  var asn=mock(AsnService.class);var detail=mock(AsnDetail.class);var head=mock(AsnRow.class);
  when(head.siteCode()).thenReturn("AE");when(head.asnNo()).thenReturn("A1");when(detail.head()).thenReturn(head);
  when(detail.items()).thenReturn(List.of(new AsnItemRow(3L,9L,"SKU_1","batch",7,7,0,4L,"child","OPEN",1)));when(asn.get(7L)).thenReturn(detail);
  var svc=new NoonWarehousePostingService(db,asn);var lines=List.of(new AsnReceiptMatcher.Match(3,"SKU_1",7,5,2));
  assertFalse(svc.post(1,7,"AE","hash",lines).replayed());assertTrue(svc.post(1,7,"AE","hash",lines).replayed());
  assertEquals(7,db.queryForObject("SELECT qty_available FROM inv_stock_ledger WHERE warehouse_id=1",Integer.class));
  assertEquals(5,db.queryForObject("SELECT qty_available FROM inv_stock_ledger WHERE warehouse_id=2",Integer.class));
  assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM inv_stock_move",Integer.class));
 }
}
