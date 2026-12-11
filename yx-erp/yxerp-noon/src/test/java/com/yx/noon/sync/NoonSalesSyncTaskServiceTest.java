package com.yx.noon.sync;
import com.yx.framework.security.site.SiteAuthGuard;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class NoonSalesSyncTaskServiceTest {
 @Test void runsInBackgroundKeepsIdentityAndRejectsDuplicate() throws Exception {
  var sync=mock(NoonSellerLabSyncService.class);var guard=mock(SiteAuthGuard.class);
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
  var auth=new TestingAuthenticationToken("tester","n/a");SecurityContextHolder.getContext().setAuthentication(auth);
  when(sync.syncSales("AE","2026-12-01","2026-12-11",5)).thenAnswer(i->{assertSame(auth,SecurityContextHolder.getContext().getAuthentication());entered.countDown();assertTrue(release.await(3,TimeUnit.SECONDS));return new NoonSellerLabSyncResult("AE","SALES",3,3,false);});
  var task=new NoonSalesSyncTaskService(sync,guard);
  try {
   assertEquals("PULLING",task.start("AE","2026-12-01","2026-12-11",5).stage());
   assertTrue(entered.await(3,TimeUnit.SECONDS));
   assertThrows(IllegalArgumentException.class,()->task.start("AE","2026-12-01","2026-12-11",5));
   assertThrows(IllegalArgumentException.class,()->task.runScheduled("AE","2026-12-01","2026-12-11",5));
   release.countDown();
   for(int i=0;i<200 && !"DONE".equals(task.progress("AE").stage());i++)Thread.sleep(10);
   assertEquals("DONE",task.progress("AE").stage());assertEquals(0,task.progress("AE").postedRows());
  } finally {release.countDown();SecurityContextHolder.clearContext();}
 }
}
