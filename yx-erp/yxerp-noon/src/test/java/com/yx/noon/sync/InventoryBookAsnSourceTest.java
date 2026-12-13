package com.yx.noon.sync;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.yx.framework.security.site.SiteAuthGuard;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
class InventoryBookAsnSourceTest {
 @Test void includesManuallyConfirmedRejectedGoodsExactlyOnce() {
  var db=mock(JdbcTemplate.class);
  String doc="{\"declaredSinglePage\":true,\"received\":[{\"partner_sku\":\"P022\",\"sku\":\"N022\",\"id_partner_asn_received_line\":7,\"qty_received\":27,\"created_at\":\"2026-01-01T00:00:00Z\",\"reject_reason_code\":\"DAMAGED\",\"reject_reasons\":[]}]}";
  when(db.queryForList(anyString(),eq("AE"))).thenReturn(List.of(Map.of("platform_asn_nr","A","items_json",doc,"confirmed_rows","[{\"partnerSku\":\"P022\",\"sku\":\"N022\",\"confirmed\":27}]")));
  var result=new InventoryBookAsnSource(db,mock(SiteAuthGuard.class)).load("AE",true);
  assertEquals(1,result.events().size());assertEquals(27,result.events().get(0).change());assertTrue(result.issues().isEmpty());
 }
 @Test void excludesRejectedAndFlagsMissingTimezone() {
  var db=mock(JdbcTemplate.class);
  String doc="{\"declaredSinglePage\":true,\"declared\":[{\"partner_sku\":\"S\",\"sku\":\"N\",\"qty\":3}],\"received\":[{\"partner_sku\":\"S\",\"sku\":\"N\",\"id_partner_asn_received_line\":1,\"qty_received\":1,\"created_at\":\"2026-01-01T00:00:00Z\",\"reject_reason_code\":null,\"reject_reasons\":[]},{\"partner_sku\":\"S\",\"sku\":\"N\",\"id_partner_asn_received_line\":2,\"qty_received\":1,\"created_at\":\"2026-01-01 00:00:00\",\"reject_reason_code\":null,\"reject_reasons\":[]},{\"partner_sku\":\"S\",\"sku\":\"N\",\"id_partner_asn_received_line\":3,\"qty_received\":1,\"reject_reason_code\":\"DAMAGED\",\"reject_reasons\":[]}]}";
  when(db.queryForList(anyString(),eq("AE"))).thenReturn(List.of(Map.of("platform_asn_nr","A","items_json",doc,"confirmed_rows","[{\"partnerSku\":\"S\",\"sku\":\"N\",\"confirmed\":2}]")));
  var result=new InventoryBookAsnSource(db,mock(SiteAuthGuard.class)).load("AE");
  assertEquals(1,result.events().size());assertEquals(1,result.events().get(0).change());assertEquals(1,result.issues().size());
  var zero = new InventoryBookAsnSource(db,mock(SiteAuthGuard.class)).load("AE", true);
  assertEquals(2, zero.events().size());
  assertTrue(zero.issues().isEmpty());
 }
 @Test void saReceiptsOnlyUseConfirmedAmounts() {
  var db=mock(JdbcTemplate.class); var guard=mock(SiteAuthGuard.class);
  String doc="{\"declaredSinglePage\":true,\"received\":[{\"partner_sku\":\"P\",\"sku\":\"N\",\"id_partner_asn_received_line\":7,\"qty_received\":3,\"created_at\":\"2026-01-01T00:00:00Z\"}]}";
  when(db.queryForList(anyString(),eq("SA"))).thenReturn(List.of(Map.of("platform_asn_nr","SA-A","items_json",doc,"confirmed_rows","[{\"partnerSku\":\"P\",\"sku\":\"N\",\"confirmed\":2}]"), Map.of("platform_asn_nr","SA-B")));
  var result=new InventoryBookAsnSource(db,guard).load("SA",true);
  assertEquals(1,result.events().size()); assertEquals(2,result.events().get(0).change()); assertEquals(1,result.issues().size()); verify(guard).requireSite("SA");
 }
}
