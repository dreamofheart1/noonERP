package com.yx.noon.sync;
import com.yx.common.core.domain.entity.SysUser;
import com.yx.common.core.domain.model.LoginUser;
import com.yx.noon.asn.AsnResult;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PlatformAsnFetchServiceTest {
 PlatformAsnLinkService links; AsnReceiptReviewService reviews; PlatformAsnReceiptService receipts; PlatformAsnFetchService service;
 @BeforeEach void init(){links=mock(PlatformAsnLinkService.class);reviews=mock(AsnReceiptReviewService.class);receipts=mock(PlatformAsnReceiptService.class);service=new PlatformAsnFetchService(links,reviews,receipts);}
 @AfterEach void cleanup(){SecurityContextHolder.clearContext();}
 void login(String... permissions){SysUser user=new SysUser();user.setUserId(1L);var login=new LoginUser(1L,1L,user,Set.of(permissions));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(login,"",List.of()));}
 Map<String,Object> result(String state,boolean bound){var m=new LinkedHashMap<String,Object>();m.put("receiptReview",Map.of("status",state));if(bound)m.put("binding",Map.of("asn_id",7));return m;}
 @Test void verifiedBoundAndAuthorizedPostsExactlyOnceViaReceiptService(){
  login("noon:inventory:asn:receive");when(links.fetch("AE","N1")).thenReturn(result("READY",true));when(receipts.receive("AE","N1")).thenReturn(new AsnResult(7L,"A",false,"RECEIVE",List.of()));
  assertEquals("RECEIVED",service.fetch("AE","N1").get("receiptAction"));verify(reviews).assess("AE","N1");verify(receipts).receive("AE","N1");
 }
 @Test void noPermissionOrUnboundOrReviewNeverPosts(){
  login("other");when(links.fetch("AE","N1")).thenReturn(result("READY",true),result("READY",false),result("REVIEW",true));
  service.fetch("AE","N1");login("noon:inventory:asn:receive");service.fetch("AE","N1");service.fetch("AE","N1");verifyNoInteractions(receipts);
 }
 @Test void failedMatchIsRecordedForReview(){
  login("noon:inventory:asn:receive");when(links.fetch("AE","N1")).thenReturn(result("READY",true));when(receipts.receive("AE","N1")).thenThrow(new IllegalArgumentException("未匹配"));
  assertEquals("PENDING",service.fetch("AE","N1").get("receiptAction"));verify(reviews).recordFailure("AE","N1","未匹配");
 }
}
