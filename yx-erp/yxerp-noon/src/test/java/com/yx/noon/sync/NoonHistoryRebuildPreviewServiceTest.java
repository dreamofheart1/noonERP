package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoonHistoryRebuildPreviewServiceTest {
 @Test void excludesRejectedAndCancelledAndFlagsMissingDetails() {
  var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:historyPreview;MODE=MySQL;DB_CLOSE_DELAY=-1");var db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_asn_platform(id BIGINT,site_code VARCHAR(8),status VARCHAR(40),platform_asn_nr VARCHAR(50),items_json CLOB)");
  db.execute("CREATE TABLE noon_asn_inventory_confirmation(platform_asn_id BIGINT,confirmed_rows VARCHAR(1000))");
  db.update("INSERT INTO noon_asn_inventory_confirmation VALUES (1,?)", "[{\"partnerSku\":\"S1\",\"sku\":\"N1\",\"confirmed\":4}]");
  db.execute("CREATE TABLE noon_sales_item(site_code VARCHAR(8),status VARCHAR(30),fulfillment_model VARCHAR(50),partner_sku VARCHAR(50))");
  String detail="{\"declaredSinglePage\":true,\"declared\":[{\"partner_sku\":\"S1\",\"sku\":\"N1\",\"qty\":6}],\"received\":[{\"partner_sku\":\"S1\",\"sku\":\"N1\",\"id_partner_asn_received_line\":1,\"qty_received\":5,\"reject_reason_code\":null,\"reject_reasons\":[]},{\"partner_sku\":\"S1\",\"sku\":\"N1\",\"id_partner_asn_received_line\":2,\"qty_received\":1,\"reject_reason_code\":\"DAMAGED\",\"reject_reasons\":[]}] }";
  db.update("INSERT INTO noon_asn_platform VALUES (1,'AE','ASN_STATUS_INBOUNDED','A',?),(2,'AE','ASN_STATUS_INBOUNDED','B',NULL),(3,'AE','ASN_STATUS_CANCELED','C',?)",detail,detail);
  db.update("INSERT INTO noon_sales_item VALUES ('AE','Delivered','FBN','S1'),('AE','Cancelled','FBN','S1'),('AE','Delivered','FBP','S1')");
  var guard=mock(SiteAuthGuard.class);when(guard.requireSite("AE")).thenReturn("AE");var p=new NoonHistoryRebuildPreviewService(db,guard).preview("AE");
  assertEquals(2,p.asnCount());assertEquals(1,p.salesCount());assertEquals(1,p.issues().size());assertEquals(4,p.rows().get(0).received());assertEquals(3,p.rows().get(0).estimated());
 }
}
