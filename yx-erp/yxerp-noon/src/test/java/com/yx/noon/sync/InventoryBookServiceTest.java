package com.yx.noon.sync;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.masterdata.WarehouseService;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class InventoryBookServiceTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final SiteAuthGuard guard = mock(SiteAuthGuard.class);
    private final WarehouseService warehouses = mock(WarehouseService.class);
    private final InventoryBookInitializationPlanner planner = mock(InventoryBookInitializationPlanner.class);
    private final InventoryBookOpeningLoader loader = mock(InventoryBookOpeningLoader.class);
    private final InventoryBookService service = new InventoryBookService(db,guard,
            mock(InventoryBookCreationService.class),planner,loader,warehouses);
    private final Instant time = Instant.parse("2026-01-01T10:00:00Z");

    private void setupBook() {
        when(db.queryForList(contains("JOIN md_warehouse"),eq(3L))).thenReturn(List.of(Map.of(
                "site_code","AE","warehouse_id",11L,"warehouse_status","INACTIVE","status","TRIAL",
                "opening_mode","ZERO","quantities","{\"S\":4}","issues","[]")));
    }

    @Test void defaultsToLatestAndPreservesUnmatchedAndPlatformOnly() throws Exception {
        setupBook();
        when(db.queryForList(contains("ORDER BY captured_at"),eq(Long.class),eq("AE"))).thenReturn(List.of(5L));
        when(loader.load("AE",5L)).thenReturn(new InventoryBookOpeningLoader.Opening(time,Map.of("P",2)));
        var result = service.compare(3,null);
        assertEquals(5L,result.snapshotId());
        assertEquals(List.of(new InventoryBookService.Row("P",0,2,-2,true),
                new InventoryBookService.Row("S",4,0,4,false)),result.rows());
        verify(guard).requireSite("AE");
    }

    private void setupEvent(int previous) {
        setupBook();
        when(db.queryForList(contains("FROM noon_inventory_book_event"),eq(3L))).thenReturn(List.of(Map.of(
                "source_type","ASN","source_id","1","partner_sku","S","qty_change",previous,"occurred_at",time.toString())));
        var event = new InventoryBookReplay.Event("ASN","1","S",4,time);
        when(planner.plan(eq("AE"),eq("ZERO"),isNull(),any())).thenReturn(
                new InventoryBookInitializationPlanner.Plan(null,time,Map.of("S",4),List.of(event),List.of()));
    }

    @Test void usesFrozenOpeningAfterSameDaySnapshotReplacement() throws Exception {
        when(db.queryForList(contains("JOIN md_warehouse"),eq(3L))).thenReturn(List.of(Map.of(
                "site_code","AE","warehouse_id",11L,"warehouse_status","INACTIVE","status","TRIAL",
                "opening_mode","SNAPSHOT","opening_snapshot_id",5L,"opening_at",time.toString(),
                "opening_quantities","{\"S\":4}")));
        when(planner.replay(eq("AE"),eq(time),eq(Map.of("S",4)),any())).thenReturn(
                new InventoryBookInitializationPlanner.Plan(time,time,Map.of("S",4),List.of(),List.of()));
        service.refresh(3);
        verifyNoInteractions(loader);
        verify(planner).replay(eq("AE"),eq(time),eq(Map.of("S",4)),any());
    }

    @Test void identicalRefreshDoesNotPostAgain() throws Exception {
        setupEvent(4);
        when(db.queryForList(contains("FROM md_partner_sku"),eq("AE")))
                .thenReturn(List.of(Map.of("partner_sku","S","sku_id",21L)));
        service.refresh(3);
        verify(db,never()).batchUpdate(contains("noon_inventory_book_event"),anyList());
        verify(db).batchUpdate(contains("INSERT INTO inv_stock_ledger"),argThat((List<Object[]> rows) ->
                Arrays.equals(rows.get(0),new Object[]{21L,11L,"AE",4})));
        verify(db).update(contains("SET quantities=NULL"),eq("[]"),eq("TRIAL"),any(),eq(3L));
    }

    @Test void repeatedRefreshKeepsDeliveryWhenOrderNoLongerShowsDelivered() throws Exception {
        setupBook();
        when(db.queryForList(contains("FROM noon_inventory_book_event"),eq(3L))).thenReturn(List.of(Map.of(
                "source_type","SALE","source_id","item-1","partner_sku","S","qty_change",-1,"occurred_at",time.toString())));
        when(planner.plan(eq("AE"),eq("ZERO"),isNull(),any())).thenReturn(
                new InventoryBookInitializationPlanner.Plan(null,time,Map.of("S",10),List.of(),List.of()));
        when(db.queryForList(contains("FROM md_partner_sku"),eq("AE")))
                .thenReturn(List.of(Map.of("partner_sku","S","sku_id",21L)));
        service.refresh(3);
        service.refresh(3);
        verify(db,never()).batchUpdate(contains("noon_inventory_book_event"),anyList());
        verify(db,times(2)).batchUpdate(contains("INSERT INTO inv_stock_ledger"),argThat((List<Object[]> rows) ->
                Arrays.equals(rows.get(0),new Object[]{21L,11L,"AE",9})));
        verify(db,times(2)).update(contains("SET quantities=NULL"),contains("已确认销售"),eq("REVIEW"),any(),eq(3L));
    }

    @Test void replacesCorrectedEventForOneBook() throws Exception {
        setupEvent(2);
        service.refresh(3);
        var order = inOrder(db);
        order.verify(db).batchUpdate(startsWith("DELETE"),argThat((List<Object[]> rows) ->
                Arrays.equals(rows.get(0),new Object[]{3L,"ASN","1"})));
        order.verify(db).batchUpdate(startsWith("INSERT"),argThat((List<Object[]> rows) ->
                Arrays.equals(rows.get(0),new Object[]{3L,"ASN","1","S",4,time.toString()})));
    }

    @Test void manualUpdatePostsOnlyTheDifference() throws Exception {
        setupEvent(2);
        when(db.queryForList(contains("JOIN md_warehouse"),eq(3L))).thenReturn(List.of(Map.of(
                "site_code","AE","warehouse_id",11L,"status","TRIAL","opening_mode","ZERO")));
        when(db.queryForList(contains("FROM md_partner_sku"),eq("AE")))
                .thenReturn(List.of(Map.of("partner_sku","S","sku_id",21L)));
        service.update(3);
        verify(db).update(contains("ON DUPLICATE KEY UPDATE qty_available"),eq(21L),eq(11L),eq("AE"),eq(2));
        verify(db,never()).update(contains("DELETE FROM inv_stock_ledger"),any(),any());
    }

    @Test void manualUpdateDoesNotPostUnchangedEventAgain() throws Exception {
        setupEvent(4);
        when(db.queryForList(contains("JOIN md_warehouse"),eq(3L))).thenReturn(List.of(Map.of(
                "site_code","AE","warehouse_id",11L,"status","TRIAL","opening_mode","ZERO")));
        service.update(3);
        verify(db,never()).update(contains("ON DUPLICATE KEY UPDATE qty_available"),any(),any(),any(),any());
    }

    @Test void legacyBookMustBeRecalculatedBeforeIncrementalUpdate() throws Exception {
        setupBook();
        assertThrows(IllegalArgumentException.class, () -> service.update(3));
        verifyNoInteractions(planner);
    }

    @Test void manualUpdateDeductsNewDeliveredSaleOnce() throws Exception {
        when(db.queryForList(contains("JOIN md_warehouse"),eq(3L))).thenReturn(List.of(Map.of(
                "site_code","AE","warehouse_id",11L,"status","TRIAL","opening_mode","ZERO")));
        when(db.queryForList(contains("FROM noon_inventory_book_event"),eq(3L))).thenReturn(List.of());
        when(db.queryForList(contains("FROM md_partner_sku"),eq("AE"))).thenReturn(List.of(Map.of("partner_sku","S","sku_id",21L)));
        var event = new InventoryBookReplay.Event("SALE","item-1","S",-1,time);
        when(planner.plan(eq("AE"),eq("ZERO"),isNull(),any())).thenReturn(
                new InventoryBookInitializationPlanner.Plan(null,time,Map.of("S",-1),List.of(event),List.of()));
        service.update(3);
        verify(db).update(contains("ON DUPLICATE KEY UPDATE qty_available"),eq(21L),eq(11L),eq("AE"),eq(-1));
    }

    @Test void manualUpdateUsesOriginalSnapshotBoundary() throws Exception {
        when(db.queryForList(contains("JOIN md_warehouse"),eq(3L))).thenReturn(List.of(Map.of(
                "site_code","AE","warehouse_id",11L,"status","TRIAL","opening_mode","SNAPSHOT",
                "opening_snapshot_id",5L,"opening_at",time.toString(),"opening_quantities","{\"S\":4}")));
        when(planner.replay(eq("AE"),eq(time),eq(Map.of("S",4)),any())).thenReturn(
                new InventoryBookInitializationPlanner.Plan(time,time,Map.of("S",4),List.of(),List.of()));
        service.update(3);
        verify(planner).replay(eq("AE"),eq(time),eq(Map.of("S",4)),any());
        verifyNoInteractions(loader);
    }

    @Test void deletesOnlyOwnedTrialWarehouse() {
        setupBook();
        when(db.update("DELETE FROM noon_inventory_book WHERE book_id=?",3L)).thenReturn(1);
        service.remove(3);
        verify(db).update("DELETE FROM inv_stock_ledger WHERE warehouse_id=? AND site_code=?",11L,"AE");
        verify(db).update("DELETE FROM noon_inventory_book_event WHERE book_id=?",3L);
        verify(warehouses).delete(11L);
    }

    @Test void rejectsUnauthorizedRemovalBeforeWrites() {
        setupBook();
        doThrow(new SecurityException()).when(guard).requireSite("AE");
        assertThrows(SecurityException.class,()->service.remove(3));
        verifyNoInteractions(warehouses);
        verify(db,never()).update(anyString(),eq(3L));
    }
}
