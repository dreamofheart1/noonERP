package com.yx.noon.sync;
import com.yx.framework.security.site.SiteAuthGuard;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AsnInventoryConfirmationEditTest {
 @Test void editsConfirmedQuantityAndRejectsStaleEdits() throws Exception {
  var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:asnedit;MODE=MySQL;DB_CLOSE_DELAY=-1");var db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_asn_platform(id BIGINT,site_code VARCHAR,platform_asn_nr VARCHAR,status VARCHAR,expected_qty INT,qty_received INT,items_json VARCHAR)");
  db.execute("CREATE TABLE noon_asn_inventory_confirmation(platform_asn_id BIGINT PRIMARY KEY,confirmed_rows VARCHAR,confirmed_by BIGINT,confirmed_at TIMESTAMP,receipt_snapshot VARCHAR)");
  db.update("INSERT INTO noon_asn_platform VALUES(1,'AE','A','ASN_STATUS_INBOUNDED',3,3,'{}')");
  db.update("INSERT INTO noon_asn_inventory_confirmation VALUES(1,?,1,CURRENT_TIMESTAMP,?)","[{\"partnerSku\":\"S\",\"sku\":\"N\",\"declared\":3,\"received\":3,\"confirmed\":1}]", "{\"declaredSinglePage\":true,\"declared\":[{\"partner_sku\":\"S\",\"sku\":\"N\",\"qty\":3}],\"received\":[{\"partner_sku\":\"S\",\"sku\":\"N\",\"qty_received\":3,\"id_partner_asn_received_line\":1,\"reject_reason_code\":null,\"reject_reasons\":[]},{\"partner_sku\":\"EXTRA\",\"sku\":\"N2\",\"qty_received\":27,\"id_partner_asn_received_line\":2,\"reject_reason_code\":\"wrong\",\"reject_reasons\":[]}]}");
  var guard=mock(SiteAuthGuard.class);when(guard.requireSite("AE")).thenReturn("AE");when(guard.requireCurrentUserId()).thenReturn(1L);
  var svc=new AsnInventoryConfirmation(db,guard);var before=svc.detail("AE","A");
  assertEquals(2,before.lines().size()); assertEquals(0,before.lines().get(1).confirmed());
  var req=new AsnInventoryConfirmation.Request("AE","A",before.evidence(),List.of(new AsnInventoryConfirmation.Line("S","N",3,3,4),new AsnInventoryConfirmation.Line("EXTRA","N2",0,0,27)),false);
  svc.confirm(req);assertEquals(4,svc.detail("AE","A").lines().get(0).confirmed());assertEquals(27,svc.detail("AE","A").lines().get(1).confirmed());
  assertThrows(IllegalArgumentException.class,()->svc.confirm(req));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM noon_asn_inventory_confirmation",Integer.class));
 }
 @Test void saConfirmationUsesSaRecordAndAllowsEdits() throws Exception {
  var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:asnsa;MODE=MySQL;DB_CLOSE_DELAY=-1");var db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_asn_platform(id BIGINT,site_code VARCHAR,platform_asn_nr VARCHAR,status VARCHAR,expected_qty INT,qty_received INT,items_json VARCHAR)");
  db.execute("CREATE TABLE noon_asn_inventory_confirmation(platform_asn_id BIGINT PRIMARY KEY,confirmed_rows VARCHAR,confirmed_by BIGINT,confirmed_at TIMESTAMP,receipt_snapshot VARCHAR)");
  String doc="{\"declaredSinglePage\":true,\"declared\":[{\"partner_sku\":\"S\",\"sku\":\"N\",\"qty\":3}],\"received\":[{\"partner_sku\":\"S\",\"sku\":\"N\",\"qty_received\":3,\"id_partner_asn_received_line\":1,\"reject_reason_code\":null,\"reject_reasons\":[]}]}";
  db.update("INSERT INTO noon_asn_platform VALUES(1,'SA','A','ASN_STATUS_INBOUNDED',3,3,?),(2,'AE','A','ASN_STATUS_INBOUNDED',3,3,?)",doc,doc);
  var guard=mock(SiteAuthGuard.class);when(guard.requireCurrentUserId()).thenReturn(1L);var service=new AsnInventoryConfirmation(db,guard);var detail=service.detail("SA","A");
  service.confirm(new AsnInventoryConfirmation.Request("SA","A",detail.evidence(),List.of(new AsnInventoryConfirmation.Line("S","N",3,3,2)),false));
  assertTrue(service.detail("SA","A").confirmed()); assertFalse(service.detail("AE","A").confirmed());
  assertEquals(2,service.detail("SA","A").lines().get(0).confirmed()); verify(guard,atLeastOnce()).requireSite("SA");
 }
 @Test void unidentifiedRejectionIsOnlyExcludedFromManualLines() throws Exception {
  var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:unidentified;MODE=MySQL;DB_CLOSE_DELAY=-1");var db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_asn_platform(id BIGINT,site_code VARCHAR,platform_asn_nr VARCHAR,status VARCHAR,expected_qty INT,qty_received INT,items_json VARCHAR)");
  db.execute("CREATE TABLE noon_asn_inventory_confirmation(platform_asn_id BIGINT PRIMARY KEY,confirmed_rows VARCHAR,confirmed_by BIGINT,confirmed_at TIMESTAMP,receipt_snapshot VARCHAR)");
  String doc="""
   {"declaredSinglePage":true,"declared":[{"partner_sku":"S","sku":"N","qty":40}],"received":[
   {"partner_sku":"S","sku":"N","qty_received":40,"id_partner_asn_received_line":1,"reject_reason_code":null,"reject_reasons":[]},
   {"partner_sku":null,"sku":null,"qty_received":3,"id_partner_asn_received_line":2,"reject_reason_code":"rr_unidentified_nonscannable","reject_reasons":["rr_unidentified_nonscannable"]}]}
   """;
  db.update("INSERT INTO noon_asn_platform VALUES(1,'AE','A','ASN_STATUS_INBOUNDED',43,43,?)",doc);
  var guard=mock(SiteAuthGuard.class);when(guard.requireCurrentUserId()).thenReturn(1L);
  var service=new AsnInventoryConfirmation(db,guard);
  var detail=service.detail("AE","A");
  assertEquals(3,detail.unidentifiedQty());
  assertEquals(List.of(new AsnInventoryConfirmation.Line("S","N",40,40,40)),detail.lines());
  assertThrows(IllegalArgumentException.class,()->service.confirm(new AsnInventoryConfirmation.Request("AE","A",detail.evidence(),detail.lines(),true)));
  service.confirm(new AsnInventoryConfirmation.Request("AE","A",detail.evidence(),detail.lines(),false));
  assertEquals(3,service.detail("AE","A").unidentifiedQty());
  var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(doc);
  assertThrows(IllegalArgumentException.class,()->AsnGrnClassifier.classify(json.get("declared"),json.get("received")));
 }
}
