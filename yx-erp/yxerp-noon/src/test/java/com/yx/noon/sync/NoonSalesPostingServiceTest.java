package com.yx.noon.sync;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.sales.*;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class NoonSalesPostingServiceTest {
 JdbcTemplate db; SalesFlowService sales; NoonSalesPostingService service;
 @BeforeEach void setup(){JdbcDataSource ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_sales_item(site_code VARCHAR,item_nr VARCHAR,status VARCHAR,partner_sku VARCHAR,order_ts TIMESTAMP,delivered_ts TIMESTAMP,fulfillment_model VARCHAR)");db.execute("CREATE TABLE noon_sales_time_basis(site_code VARCHAR,item_nr VARCHAR,order_basis VARCHAR,delivered_basis VARCHAR)");db.execute("CREATE TABLE noon_opening_proposal(site_code VARCHAR,partner_sku VARCHAR,status VARCHAR,snapshot_at TIMESTAMP)");db.execute("CREATE TABLE noon_sales_link(site_code VARCHAR,item_nr VARCHAR,sal_order_id BIGINT,sal_order_item_id BIGINT,status VARCHAR,synced_at TIMESTAMP)");db.execute("CREATE TABLE sal_order(id BIGINT,site_code VARCHAR)");db.execute("CREATE TABLE sal_order_item(id BIGINT,sal_order_id BIGINT,sku_id BIGINT)");db.execute("CREATE TABLE md_partner_sku(site_code VARCHAR,partner_sku VARCHAR,business_model VARCHAR,status VARCHAR,sku_id BIGINT)");db.execute("CREATE TABLE noon_fbn_warehouse_binding(site_code VARCHAR,warehouse_id BIGINT)");
  db.update("INSERT INTO noon_sales_item VALUES('AE','ITEM-1','delivered','P1',TIMESTAMP '2026-06-02 00:00:00',TIMESTAMP '2026-06-03 00:00:00','Fulfilled by Noon (FBN)')");db.update("INSERT INTO noon_sales_time_basis VALUES('AE','ITEM-1','SAMPLE_UTC','SAMPLE_UTC')");db.update("INSERT INTO noon_opening_proposal VALUES('AE','P1','CONFIRMED',TIMESTAMP '2026-06-01 00:00:00')");db.update("INSERT INTO noon_sales_link(site_code,item_nr,sal_order_id,sal_order_item_id) VALUES('AE','ITEM-1',1,2)");db.update("INSERT INTO sal_order VALUES(1,'AE')");db.update("INSERT INTO sal_order_item VALUES(2,1,3)");db.update("INSERT INTO md_partner_sku VALUES('AE','P1','noon','ACTIVE',3)");db.update("INSERT INTO noon_fbn_warehouse_binding VALUES('AE',4)");sales=mock(SalesFlowService.class);service=new NoonSalesPostingService(db,mock(SiteAuthGuard.class),sales);}
 @Test void deliveredItemPostsOneUnit(){service.post("AE","ITEM-1");verify(sales).deliverOrder(argThat(i->i.qty()==1 && i.salOrderItemId()==2 && i.warehouseId()==4 && i.requestId().startsWith("NSALE_")));assertEquals("POSTED",db.queryForObject("SELECT status FROM noon_sales_link",String.class));}
 @Test void wrongStatusOrMappingDoesNotPost(){db.update("UPDATE noon_sales_item SET status='shipped'");assertThrows(IllegalArgumentException.class,()->service.post("AE","ITEM-1"));db.update("UPDATE noon_sales_item SET status='delivered'");db.update("UPDATE md_partner_sku SET sku_id=8");assertThrows(IllegalArgumentException.class,()->service.post("AE","ITEM-1"));verifyNoInteractions(sales);}
 @Test void beforeOpeningOrUnknownTimeDoesNotPost(){
  db.update("UPDATE noon_sales_item SET order_ts=TIMESTAMP '2026-05-31 23:59:59'");assertThrows(IllegalArgumentException.class,()->service.post("AE","ITEM-1"));
  db.update("UPDATE noon_sales_item SET order_ts=TIMESTAMP '2026-06-02 00:00:00'");db.update("UPDATE noon_sales_time_basis SET delivered_basis='UNKNOWN'");assertThrows(IllegalArgumentException.class,()->service.post("AE","ITEM-1"));verifyNoInteractions(sales);
 }

}
