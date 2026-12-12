package com.yx.noon.sync;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.masterdata.WarehouseService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class InventoryBookRemovalServiceTest {
    @Test void removesOnlyRequestedPendingBookAndWarehouse() {
        var db=mock(JdbcTemplate.class); var guard=mock(SiteAuthGuard.class); var warehouses=mock(WarehouseService.class);
        when(db.queryForList(contains("FOR UPDATE"),eq(3L))).thenReturn(List.of(Map.of("site_code","AE","warehouse_id",9L,"status","INITIALIZING")));
        when(db.queryForObject(contains("noon_inventory_book_event"),eq(Integer.class),eq(3L))).thenReturn(0);
        when(db.update(contains("DELETE FROM noon_inventory_book"),eq(3L))).thenReturn(1);
        new InventoryBookRemovalService(db,guard,warehouses).removeUninitialized(3);
        verify(guard).requireSite("AE"); verify(warehouses).delete(9);
    }
    @Test void doesNotDeleteAnInitializedBook() {
        var db=mock(JdbcTemplate.class); var warehouses=mock(WarehouseService.class);
        when(db.queryForList(contains("FOR UPDATE"),eq(3L))).thenReturn(List.of(Map.of("site_code","AE","warehouse_id",9L,"status","READY")));
        assertThrows(IllegalArgumentException.class, () -> new InventoryBookRemovalService(db,mock(SiteAuthGuard.class),warehouses).removeUninitialized(3));
        verifyNoInteractions(warehouses); verify(db,never()).update(contains("DELETE FROM noon_inventory_book"),eq(3L));
    }
}
