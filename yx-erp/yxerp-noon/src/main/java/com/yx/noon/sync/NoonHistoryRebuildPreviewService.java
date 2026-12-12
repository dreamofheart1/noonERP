package com.yx.noon.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yx.framework.security.site.SiteAuthGuard;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 只读试算；异常明细保留在待核列表，不写入仓库。 */
@Service
public class NoonHistoryRebuildPreviewService {
 private final JdbcTemplate jdbc; private final SiteAuthGuard guard; private final ObjectMapper json=new ObjectMapper();
 public record Issue(String asn,String message) {}
 public record Row(String partnerSku,int received,int delivered,int estimated) {}
 public record Preview(String siteCode,int asnCount,int salesCount,List<Issue> issues,List<Row> rows) {}
 private static final class Quantities {int received,delivered;}
 public NoonHistoryRebuildPreviewService(JdbcTemplate jdbc,SiteAuthGuard guard){this.jdbc=jdbc;this.guard=guard;}
 public Preview preview(String siteCode) {
  String site=NoonSellerLabClient.requireSite(siteCode);guard.requireSite(site);
  if(!"AE".equals(site))throw new IllegalArgumentException("当前从零试算仅支持阿联酋站");
  var data=new TreeMap<String,Quantities>();var issues=new ArrayList<Issue>();
  var asns = jdbc.queryForList("""
          SELECT p.platform_asn_nr,c.confirmed_rows FROM noon_asn_platform p
          LEFT JOIN noon_asn_inventory_confirmation c ON c.platform_asn_id=p.id
          WHERE p.site_code=? AND (p.status='ASN_STATUS_INBOUNDED' OR c.platform_asn_id IS NOT NULL)
          ORDER BY p.id
          """, site);
  for (var asn : asns) {
   String nr = asn.get("platform_asn_nr").toString();
   if (asn.get("confirmed_rows") == null) {
    issues.add(new Issue(nr, "实收数量尚未确认"));
    continue;
   }
   try {
    var confirmed = json.readValue(asn.get("confirmed_rows").toString(),
            new com.fasterxml.jackson.core.type.TypeReference<List<AsnInventoryConfirmation.Line>>() {});
    for (var line : confirmed) {
     var q = data.computeIfAbsent(line.partnerSku(), key -> new Quantities());
     q.received = Math.addExact(q.received, line.confirmed());
    }
   } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
    issues.add(new Issue(nr, "确认明细格式异常"));
   }
  }
  var sales=jdbc.queryForList("SELECT partner_sku,COUNT(*) AS n FROM noon_sales_item WHERE site_code=? AND LOWER(status)='delivered' AND (LOWER(fulfillment_model)='fulfilled by noon (fbn)' OR LOWER(fulfillment_model)='fbn') GROUP BY partner_sku",site);
  int salesCount=0;
  for(var sale:sales){String sku=Objects.toString(sale.get("partner_sku"),"").trim();int n=((Number)sale.get("n")).intValue();salesCount=Math.addExact(salesCount,n);
   if(sku.isEmpty()){issues.add(new Issue("销售记录","存在缺少 SKU 的已送达商品："+n+" 件"));continue;}
   data.computeIfAbsent(sku,x->new Quantities()).delivered=n;
  }
  var rows=new ArrayList<Row>();data.forEach((sku,q)->rows.add(new Row(sku,q.received,q.delivered,q.received-q.delivered)));
  return new Preview(site,asns.size(),salesCount,List.copyOf(issues),List.copyOf(rows));
 }
}
