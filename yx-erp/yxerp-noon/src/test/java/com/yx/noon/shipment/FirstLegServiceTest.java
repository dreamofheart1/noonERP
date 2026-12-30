package com.yx.noon.shipment;
import com.yx.framework.security.site.SiteAuthGuard;
import java.math.BigDecimal;
import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class FirstLegServiceTest {
 JdbcTemplate jdbc; FirstLegService service;
 @BeforeEach void init() {
  JdbcDataSource ds=new JdbcDataSource(); ds.setURL("jdbc:h2:mem:fl"+System.nanoTime()+";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"); jdbc=new JdbcTemplate(ds);
  jdbc.execute("CREATE TABLE pur_order(id BIGINT PRIMARY KEY,site_code VARCHAR(16),status VARCHAR(24),order_no VARCHAR(64))");
  jdbc.execute("CREATE TABLE md_sku(id BIGINT PRIMARY KEY,sku_code VARCHAR(64),name_en VARCHAR(128),image_url VARCHAR(512))");
  jdbc.execute("CREATE TABLE pur_order_item(id BIGINT PRIMARY KEY,pur_order_id BIGINT,sku_id BIGINT,qty_ordered INT,qty_received INT,unit_price DECIMAL(18,4),currency VARCHAR(3),fx_rate DECIMAL(18,8))");
  jdbc.update("INSERT INTO md_sku VALUES (10,'SKU10','商品一',NULL)");
  jdbc.update("INSERT INTO pur_order_item VALUES (100,1,10,6,2,12.5,'CNY',1)");
  jdbc.execute("CREATE TABLE log_first_leg(id BIGINT AUTO_INCREMENT PRIMARY KEY,shipment_no VARCHAR(64),site_code VARCHAR(16),status VARCHAR(16) DEFAULT 'DRAFT',freight_amount DECIMAL(18,4),currency VARCHAR(3),carrier VARCHAR(128),tracking_no VARCHAR(128),remark VARCHAR(512),created_by BIGINT,created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,shipped_at TIMESTAMP,arrived_at TIMESTAMP)");
  jdbc.execute("CREATE TABLE log_first_leg_po(first_leg_id BIGINT,po_id BIGINT UNIQUE,PRIMARY KEY(first_leg_id,po_id))");
  jdbc.execute("CREATE TABLE noon_m4_inventory_audit(biz_type VARCHAR(32),biz_id VARCHAR(64),action VARCHAR(32),detail VARCHAR(1024),operator_id BIGINT,created_at TIMESTAMP)");
  jdbc.update("INSERT INTO pur_order VALUES (1,'AE','CONFIRMED','PO1'),(2,'AE','RECEIVED','PO2'),(3,'SA','CONFIRMED','PO3'),(4,'AE','DRAFT','PO4')");
  jdbc.execute("CREATE TABLE log_first_leg_packing(first_leg_id BIGINT PRIMARY KEY,revision INT,boxes TEXT,updated_by BIGINT)");
  SiteAuthGuard guard=mock(SiteAuthGuard.class); when(guard.requireSite("AE")).thenReturn("AE"); when(guard.allowedSiteCodes()).thenReturn(List.of("AE")); when(guard.requireCurrentUserId()).thenReturn(1L); service=new FirstLegService(jdbc,guard);
 }
 FirstLegInput input(List<Long> ids){return new FirstLegInput("AE",ids,new BigDecimal("20.50"),"CNY","carrier","track",null);}
 @Test void multipleOrdersAndStateTransitions() {
  long id=service.create(input(List.of(1L,2L))); assertEquals(2,service.orders(id).size());
  assertEquals(1,((List<?>)service.detail(id).get("items")).size());
  assertThrows(IllegalArgumentException.class,()->service.transition(id,"arrive")); service.transition(id,"ship");service.transition(id,"arrive");
  assertEquals("ARRIVED",jdbc.queryForObject("SELECT status FROM log_first_leg WHERE id=?",String.class,id)); assertThrows(IllegalArgumentException.class,()->service.create(input(List.of(1L))));
 }
 @Test void rejectOtherSiteDraftAndDuplicateSelection() {
  assertThrows(IllegalArgumentException.class,()->service.create(input(List.of(3L)))); assertThrows(IllegalArgumentException.class,()->service.create(input(List.of(4L)))); assertThrows(IllegalArgumentException.class,()->service.create(input(List.of(1L,1L))));
  assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM log_first_leg",Integer.class));
 }
 @Test void cancelledDraftReleasesOrdersAndRecordsHistory() {
  long id=service.create(input(List.of(1L,2L))); service.transition(id,"cancel");
  assertEquals("CANCELLED",jdbc.queryForObject("SELECT status FROM log_first_leg WHERE id=?",String.class,id));
  assertTrue(jdbc.queryForObject("SELECT detail FROM noon_m4_inventory_audit WHERE biz_id=? AND action='CANCELLED'",String.class,String.valueOf(id)).contains("1, 2"));
  assertNotEquals(id,service.create(input(List.of(1L))));
 }
 @Test void canAddFreightAfterArrivalWithoutChangingOrdersOrState() {
  long id=service.create(input(List.of(1L,2L))); service.transition(id,"ship"); service.transition(id,"arrive");
  service.update(id,new FirstLegUpdateInput(new BigDecimal("75.25"),"AED","物流商","WAY123","账单已到"));
  assertEquals("ARRIVED",jdbc.queryForObject("SELECT status FROM log_first_leg WHERE id=?",String.class,id));
  assertEquals(2,service.orders(id).size());
  assertEquals(0,new BigDecimal("75.25").compareTo(jdbc.queryForObject("SELECT freight_amount FROM log_first_leg WHERE id=?",BigDecimal.class,id)));
  assertEquals("WAY123",jdbc.queryForObject("SELECT tracking_no FROM log_first_leg WHERE id=?",String.class,id));
  assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM noon_m4_inventory_audit WHERE biz_id=? AND action='UPDATE'",Integer.class,String.valueOf(id)));
  assertThrows(IllegalArgumentException.class,()->service.update(id,new FirstLegUpdateInput(new BigDecimal("-1"),"CNY",null,null,null)));
 }
 @Test void listSortsByCreationTimeThenIdDescending() {
  long first=service.create(input(List.of(1L))); long second=service.create(input(List.of(2L)));
  jdbc.update("UPDATE log_first_leg SET created_at=? WHERE id=?",java.sql.Timestamp.valueOf("2025-01-02 00:00:00"),first);
  jdbc.update("UPDATE log_first_leg SET created_at=? WHERE id=?",java.sql.Timestamp.valueOf("2025-01-01 00:00:00"),second);
  assertEquals(first,((Number)service.list("AE",0,1,null,null,null).rows().get(0).get("id")).longValue());
  assertEquals(2,service.list("AE",0,1,null,null,null).total());
  assertEquals(second,((Number)service.list("AE",1,1,null,null,null).rows().get(0).get("id")).longValue());
  jdbc.update("INSERT INTO log_first_leg(shipment_no,site_code,currency,created_by) VALUES('OTHER','SA','CNY',1)");
  assertEquals(2,service.list(null,0,10,null,null,null).total());
  assertEquals(2,service.list("AE",0,10,null,"track","DRAFT").total());
  assertEquals(0,service.list("AE",0,10,null,"missing",null).total());
 }

 @Test void splitAndMix() throws Exception {
  long id=service.create(input(List.of(1L)));
  jdbc.update("INSERT INTO pur_order_item VALUES (101,1,11,2,0,12,'CNY',1)");
  var a=new FirstLegService.Box("01",null,null,null,null,List.of(new FirstLegService.Allocation(100L,3)));
  var b=new FirstLegService.Box("02",null,null,null,null,List.of(new FirstLegService.Allocation(100L,3),new FirstLegService.Allocation(101L,2)));
  var plan=new FirstLegService.Packing(0,List.of(a,b));
  service.savePacking(id,plan);
  assertEquals(plan.boxes(),service.detail(id).get("boxes"));
  assertThrows(IllegalArgumentException.class,()->service.savePacking(id,plan));
  assertThrows(IllegalArgumentException.class,()->service.savePacking(id,new FirstLegService.Packing(1,List.of(a,a))));
  jdbc.update("UPDATE pur_order_item SET qty_ordered=5 WHERE id=100");
  assertThrows(IllegalArgumentException.class,()->service.savePacking(id,new FirstLegService.Packing(1,List.of(a,b))));
 }

 private FirstLegUpdateInput edit(List<Long> original, List<Long> next) {
  return new FirstLegUpdateInput(null,"CNY",null,null,null,next,original);
 }

 @Test void draftCanAddAndReleaseWholeOrdersOnly() {
  long id=service.create(input(List.of(1L)));
  assertEquals(1,service.availableOrders(id).size());
  for (var invalid : List.of(List.<Long>of(),List.of(1L,1L),List.of(3L),List.of(4L)))
   assertThrows(IllegalArgumentException.class,()->service.update(id,edit(List.of(1L),invalid)));
  service.update(id,edit(List.of(1L),List.of(2L,1L)));
  assertEquals(2,service.orders(id).size());
  assertThrows(IllegalArgumentException.class,()->service.update(id,edit(List.of(1L),List.of(2L))));
  service.update(id,edit(List.of(1L,2L),List.of(2L)));
  assertEquals(1,service.orders(id).size());
  service.create(input(List.of(1L)));
  assertThrows(IllegalArgumentException.class,()->service.update(id,edit(List.of(2L),List.of(1L,2L))));
  service.transition(id,"ship");
  assertThrows(IllegalArgumentException.class,()->service.update(id,edit(List.of(2L),List.of(2L))));
 }

 @Test void preventRemovalOfPackedOrder() throws Exception {
  long id=service.create(input(List.of(1L,2L)));
  var box=new FirstLegService.Box("A",null,null,null,null,List.of(new FirstLegService.Allocation(100L,1)));
  service.savePacking(id,new FirstLegService.Packing(0,List.of(box)));
  assertThrows(IllegalArgumentException.class,()->service.update(id,edit(List.of(1L,2L),List.of(2L))));
  assertEquals(2,service.orders(id).size());
  service.update(id,edit(List.of(1L,2L),List.of(1L)));
  assertEquals(List.of(box),service.detail(id).get("boxes"));
 }

 @Test void packingTemplateExpandsAndCountsMixedBoxesOnce() throws Exception {
  long id=service.create(input(List.of(1L)));
  jdbc.update("UPDATE pur_order_item SET qty_ordered=8 WHERE id=100");
  jdbc.update("INSERT INTO pur_order_item VALUES (101,1,10,16,0,2,'AED',2.5)");
  var boxes=new java.util.ArrayList<FirstLegService.Box>();
  for(int i=1;i<=8;i++) boxes.add(new FirstLegService.Box("0"+i,null,null,null,null,
      List.of(new FirstLegService.Allocation(100L,1),new FirstLegService.Allocation(101L,2))));
  service.savePacking(id,new FirstLegService.Packing(0,boxes));
  var bytes=PackingExcel.export(service.detail(id));
  try(var book=new org.apache.poi.hssf.usermodel.HSSFWorkbook(new java.io.ByteArrayInputStream(bytes))) {
   var sheet=book.getSheetAt(0);
   assertEquals("8-1",sheet.getRow(11).getCell(0).getStringCellValue());
   assertEquals("8-1",sheet.getRow(12).getCell(0).getStringCellValue());
   assertEquals("8-8",sheet.getRow(26).getCell(0).getStringCellValue());
   assertEquals("SKU10",sheet.getRow(26).getCell(6).getStringCellValue());
   assertEquals(5,sheet.getRow(12).getCell(8).getNumericCellValue());
   assertEquals(8,sheet.getRow(27).getCell(5).getNumericCellValue());
   assertEquals(24,sheet.getRow(27).getCell(7).getNumericCellValue());
   assertEquals(180,sheet.getRow(27).getCell(10).getNumericCellValue());
   assertTrue(sheet.getRow(29).getCell(0).getStringCellValue().startsWith("备注"));
  }
 }
}
