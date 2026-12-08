package com.yx.noon.sync;
import com.yx.framework.security.site.SiteAuthGuard;
import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AsnReceiptReviewServiceTest {
 JdbcTemplate db; SiteAuthGuard guard; PlatformAsnLinkService links; AsnReceiptReviewService service;
 @BeforeEach void setup(){
  JdbcDataSource ds=new JdbcDataSource(); ds.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"); db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_asn_platform(id BIGINT PRIMARY KEY,site_code VARCHAR,platform_asn_nr VARCHAR,status VARCHAR,items_json CLOB)");
  db.execute("CREATE TABLE noon_asn_receipt_review(id BIGINT AUTO_INCREMENT PRIMARY KEY,platform_asn_id BIGINT UNIQUE,site_code VARCHAR,snapshot_hash CHAR(64),status VARCHAR,reason VARCHAR,created_at TIMESTAMP,updated_at TIMESTAMP)");
  db.update("INSERT INTO noon_asn_platform VALUES(1,'AE','N1','ASN_STATUS_INBOUNDED',?),(2,'SA','N2','ASN_STATUS_INBOUNDED',?)", "{\"declaredSinglePage\":true}", "{\"declaredSinglePage\":true}");
  guard=mock(SiteAuthGuard.class); links=mock(PlatformAsnLinkService.class); service=new AsnReceiptReviewService(db,guard,links);
 }
 @Test void detectsAbnormalAndScopesPendingBySite(){
  when(links.receiptCandidates("AE","N1")).thenReturn(List.of(new AsnGrnClassifier.Item("P","N",7,1,10,true,"数量异常")));
  db.update("UPDATE noon_asn_platform SET items_json=? WHERE id=1", "{\"declaredSinglePage\":true,\"fetchedAt\":\"first\",\"value\":1}");
  assertTrue(service.assess("AE","N1"));
  db.update("UPDATE noon_asn_receipt_review SET status='RESOLVED' WHERE platform_asn_id=1");
  db.update("UPDATE noon_asn_platform SET items_json=? WHERE id=1", "{\"declaredSinglePage\":true,\"fetchedAt\":\"second\",\"value\":1}");
  assertTrue(service.assess("AE","N1"));
  assertEquals("RESOLVED",db.queryForObject("SELECT status FROM noon_asn_receipt_review WHERE platform_asn_id=1",String.class));
  db.update("UPDATE noon_asn_platform SET items_json=? WHERE id=1", "{\"declaredSinglePage\":true,\"fetchedAt\":\"third\",\"value\":2}");
  assertTrue(service.assess("AE","N1"));
  assertEquals("PENDING",db.queryForObject("SELECT status FROM noon_asn_receipt_review WHERE platform_asn_id=1",String.class));
  when(guard.allowedSiteCodes()).thenReturn(List.of("SA")); assertTrue(service.pending().isEmpty());
  when(guard.allowedSiteCodes()).thenReturn(List.of("AE")); assertEquals(1,service.pending().size());
 }
 @Test void missingEvidenceIsPendingAndNormalHasNoAlert(){
  when(links.receiptCandidates("AE","N1")).thenThrow(new IllegalArgumentException("数据缺失")); assertTrue(service.assess("AE","N1"));
  when(links.receiptCandidates("SA","N2")).thenReturn(List.of(new AsnGrnClassifier.Item("P","N",7,5,2,false,""))); assertFalse(service.assess("SA","N2"));
 }
}
