package com.yx.noon.sync;
import com.yx.common.core.domain.entity.SysUser;
import com.yx.common.core.domain.model.LoginUser;
import com.yx.noon.sales.SalesResult;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class NoonSalesRefreshServiceTest {
 NoonSalesLinkService links; NoonSalesPostingService posting; NoonSalesAutoOrderService orders; NoonSalesRefreshService service;
 @BeforeEach void setup(){links=mock(NoonSalesLinkService.class);posting=mock(NoonSalesPostingService.class);orders=mock(NoonSalesAutoOrderService.class);service=new NoonSalesRefreshService(links,posting,orders);SysUser user=new SysUser();user.setUserId(1L);SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new LoginUser(1L,1L,user,Set.of("noon:sales:order:deliver","noon:sales:order:import")),"",List.of()));}
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 @Test void unlinkedDeliveredGetsInternalDocumentThenPosts(){when(links.refresh("AE")).thenReturn(List.of(new SalesLinkRow("AE","ITEM-1","NO_ORDER_LINK","")));when(posting.post("AE","ITEM-1")).thenReturn(new SalesResult("R","ORDER_DELIVER","AE",false,1L,1L,2L,null,null,List.of(),null,null,null,null,"OK"));assertEquals("POSTED",service.refresh("AE").get(0).decision());verify(orders).create("AE","ITEM-1");}
 @Test void excludedItemRemainsReview(){when(links.refresh("AE")).thenReturn(List.of(new SalesLinkRow("AE","ITEM-1","NO_ORDER_LINK","")));doThrow(new IllegalArgumentException("跨期" )).when(orders).create("AE","ITEM-1");assertEquals("NEEDS_REVIEW",service.refresh("AE").get(0).decision());verifyNoInteractions(posting);}
 @Test void deliveryPermissionAloneCannotCreateInternalOrder(){
  SysUser user=new SysUser();user.setUserId(1L);SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new LoginUser(1L,1L,user,Set.of("noon:sales:order:deliver")),"",List.of()));
  when(links.refresh("AE")).thenReturn(List.of(new SalesLinkRow("AE","ITEM-1","NO_ORDER_LINK","")));
  assertEquals("NEEDS_REVIEW",service.refresh("AE").get(0).decision());verifyNoInteractions(orders,posting);
 }

}
