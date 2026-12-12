package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 将一份已完成的站点快照转为账本起点；只读，不建立库存。 */
@Service
public class InventoryBookOpeningLoader {
    public record Opening(Instant capturedAt, Map<String, Integer> quantities) {}
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;

    public InventoryBookOpeningLoader(JdbcTemplate jdbc, SiteAuthGuard guard) {
        this.jdbc = jdbc;
        this.guard = guard;
    }

    public Opening load(String siteCode, long runId) {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        if (runId <= 0) throw new IllegalArgumentException("请选择库存快照");
        List<Map<String, Object>> runs = jdbc.queryForList(
                "SELECT captured_at,row_count FROM noon_fbn_sync_run WHERE id=? AND site_code=?", runId, site);
        if (runs.size() != 1) throw new IllegalArgumentException("快照不存在或不属于该站点");
        Map<String, Object> run = runs.get(0);
        Object raw = run.get("captured_at");
        LocalDateTime captured = raw instanceof Timestamp t ? t.toLocalDateTime()
                : raw instanceof LocalDateTime local ? local : null;
        int expected = ((Number) run.get("row_count")).intValue();
        if (captured == null || expected < 0) throw new IllegalArgumentException("快照批次信息不完整");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT partner_sku,saleable FROM noon_fbn_inventory_snapshot WHERE site_code=? AND captured_at=?", site, raw);
        if (rows.size() != expected) throw new IllegalArgumentException("快照明细不完整，无法建账");
        Map<String, Integer> quantities = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object rawSku = row.get("partner_sku"), rawQuantity = row.get("saleable");
            String sku = rawSku == null ? "" : rawSku.toString().trim();
            if (sku.isEmpty() || !(rawQuantity instanceof Number) || ((Number) rawQuantity).longValue() < 0
                    || ((Number) rawQuantity).longValue() > Integer.MAX_VALUE)
                throw new IllegalArgumentException("快照商品或数量无效，无法建账");
            quantities.merge(sku, ((Number) rawQuantity).intValue(), Math::addExact);
        }
        return new Opening(captured.atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant(), Map.copyOf(quantities));
    }
}
