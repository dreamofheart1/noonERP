package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.masterdata.WarehouseService;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 删除尚未入账的独立实收仓；已初始化账本的清理尚未开放。 */
@Service
public class InventoryBookRemovalService {
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    private final WarehouseService warehouses;

    public InventoryBookRemovalService(JdbcTemplate jdbc, SiteAuthGuard guard, WarehouseService warehouses) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.warehouses = warehouses;
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeUninitialized(long bookId) {
        if (bookId <= 0) throw new IllegalArgumentException("账本不存在");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT site_code,warehouse_id,status FROM noon_inventory_book WHERE book_id=? FOR UPDATE", bookId);
        if (rows.size() != 1) throw new IllegalArgumentException("账本不存在");
        Map<String, Object> book = rows.get(0);
        guard.requireSite((String) book.get("site_code"));
        if (!"INITIALIZING".equals(book.get("status"))) throw new IllegalArgumentException("已初始化账本暂不支持删除");
        long warehouseId = ((Number) book.get("warehouse_id")).longValue();
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM noon_inventory_book_event WHERE book_id=?", Integer.class, bookId);
        if (count == null || count != 0) throw new IllegalArgumentException("账本已产生库存记录，暂不支持删除");
        if (jdbc.update("DELETE FROM noon_inventory_book WHERE book_id=? AND status='INITIALIZING'", bookId) != 1)
            throw new IllegalStateException("账本删除失败");
        warehouses.delete(warehouseId);
    }
}
