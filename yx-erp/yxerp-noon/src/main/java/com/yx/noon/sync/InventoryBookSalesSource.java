package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** FBN 与 Supermall 共用官方仓库存，按已送达明细扣减，排除商家自发货。 */
@Service
public class InventoryBookSalesSource {
    public record Issue(String itemNr, String message) {}
    public record Sales(List<InventoryBookReplay.Event> events, List<Issue> issues) {}
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    public InventoryBookSalesSource(JdbcTemplate jdbc, SiteAuthGuard guard) { this.jdbc=jdbc; this.guard=guard; }

    public Sales load(String siteCode) {
        String site=NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT i.item_nr,i.partner_sku,i.delivered_ts,b.delivered_basis FROM noon_sales_item i LEFT JOIN noon_sales_time_basis b ON b.site_code=i.site_code AND b.item_nr=i.item_nr WHERE i.site_code=? AND LOWER(i.status)='delivered' AND LOWER(TRIM(i.fulfillment_model)) IN ('fbn','fulfilled by noon (fbn)','supermall')",site);
        List<InventoryBookReplay.Event> events=new ArrayList<>();
        List<Issue> issues=new ArrayList<>();
        for (Map<String,Object> row:rows) {
            String id=row.get("item_nr")==null?"":row.get("item_nr").toString().trim();
            String sku=row.get("partner_sku")==null?"":row.get("partner_sku").toString().trim();
            String basis=row.get("delivered_basis")==null?"":row.get("delivered_basis").toString();
            Object raw=row.get("delivered_ts");
            LocalDateTime time=raw instanceof Timestamp t ? t.toLocalDateTime()
                    : raw instanceof LocalDateTime local ? local : null;
            if(id.isEmpty() || sku.isEmpty() || time==null || !Set.of("EXPLICIT","SAMPLE_UTC").contains(basis)) {
                issues.add(new Issue(id,"销售明细缺少标识、SKU 或可确认的送达时间"));
                continue;
            }
            events.add(new InventoryBookReplay.Event("SALE",id,sku,-1,time.atZone(ZoneId.of("Asia/Shanghai")).toInstant()));
        }
        return new Sales(List.copyOf(events),List.copyOf(issues));
    }
}
