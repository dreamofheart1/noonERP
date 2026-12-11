package com.yx.web.task;

import com.yx.noon.sync.NoonSellerLabSyncService;
import com.yx.noon.sync.NoonSalesSyncTaskService;
import java.time.LocalDate;
import java.time.ZoneId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 定时同步：库存快照、ASN 列表和近 14 天销售。 */
@Component("noonSellerLabTask")
public class NoonSellerLabTask {
 private static final Logger log=LoggerFactory.getLogger(NoonSellerLabTask.class);
 private final NoonSellerLabSyncService service; private final NoonSalesSyncTaskService sales; private final NoonScheduledIdentity identity;
 private final com.yx.noon.sync.PlatformAsnFetchService asnFetch; private final org.springframework.jdbc.core.JdbcTemplate jdbc;
 public NoonSellerLabTask(NoonSellerLabSyncService service,NoonSalesSyncTaskService sales,NoonScheduledIdentity identity,com.yx.noon.sync.PlatformAsnFetchService asnFetch,org.springframework.jdbc.core.JdbcTemplate jdbc){this.service=service;this.sales=sales;this.identity=identity;this.asnFetch=asnFetch;this.jdbc=jdbc;}
 public void syncFbnAe(){syncFbn("AE");} public void syncFbnSa(){syncFbn("SA");}
 public void syncAsnAe(){syncAsn("AE");} public void syncAsnSa(){syncAsn("SA");}
 public void syncSalesRecentAe(){syncSalesRecent("AE");} public void syncSalesRecentSa(){syncSalesRecent("SA");}
 public void syncAsn(String site){identity.run(()->{
  var r=service.syncAsn(site,100);
  var pending=jdbc.queryForList("SELECT p.platform_asn_nr FROM noon_asn_platform p JOIN noon_platform_asn_binding b ON b.platform_asn_id=p.id LEFT JOIN noon_fbn_receipt_posting x ON x.platform_asn_id=p.id WHERE p.site_code=? AND p.status='ASN_STATUS_INBOUNDED' AND x.platform_asn_id IS NULL ORDER BY p.id",String.class,site);
  int failed=0;for(String nr:pending){try{asnFetch.fetch(site,nr);}catch(RuntimeException e){failed++;log.warn("定时 ASN 明细处理失败 site={} asn={}",site,nr,e);}}
  log.info("定时 ASN 站点={} 列表={} 明细={} 失败={} 截断={}",site,r.platformRows(),pending.size(),failed,r.truncated());
  if(r.truncated() || failed>0) throw new IllegalStateException("ASN 同步不完整：列表截断="+r.truncated()+"，明细失败="+failed);
 });}
 public void syncFbn(String site){identity.run(()->{var r=service.syncFbnInventory(site);log.info("定时 FBN 站点={} 拉取={}",site,r.platformRows());});}
 public void syncSalesRecent(String site){LocalDate end=LocalDate.now(ZoneId.of("Asia/Shanghai"));syncSales(site,end.minusDays(13).toString(),end.toString());}
 public void syncSalesAe(String from,String to){syncSales("AE",from,to);} public void syncSalesSa(String from,String to){syncSales("SA",from,to);}
 public void syncSales(String site,String from,String to){identity.run(()->{var r=sales.runScheduled(site,from,to,100);log.info("定时销售 站点={} 拉取={} 保存={} 截断={}",site,r.platformRows(),r.writtenRows(),r.truncated());if(r.truncated())throw new IllegalStateException("销售明细已达页数上限，可能未拉全");});}
}
