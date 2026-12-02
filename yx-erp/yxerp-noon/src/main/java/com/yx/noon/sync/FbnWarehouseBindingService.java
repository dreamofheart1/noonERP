package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

/** 一次性绑定站点虚拟仓，不迁移或调整库存。 */
@Service
public class FbnWarehouseBindingService
{
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    public FbnWarehouseBindingService(JdbcTemplate jdbc, SiteAuthGuard guard)
    {
        this.jdbc = jdbc;
        this.guard = guard;
    }

    public List<Map<String, Object>> candidates(String siteCode)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        return jdbc.queryForList("SELECT w.id,w.warehouse_code,w.warehouse_name,w.status,"
                + "CASE WHEN b.warehouse_id=w.id THEN 1 ELSE 0 END AS bound "
                + "FROM md_warehouse w LEFT JOIN noon_fbn_warehouse_binding b ON b.site_code=w.site_code "
                + "WHERE w.site_code=? AND w.is_fbn=1 ORDER BY w.id", site);
    }

    @Transactional(rollbackFor = Exception.class)
    public void bind(String siteCode, long warehouseId, String operator)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        if (warehouseId <= 0 || operator == null || operator.isBlank())
            throw new IllegalArgumentException("请选择仓库并登录");
        Integer valid = jdbc.queryForObject("SELECT COUNT(*) FROM md_warehouse WHERE id=? AND site_code=? AND is_fbn=1 AND status='ACTIVE'", Integer.class, warehouseId, site);
        if (valid == null || valid != 1) throw new IllegalArgumentException("只能绑定当前站点启用的 FBN 仓库");
        List<Long> existing = jdbc.queryForList("SELECT warehouse_id FROM noon_fbn_warehouse_binding WHERE site_code=? FOR UPDATE", Long.class, site);
        if (!existing.isEmpty())
        {
            if (existing.get(0) == warehouseId) return;
            throw new IllegalArgumentException("站点已有绑定仓库，变更须先核对历史库存");
        }
        jdbc.update("INSERT INTO noon_fbn_warehouse_binding(site_code,warehouse_id,created_by) VALUES(?,?,?)", site, warehouseId, operator);
    }
}
