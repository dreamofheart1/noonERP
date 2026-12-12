package com.yx.noon.sync;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.yx.framework.security.site.SiteAuthGuard;
import java.sql.Timestamp;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class InventoryBookOpeningLoaderTest {
    @Test void aggregatesOnlyCompleteSnapshot() {
        var db = mock(JdbcTemplate.class); var guard = mock(SiteAuthGuard.class);
        var time = Timestamp.valueOf("2026-01-01 12:00:00");
        when(db.queryForList(contains("noon_fbn_sync_run"), eq(7L), eq("AE"))).thenReturn(List.of(Map.of("captured_at", time, "row_count", 2)));
        when(db.queryForList(contains("noon_fbn_inventory_snapshot"), eq("AE"), eq(time))).thenReturn(List.of(Map.of("partner_sku", "SKU", "saleable", 3), Map.of("partner_sku", "SKU", "saleable", 4)));
        assertEquals(7, new InventoryBookOpeningLoader(db, guard).load("AE", 7).quantities().get("SKU"));
        verify(guard).requireSite("AE");
    }
    @Test void rejectsIncompleteSnapshot() {
        var db = mock(JdbcTemplate.class); var time = Timestamp.valueOf("2026-01-01 12:00:00");
        when(db.queryForList(contains("noon_fbn_sync_run"), eq(7L), eq("AE"))).thenReturn(List.of(Map.of("captured_at", time, "row_count", 2)));
        when(db.queryForList(contains("noon_fbn_inventory_snapshot"), eq("AE"), eq(time))).thenReturn(List.of());
        assertThrows(IllegalArgumentException.class, () -> new InventoryBookOpeningLoader(db, mock(SiteAuthGuard.class)).load("AE", 7));
    }
}
