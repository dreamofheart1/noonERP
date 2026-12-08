package com.yx.noon.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.asn.*;
import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlatformAsnLinkServiceTest {
 JdbcTemplate db; NoonSellerLabClient client; SiteAuthGuard guard; AsnService asn; PlatformAsnLinkService service;
 @BeforeEach void setup() {
  JdbcDataSource ds=new JdbcDataSource(); ds.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"); db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_asn_platform(id BIGINT PRIMARY KEY, site_code VARCHAR, platform_asn_nr VARCHAR, status VARCHAR, items_json CLOB, platform_updated_at VARCHAR)");
  db.execute("CREATE TABLE md_partner_sku(site_code VARCHAR, partner_sku VARCHAR, business_model VARCHAR, sku_id BIGINT)");
  db.execute("CREATE TABLE log_first_leg(id BIGINT PRIMARY KEY,site_code VARCHAR,shipment_no VARCHAR,status VARCHAR)");
  db.execute("CREATE TABLE log_asn(id BIGINT PRIMARY KEY, site_code VARCHAR, asn_no VARCHAR, status VARCHAR,created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
  db.execute("CREATE TABLE log_asn_item(asn_id BIGINT,sku_id BIGINT,qty_shipped INT)");
  db.execute("CREATE TABLE log_first_leg_asn(asn_id BIGINT,first_leg_id BIGINT)");
  db.execute("CREATE TABLE noon_platform_asn_binding(platform_asn_id BIGINT PRIMARY KEY,first_leg_id BIGINT,asn_id BIGINT UNIQUE,created_by BIGINT)");
  db.execute("CREATE TABLE noon_asn_receipt_review(platform_asn_id BIGINT PRIMARY KEY,status VARCHAR,snapshot_hash VARCHAR,reason VARCHAR)");
  db.execute("CREATE TABLE noon_opening_proposal(site_code VARCHAR,partner_sku VARCHAR,status VARCHAR,snapshot_at TIMESTAMP)");
  db.execute("CREATE TABLE noon_asn_manual_number(asn_id BIGINT PRIMARY KEY,site_code VARCHAR,platform_asn_nr VARCHAR, UNIQUE(site_code,platform_asn_nr))");
  db.update("INSERT INTO noon_asn_platform VALUES(1,'AE','N1','ASN_STATUS_INBOUNDED',NULL,'v1')");
  db.update("INSERT INTO md_partner_sku VALUES('AE','P1','noon',11)"); db.update("INSERT INTO log_first_leg VALUES(2,'AE','L1','ARRIVED')");
  client=mock(NoonSellerLabClient.class); guard=mock(SiteAuthGuard.class); asn=mock(AsnService.class); when(guard.requireCurrentUserId()).thenReturn(5L);
  when(asn.availableItemsForFirstLeg(2)).thenReturn(List.of(new AsnAvailableItem(3,4,"PO1",11,10,0,0,10)));
  service=new PlatformAsnLinkService(client,db,guard,asn);
 }
 void snapshot(String qty) { db.update("UPDATE noon_asn_platform SET items_json=? WHERE id=1", "{\"declared\":[{\"partner_sku\":\"P1\",\"qty\":"+qty+"}],\"platformUpdatedAt\":\"v1\"}"); }
 @Test void fetchStoresBothWithoutPosting() throws Exception {
  var json=new ObjectMapper(); when(client.readAsnDeclaredWithEvidence("AE","N1")).thenReturn(new NoonSellerLabClient.AsnDeclaredRead(json.readTree("[{\"partner_sku\":\"P1\",\"qty\":3}]"),true)); when(client.readAsnReceivedItems("AE","N1")).thenReturn(json.readTree("[{\"partner_sku\":\"P1\",\"qty_received\":4}]"));
  service.fetch("AE","N1"); String saved=db.queryForObject("SELECT items_json FROM noon_asn_platform WHERE id=1",String.class); assertTrue(saved.contains("qty_received")); verifyNoInteractions(asn);
 }
 @Test void previewRejectsInsufficientOrAmbiguousMapping() {
  snapshot("\"4\""); assertEquals(4,service.preview("AE","N1",2).get(0).get("qty")); snapshot("11"); assertThrows(IllegalArgumentException.class,()->service.preview("AE","N1",2));
  snapshot("4"); db.update("INSERT INTO md_partner_sku VALUES('AE','P2','noon',11)"); assertThrows(IllegalArgumentException.class,()->service.preview("AE","N1",2));
 }
 @Test void bindCreatesOnlyDraftAndReplays() {
  snapshot("4"); when(asn.create(any())).thenReturn(new AsnResult(7L,"A1",false,"CREATE",List.of()));
  var input=new PlatformAsnBindInput("AE","N1",2L,null,"W1","req1"); assertEquals(7L,service.bind(input).get("asnId")); assertEquals(true,service.bind(input).get("replayed"));
  verify(asn,times(1)).create(argThat(i->i.firstLegId()==2 && i.lines().get(0).qtyShipped()==4));
 }
 @Test void rejectsMismatchedExistingAndSite() {
  snapshot("4"); db.update("INSERT INTO log_asn(id,site_code,asn_no,status) VALUES(7,'AE','A1','DRAFT')"); db.update("INSERT INTO log_first_leg_asn VALUES(7,2)"); db.update("INSERT INTO log_asn_item VALUES(7,11,3)");
  assertThrows(IllegalArgumentException.class,()->service.bind(new PlatformAsnBindInput("AE","N1",2L,7L,null,"req")));
  db.update("UPDATE log_first_leg SET site_code='SA' WHERE id=2"); assertThrows(IllegalArgumentException.class,()->service.preview("AE","N1",2));
 }
 @Test void siteCandidatesIncludeHeadwayAndExcludeOtherSitesAndWrongManualNumber() {
  db.update("INSERT INTO log_asn(id,site_code,asn_no,status) VALUES(7,'AE','A1','DRAFT'),(8,'SA','A2','DRAFT'),(9,'AE','A3','DRAFT')");
  db.update("INSERT INTO log_first_leg_asn VALUES(7,2)"); db.update("INSERT INTO log_asn_item VALUES(7,11,3)"); db.update("INSERT INTO noon_asn_manual_number VALUES(9,'AE','OTHER')");
  var rows=service.candidatesForSite("AE","N1"); assertEquals(1,rows.size()); assertEquals(2L,((Number)rows.get(0).get("first_leg_id")).longValue()); assertEquals("L1",rows.get(0).get("shipment_no"));
 }
 @Test void manuallyEnteredNumberCannotBeUsedForAnotherSystemAsn() {
  snapshot("4"); db.update("INSERT INTO noon_asn_manual_number VALUES(7,'AE','N1')");
  assertThrows(IllegalArgumentException.class,()->service.bind(new PlatformAsnBindInput("AE","N1",2L,null,"W1","req")));
  assertThrows(IllegalArgumentException.class,()->service.bind(new PlatformAsnBindInput("AE","N1",2L,8L,null,"req")));
  verify(asn,never()).create(any());
 }
 @Test void receiptCandidatesAreReadOnlyAndRejectStaleSnapshots() {
  db.update("UPDATE noon_asn_platform SET items_json=? WHERE id=1", "{\"platformUpdatedAt\":\"v1\",\"declared\":[{\"partner_sku\":\"P1\",\"sku\":\"N1\",\"qty\":7}],\"received\":[{\"partner_sku\":\"P1\",\"sku\":\"N1\",\"qty_received\":1,\"id_partner_asn_received_line\":1,\"reject_reason_code\":null,\"reject_reasons\":[]},{\"partner_sku\":\"P1\",\"sku\":\"N1\",\"qty_received\":10,\"id_partner_asn_received_line\":2,\"reject_reason_code\":\"rr_damaged_packing\",\"reject_reasons\":[\"rr_damaged_packing\"]}]}");
  var item=service.receiptCandidates("AE","N1").get(0); assertEquals(1,item.received()); assertEquals(10,item.rejected()); assertTrue(item.review());
  assertEquals("REVIEW",((java.util.Map<?,?>)service.detail("AE","N1").get("receiptReview")).get("status")); verifyNoInteractions(asn);
  db.update("UPDATE noon_asn_platform SET platform_updated_at='v2' WHERE id=1"); assertThrows(IllegalArgumentException.class,()->service.receiptCandidates("AE","N1"));
 }
 @Test void receiptMatchingChecksSkuIdentityAndSite() {
  db.update("UPDATE noon_asn_platform SET items_json=? WHERE id=1", "{\"platformUpdatedAt\":\"v1\",\"declared\":[{\"partner_sku\":\"P1\",\"sku\":\"N1\",\"qty\":7}],\"received\":[{\"partner_sku\":\"P1\",\"sku\":\"N1\",\"qty_received\":5,\"id_partner_asn_received_line\":1,\"reject_reason_code\":null,\"reject_reasons\":[]}]}");
  db.update("INSERT INTO noon_platform_asn_binding VALUES(1,2,7,5)");
  var head=new AsnRow(7L,"A","AE","W","SEALED",1,7,0,null,null);
  var line=new AsnItemRow(3L,11L,"P1","B",7,0,0,4L,"C","IN_TRANSIT",1);
  when(asn.get(7L)).thenReturn(new AsnDetail(head,List.of(line)));
  assertEquals(5,service.receiptMatches("AE","N1").get(0).received());
  db.update("INSERT INTO noon_opening_proposal VALUES('AE','P1','CONFIRMED',TIMESTAMP '2026-06-01 00:00:00')");
  assertThrows(IllegalArgumentException.class,()->service.receiptMatches("AE","N1"));
  db.update("DELETE FROM noon_opening_proposal");
  db.update("UPDATE md_partner_sku SET sku_id=12 WHERE partner_sku='P1'");
  assertThrows(IllegalArgumentException.class,()->service.receiptMatches("AE","N1"));
 }

}
