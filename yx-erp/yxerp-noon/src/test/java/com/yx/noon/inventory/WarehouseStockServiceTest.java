package com.yx.noon.inventory;

import com.yx.framework.security.site.SiteAuthGuard;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WarehouseStockServiceTest {
    @Test void filtersWarehouseAndLiteralSkuAndRespectsSiteAuthorization() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:warehouseStock;MODE=MySQL;DB_CLOSE_DELAY=-1");
        JdbcTemplate db = new JdbcTemplate(ds);
        db.execute("CREATE TABLE md_warehouse(id BIGINT, site_code VARCHAR(10))");
        db.execute("CREATE TABLE md_sku(id BIGINT, sku_code VARCHAR(100), name_en VARCHAR(100), name_ar VARCHAR(100), image_url VARCHAR(200))");
        db.execute("CREATE TABLE inv_stock_ledger(sku_id BIGINT, warehouse_id BIGINT, site_code VARCHAR(10), qty_available INT, qty_in_transit INT, qty_reserved INT, qty_unsellable INT)");
        db.execute("CREATE TABLE noon_opening_proposal(warehouse_id BIGINT, site_code VARCHAR(10), proposal_no VARCHAR(50), snapshot_at TIMESTAMP, confirmed_at TIMESTAMP, status VARCHAR(20))");
        db.execute("CREATE TABLE noon_fbn_sync_run(id BIGINT, site_code VARCHAR(10), captured_at TIMESTAMP)");
        db.update("INSERT INTO md_warehouse VALUES (1,'AE'),(2,'AE'),(3,'SA')");
        db.update("INSERT INTO md_sku VALUES (1,'A_1','Speaker',NULL,'image.png'),(2,'AB1','Other',NULL,NULL)");
        db.update("INSERT INTO inv_stock_ledger VALUES (1,1,'AE',7,2,1,3),(2,1,'AE',4,0,0,0),(1,2,'AE',99,0,0,0),(1,3,'SA',88,0,0,0)");
        SiteAuthGuard guard = mock(SiteAuthGuard.class);
        when(guard.requireSite("AE")).thenReturn("AE");
        when(guard.requireSite("SA")).thenThrow(new SecurityException("denied"));
        InboundService service = new InboundService(db, guard, mock(InventoryAudit.class));
        db.update("INSERT INTO noon_opening_proposal VALUES (1,'AE','first','2026-12-08 12:00:00','2026-12-09 12:00:00','CONFIRMED'),(1,'AE','first','2026-12-08 12:00:00',NULL,'PENDING'),(2,'AE','other','2026-12-08 12:00:00',NULL,'CONFIRMED')");
        db.update("INSERT INTO noon_fbn_sync_run VALUES (42,'AE','2026-12-08 12:00:00')");
        var sources = service.warehouseOpeningSources(1);
        assertEquals(1, sources.size());
        assertEquals(1L, ((Number) sources.get(0).get("confirmedCount")).longValue());
        assertEquals(42L, ((Number) sources.get(0).get("runId")).longValue());
        assertThrows(SecurityException.class, () -> service.warehouseOpeningSources(3));
        var page = service.warehouseStock(1, "A_1", 0, 10);
        assertEquals(1, page.total());
        assertEquals("image.png", page.rows().get(0).imageUrl());
        assertEquals(7, page.rows().get(0).qtyAvailable());
        assertEquals(2, page.rows().get(0).qtyInTransit());
        assertEquals(2, service.warehouseStock(1, "", 0, 1).total());
        assertEquals(1, service.warehouseStock(1, "", 1, 1).rows().size());
        assertThrows(SecurityException.class, () -> service.warehouseStock(3, "", 0, 10));
    }
}
