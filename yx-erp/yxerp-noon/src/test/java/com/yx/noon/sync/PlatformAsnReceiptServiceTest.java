package com.yx.noon.sync;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.asn.*;
import java.util.List;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class PlatformAsnReceiptServiceTest {
 JdbcTemplate db; AsnService asn; PlatformAsnLinkService links; PlatformAsnReceiptService service; NoonWarehousePostingService posting;
 @BeforeEach void setup(){
  JdbcDataSource ds=new JdbcDataSource(); ds.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"); db=new JdbcTemplate(ds);
  db.execute("CREATE TABLE noon_asn_platform(id BIGINT,site_code VARCHAR,platform_asn_nr VARCHAR,items_json CLOB)"); db.execute("CREATE TABLE noon_platform_asn_binding(platform_asn_id BIGINT,asn_id BIGINT)");
  db.execute("CREATE TABLE noon_asn_receipt_review(platform_asn_id BIGINT UNIQUE,site_code VARCHAR,snapshot_hash VARCHAR,status VARCHAR,reason VARCHAR,created_at TIMESTAMP,updated_at TIMESTAMP)");
  db.update("INSERT INTO noon_asn_platform VALUES(1,'AE','N1',?)", "{\"declaredSinglePage\":true}"); db.update("INSERT INTO noon_platform_asn_binding VALUES(1,7)");
  asn=mock(AsnService.class); links=mock(PlatformAsnLinkService.class); posting=mock(NoonWarehousePostingService.class); service=new PlatformAsnReceiptService(db,mock(SiteAuthGuard.class),links,asn,posting);
 }
 @Test void postsOnce(){
  when(links.receiptMatchesIndependent("AE","N1",null)).thenReturn(List.of(new AsnReceiptMatcher.Match(3,"P1",7,5,2)));
  when(posting.post(eq(1L),eq(7L),eq("AE"),anyString(),anyList())).thenReturn(new AsnResult(7L,"A",false,"RECEIVE",List.of(3L))); service.receive("AE","N1");
  verify(posting).post(eq(1L),eq(7L),eq("AE"),anyString(),argThat(i->i.get(0).received()==5));
  when(posting.previous(1L,7L,"AE")).thenReturn(new AsnResult(7L,"A",true,"RECEIVE",List.of(3L)));
  assertTrue(service.receive("AE","N1").replayed()); verify(posting,times(1)).post(anyLong(),anyLong(),anyString(),anyString(),anyList());
 }
 @Test void refusesException(){when(links.receiptMatchesIndependent("AE","N1",null)).thenThrow(new IllegalArgumentException("需核对")); assertThrows(IllegalArgumentException.class,()->service.receive("AE","N1"));verify(posting,never()).post(anyLong(),anyLong(),anyString(),anyString(),anyList());}
 @Test void refusesSnapshotsWithoutProvenSinglePage(){
  db.update("UPDATE noon_asn_platform SET items_json='{}'");
  assertThrows(IllegalArgumentException.class,()->service.receive("AE","N1"));
  verify(posting,never()).post(anyLong(),anyLong(),anyString(),anyString(),anyList()); verifyNoInteractions(links);
 }

}
