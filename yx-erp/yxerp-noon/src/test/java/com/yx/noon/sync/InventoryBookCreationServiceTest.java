package com.yx.noon.sync;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.masterdata.WarehouseService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class InventoryBookCreationServiceTest {
    @Test void rejectsSnapshotFromAnotherSiteBeforeCreatingWarehouse() {
        var db = mock(JdbcTemplate.class);
        var guard = mock(SiteAuthGuard.class);
        var warehouses = mock(WarehouseService.class);
        when(db.queryForList(anyString(), eq(Long.class), eq(42L), eq("AE"))).thenReturn(List.of());
        var service = new InventoryBookCreationService(db, guard, warehouses);
        assertThrows(IllegalArgumentException.class, () -> service.createPending(
                new InventoryBookCreationService.Request("AE", "X", "测试", "SNAPSHOT", 42L)));
        verify(guard).requireSite("AE");
        verifyNoInteractions(warehouses);
    }
    @Test void zeroModeCannotUseSnapshot() {
        var db = mock(JdbcTemplate.class);
        var warehouses = mock(WarehouseService.class);
        var service = new InventoryBookCreationService(db, mock(SiteAuthGuard.class), warehouses);
        assertThrows(IllegalArgumentException.class, () -> service.createPending(
                new InventoryBookCreationService.Request("AE", "X", "测试", "ZERO", 42L)));
        verifyNoInteractions(db, warehouses);
    }
}
