package com.yx.web.task;
import com.yx.common.core.domain.entity.SysUser;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.system.mapper.SysUserMapper;
import com.yx.noon.sync.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class NoonScheduledTaskTest {
 @Test void scheduledIdentitySetsAndRestoresContext() {
  var users=mock(SysUserMapper.class);var guard=mock(SiteAuthGuard.class);var user=new SysUser();user.setUserId(1L);user.setUserName("admin");when(users.selectUserById(1L)).thenReturn(user);
  var before=SecurityContextHolder.getContext();
  try {new NoonScheduledIdentity(users,guard).run(()->assertNotNull(SecurityContextHolder.getContext().getAuthentication()));assertSame(before,SecurityContextHolder.getContext());verify(guard).requireAdministrator();}
  finally {SecurityContextHolder.clearContext();}
 }
 @Test void scheduledSalesRunsSynchronouslyAndReportsTruncation() {
  var sync=mock(NoonSellerLabSyncService.class);var sales=mock(NoonSalesSyncTaskService.class);var identity=mock(NoonScheduledIdentity.class);
  doAnswer(i->{((Runnable)i.getArgument(0)).run();return null;}).when(identity).run(any());
  when(sales.runScheduled(eq("AE"),anyString(),anyString(),eq(100))).thenReturn(new NoonSalesSyncTaskService.State("DONE",100,100,2,3,true,"done"));
  var task=new NoonSellerLabTask(sync,sales,identity,mock(PlatformAsnFetchService.class),mock(org.springframework.jdbc.core.JdbcTemplate.class));
  assertThrows(IllegalStateException.class,task::syncSalesRecentAe);
  verify(sales).runScheduled(eq("AE"),anyString(),anyString(),eq(100));
 }
 @Test void scheduledAsnProcessesBoundUnpostedReceipts() {
  var sync=mock(NoonSellerLabSyncService.class);var sales=mock(NoonSalesSyncTaskService.class);var identity=mock(NoonScheduledIdentity.class);
  var fetch=mock(PlatformAsnFetchService.class);var db=mock(org.springframework.jdbc.core.JdbcTemplate.class);
  doAnswer(i->{((Runnable)i.getArgument(0)).run();return null;}).when(identity).run(any());
  when(sync.syncAsn("AE",100)).thenReturn(new NoonSellerLabSyncResult("AE","ASN",1,1,false));
  when(db.queryForList(anyString(),eq(String.class),eq("AE"))).thenReturn(java.util.List.of("ASN-1"));
  when(fetch.fetch("AE","ASN-1")).thenReturn(java.util.Map.of("receiptAction","PENDING"));
  new NoonSellerLabTask(sync,sales,identity,fetch,db).syncAsnAe();
  verify(fetch).fetch("AE","ASN-1");
 }
}
