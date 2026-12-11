package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/** 手动和定时共享站点锁、同步流程及状态。 */
@Service
public class NoonSalesSyncTaskService {
 private final NoonSellerLabSyncService sync;
 private final SiteAuthGuard guard;
 private final Map<String,State> states=new ConcurrentHashMap<>();
 private final ExecutorService executor=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"noon-sales-sync");t.setDaemon(true);return t;});
 public record State(String stage,int platformRows,int writtenRows,int postedRows,int reviewRows,boolean truncated,String message) {}
 public NoonSalesSyncTaskService(NoonSellerLabSyncService sync,SiteAuthGuard guard){this.sync=sync;this.guard=guard;}
 private synchronized State begin(String site,String from,String to,int maxPages) {
  guard.requireSite(site);
  try {var a=java.time.LocalDate.parse(from);var b=java.time.LocalDate.parse(to);if(a.isAfter(b))throw new IllegalArgumentException("开始日期不能晚于结束日期");} catch(java.time.DateTimeException|NullPointerException e){throw new IllegalArgumentException("请选择有效的日期范围");}
  if(maxPages<1||maxPages>100)throw new IllegalArgumentException("拉取页数应为 1 至 100");
  State old=states.get(site);if(old!=null && ("PULLING".equals(old.stage())||"PROCESSING".equals(old.stage()))) throw new IllegalArgumentException("该站点已有销售同步正在处理，请等待完成");
  State state=new State("PULLING",0,0,0,0,false,"正在从 Noon 拉取销售明细");states.put(site,state);return state;
 }
 public State start(String siteCode,String from,String to,int maxPages) {
  String site=NoonSellerLabClient.requireSite(siteCode);State state=begin(site,from,to,maxPages);
  Authentication auth=SecurityContextHolder.getContext().getAuthentication();
  executor.execute(()->{var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(auth);SecurityContextHolder.setContext(context);try{run(site,from,to,maxPages);}catch(RuntimeException ignored){}finally{SecurityContextHolder.clearContext();}});
  return state;
 }
 /** 同步执行供 Quartz 使用，失败必须抛出以记录失败日志。 */
 public State runScheduled(String siteCode,String from,String to,int maxPages) {
  String site=NoonSellerLabClient.requireSite(siteCode);begin(site,from,to,maxPages);return run(site,from,to,maxPages);
 }
 private State run(String site,String from,String to,int maxPages) {
  try {
   var result=sync.syncSales(site,from,to,maxPages);
   State done=new State("DONE",result.platformRows(),result.writtenRows(),0,0,result.truncated(),"销售明细已保存，未处理库存");states.put(site,done);return done;
  } catch(Exception e) {
   State current=states.get(site);String reason=e instanceof IllegalArgumentException?e.getMessage():"请查看后台记录";
   String msg="销售同步失败："+reason;
   org.slf4j.LoggerFactory.getLogger(NoonSalesSyncTaskService.class).error("销售同步失败，站点 {}",site,e);
   states.put(site,new State("FAILED",current.platformRows(),current.writtenRows(),current.postedRows(),current.reviewRows(),current.truncated(),msg));
   if(e instanceof RuntimeException failure) throw failure; throw new IllegalStateException(msg,e);
  }
 }
 public State progress(String siteCode){String site=NoonSellerLabClient.requireSite(siteCode);guard.requireSite(site);return states.getOrDefault(site,new State("IDLE",0,0,0,0,false,"尚未开始"));}
}
