package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.masterdata.WarehouseInput;
import com.yx.noon.masterdata.WarehouseService;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 原子创建待初始化的独立账本；试算仓保持停用，避免参与业务库存。 */
@Service
public class InventoryBookCreationService {
    public record Request(String siteCode, String warehouseCode, String warehouseName,
                          String openingMode, Long snapshotRunId, Boolean includeRtv) {
        public Request(String siteCode, String warehouseCode, String warehouseName, String openingMode, Long snapshotRunId) {
            this(siteCode, warehouseCode, warehouseName, openingMode, snapshotRunId, false);
        }
    }
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    private final WarehouseService warehouses;

    public InventoryBookCreationService(JdbcTemplate jdbc, SiteAuthGuard guard, WarehouseService warehouses) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.warehouses = warehouses;
    }

    @Transactional(rollbackFor = Exception.class)
    public long createPending(Request request) {
        if (request == null) throw new IllegalArgumentException("缺少建仓信息");
        String site = NoonSellerLabClient.requireSite(request.siteCode());
        guard.requireSite(site);
        boolean zero = "ZERO".equals(request.openingMode());
        boolean snapshot = "SNAPSHOT".equals(request.openingMode());
        if ((!zero && !snapshot) || (zero && request.snapshotRunId() != null)
                || (snapshot && (request.snapshotRunId() == null || request.snapshotRunId() <= 0)))
            throw new IllegalArgumentException("请选择有效的建账起点");
        if (snapshot) {
            List<Long> matches = jdbc.queryForList("SELECT id FROM noon_fbn_sync_run WHERE id=? AND site_code=?", Long.class,
                    request.snapshotRunId(), site);
            if (matches.size() != 1) throw new IllegalArgumentException("快照不存在或不属于该站点");
        }
        long warehouseId = warehouses.save(new WarehouseInput(request.warehouseCode(), site,
                request.warehouseName(), "FBN", "FBN", true, "ACTIVE"));
        jdbc.update("INSERT INTO noon_inventory_book(site_code,warehouse_id,opening_mode,opening_snapshot_id,status,include_rtv) VALUES(?,?,?,?,?,?)",
                site, warehouseId, request.openingMode(), request.snapshotRunId(), "INITIALIZING", Boolean.TRUE.equals(request.includeRtv()));
        return warehouseId;
    }
}
