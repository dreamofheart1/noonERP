package com.yx.noon.sync;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.sales.*;
import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class NoonSalesAutoOrderServiceTest {
 JdbcTemplate db; SalesFlowService sales; NoonSalesAutoOrderService service;
 @BeforeEach void setup(){
  JdbcDataSource ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_sales_item(site_code VARCHAR,item_nr VARCHAR,status VARCHAR,partner_sku VARCHAR,order_ts TIMESTAMP,delivered_ts TIMESTAMP,fulfillment_model VARCHAR,price_amount DECIMAL(18,4),currency_code VARCHAR)");
  db.execute("CREATE TABLE noon_sales_link(site_code VARCHAR,item_nr VARCHAR,sal_order_id BIGINT,sal_order_item_id BIGINT,status VARCHAR,synced_at TIMESTAMP)");
  db.execute("CREATE TABLE noon_sales_time_basis(site_code VARCHAR,item_nr VARCHAR,order_basis VARCHAR,delivered_basis VARCHAR)");db.execute("CREATE TABLE noon_opening_proposal(site_code VARCHAR,partner_sku VARCHAR,status VARCHAR,snapshot_at TIMESTAMP)");db.execute("CREATE TABLE md_partner_sku(site_code VARCHAR,partner_sku VARCHAR,business_model VARCHAR,status VARCHAR,sku_id BIGINT)");db.execute("CREATE TABLE md_site(site_code VARCHAR,status VARCHAR,store_id BIGINT)");
  db.update("INSERT INTO noon_sales_item VALUES('AE','ITEM-1','delivered','P1',TIMESTAMP '2026-06-02 00:00:00',TIMESTAMP '2026-06-03 00:00:00','Fulfilled by Noon (FBN)',19.95,'AED')");db.update("INSERT INTO noon_sales_link(site_code,item_nr) VALUES('AE','ITEM-1')");db.update("INSERT INTO noon_sales_time_basis VALUES('AE','ITEM-1','SAMPLE_UTC','SAMPLE_UTC')");db.update("INSERT INTO noon_opening_proposal VALUES('AE','P1','CONFIRMED',TIMESTAMP '2026-06-01 00:00:00')");db.update("INSERT INTO md_partner_sku VALUES('AE','P1','noon','ACTIVE',3)");db.update("INSERT INTO md_site VALUES('AE','ACTIVE',4)");sales=mock(SalesFlowService.class);service=new NoonSalesAutoOrderService(db,mock(SiteAuthGuard.class),sales);
 }
 @Test void createsOneUnitFromActualItemAndKeepsItsIdentity(){
  when(sales.importOrder(any())).thenReturn(new SalesResult("R","ORDER_IMPORT","AE",false,10L,10L,11L,null,null,List.of(),null,null,null,null,"OK"));
  service.create("AE","ITEM-1");verify(sales).importOrder(argThat(i->i.qty()==1 && i.skuId()==3 && i.storeId()==4 && i.grossAmount().toPlainString().equals("19.9500") && i.sourceChannel().equals("NOON_SALES_ITEM") && i.orderNo().startsWith("NOONITEM-")));
  assertEquals(11L,db.queryForObject("SELECT sal_order_item_id FROM noon_sales_link WHERE item_nr='ITEM-1'",Long.class));service.create("AE","ITEM-1");verify(sales,times(1)).importOrder(any());
 }
 @Test void preOpeningAndUnknownAmountStayUnlinked(){db.update("UPDATE noon_sales_item SET order_ts=TIMESTAMP '2026-05-31 00:00:00'");assertThrows(IllegalArgumentException.class,()->service.create("AE","ITEM-1"));db.update("UPDATE noon_sales_item SET order_ts=TIMESTAMP '2026-06-02 00:00:00',price_amount=NULL");assertThrows(IllegalArgumentException.class,()->service.create("AE","ITEM-1"));verifyNoInteractions(sales);}
}
