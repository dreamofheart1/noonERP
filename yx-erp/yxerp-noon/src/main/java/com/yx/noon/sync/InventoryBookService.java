package com.yx.noon.sync;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.masterdata.WarehouseService;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 独立试算账本。每次从期初重算，保留未变化事件，允许平台补录或更正。 */
@Service
@Transactional(rollbackFor = Exception.class)
public class InventoryBookService {
    public record Row(String sku, int quantity, int platform, long difference, boolean matched) {}
    public record Comparison(Long snapshotId, Instant capturedAt, List<Row> rows, List<String> issues) {}
    private record Key(String type, String id) {}
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    private final InventoryBookCreationService creation;
    private final InventoryBookInitializationPlanner planner;
    private final InventoryBookOpeningLoader openings;
    private final WarehouseService warehouses;
    private final ObjectMapper json = new ObjectMapper();

    public InventoryBookService(JdbcTemplate jdbc, SiteAuthGuard guard, InventoryBookCreationService creation,
            InventoryBookInitializationPlanner planner, InventoryBookOpeningLoader openings, WarehouseService warehouses) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.creation = creation;
        this.planner = planner;
        this.openings = openings;
        this.warehouses = warehouses;
    }

    @Transactional(readOnly = true)
    public List<Map<String,Object>> list(String siteCode) {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        return jdbc.queryForList("""
                SELECT b.book_id,b.warehouse_id,b.opening_snapshot_id,b.status,b.calculated_at,
                       JSON_LENGTH(b.issues) AS issue_count,w.warehouse_code,w.warehouse_name
                FROM noon_inventory_book b JOIN md_warehouse w ON w.id=b.warehouse_id AND w.site_code=b.site_code
                WHERE b.site_code=? ORDER BY b.book_id DESC
                """, site);
    }

    public long create(InventoryBookCreationService.Request request) throws JsonProcessingException {
        long warehouse = creation.createPending(request);
        long id = jdbc.queryForObject("SELECT book_id FROM noon_inventory_book WHERE warehouse_id=?", Long.class, warehouse);
        refresh(id);
        return id;
    }

    private Map<String,Object> book(long id, boolean lock) {
        var rows = jdbc.queryForList("""
                SELECT b.*,w.status AS warehouse_status FROM noon_inventory_book b
                JOIN md_warehouse w ON w.id=b.warehouse_id AND w.site_code=b.site_code AND w.is_fbn=1
                WHERE b.book_id=?
                """ + (lock ? " FOR UPDATE" : ""), id);
        if (rows.size()!=1) throw new IllegalArgumentException("实收账本不存在");
        var book = rows.get(0);
        guard.requireSite((String) book.get("site_code"));
        if (!Set.of("TRIAL","REVIEW","INITIALIZING").contains(book.get("status"))
                || !"INACTIVE".equals(book.get("warehouse_status")))
            throw new IllegalArgumentException("仅支持停用状态的独立试算仓");
        return book;
    }

    public void refresh(long id) throws JsonProcessingException {
        var book = book(id, true);
        Number snapshot = (Number) book.get("opening_snapshot_id");
        String site = (String) book.get("site_code");
        InventoryBookInitializationPlanner.Plan plan;
        if ("SNAPSHOT".equals(book.get("opening_mode")) && snapshot != null) {
            InventoryBookOpeningLoader.Opening opening;
            if ("INITIALIZING".equals(book.get("status"))) {
                opening = openings.load(site, snapshot.longValue());
                jdbc.update("UPDATE noon_inventory_book SET opening_at=?,opening_quantities=? WHERE book_id=?",
                        opening.capturedAt().toString(), json.writeValueAsString(opening.quantities()), id);
            } else {
                if (book.get("opening_at")==null || book.get("opening_quantities")==null)
                    throw new IllegalArgumentException("账本期初缺失，请核对");
                opening = new InventoryBookOpeningLoader.Opening(Instant.parse(book.get("opening_at").toString()),
                        json.readValue(book.get("opening_quantities").toString(), new TypeReference<>() {}));
            }
            plan = planner.replay(site, opening.capturedAt(), opening.quantities(), Instant.now());
        } else {
            plan = planner.plan(site, (String) book.get("opening_mode"),
                    snapshot == null ? null : snapshot.longValue(), Instant.now());
        }
        var old = new HashMap<Key,InventoryBookReplay.Event>();
        for (var row : jdbc.queryForList("SELECT source_type,source_id,partner_sku,qty_change,occurred_at FROM noon_inventory_book_event WHERE book_id=?", id)) {
            Key key = new Key((String) row.get("source_type"), (String) row.get("source_id"));
            old.put(key, new InventoryBookReplay.Event(key.type(), key.id(), (String) row.get("partner_sku"),
                    ((Number) row.get("qty_change")).intValue(), Instant.parse((String) row.get("occurred_at"))));
        }
        var quantities = new HashMap<>(plan.quantities());
        var issues = new ArrayList<>(plan.issues());
        var replacementKeys = new HashSet<Key>();
        List<Object[]> inserts = new ArrayList<>();
        for (var event : plan.events()) {
            Key key = new Key(event.type(), event.id());
            if (old.remove(key, event)) continue;
            replacementKeys.add(key);
            inserts.add(new Object[]{id,event.type(),event.id(),event.sku(),event.change(),event.occurredAt().toString()});
        }
        // A later order status can hide a delivery. Keep its posted deduction until
        // a separate inventory movement documents the return.
        var remaining = old.entrySet().iterator();
        int retainedSales = 0;
        while (remaining.hasNext()) {
            var entry = remaining.next();
            var event = entry.getValue();
            if ("SALE".equals(event.type()) && !replacementKeys.contains(entry.getKey())) {
                quantities.merge(event.sku(), event.change(), Math::addExact);
                remaining.remove();
                retainedSales++;
            }
        }
        if (retainedSales > 0)
            issues.add("保留 " + retainedSales + " 条已确认销售扣减，当前销售明细未重现，请核对库存流水");
        if (!old.isEmpty()) jdbc.batchUpdate("DELETE FROM noon_inventory_book_event WHERE book_id=? AND source_type=? AND source_id=?",
                old.keySet().stream().map(k -> new Object[]{id,k.type(),k.id()}).toList());
        if (!inserts.isEmpty()) jdbc.batchUpdate("""
                INSERT INTO noon_inventory_book_event(book_id,source_type,source_id,partner_sku,qty_change,occurred_at)
                VALUES(?,?,?,?,?,?)
                """, inserts);
        jdbc.update("UPDATE noon_inventory_book SET quantities=?,issues=?,status=?,calculated_at=? WHERE book_id=?",
                json.writeValueAsString(quantities), json.writeValueAsString(issues),
                issues.isEmpty() ? "TRIAL" : "REVIEW", LocalDateTime.ofInstant(plan.end(), ZoneId.of("Asia/Shanghai")), id);
    }

    @Transactional(readOnly = true)
    public Comparison compare(long id, Long snapshotId) throws JsonProcessingException {
        var book = book(id,false);
        String site = (String) book.get("site_code");
        if (book.get("quantities")==null) throw new IllegalArgumentException("请先更新账本");
        if (snapshotId==null) {
            var latest = jdbc.queryForList("SELECT id FROM noon_fbn_sync_run WHERE site_code=? ORDER BY captured_at DESC,id DESC LIMIT 1", Long.class,site);
            if (!latest.isEmpty()) snapshotId = latest.get(0);
        }
        var snapshot = snapshotId==null ? null : openings.load(site,snapshotId);
        Map<String,Integer> current = json.readValue(book.get("quantities").toString(),new TypeReference<>() {});
        List<String> issues = json.readValue(book.get("issues").toString(),new TypeReference<>() {});
        return new Comparison(snapshotId, snapshot==null ? null : snapshot.capturedAt(),
                differences(current, snapshot==null ? Map.of() : snapshot.quantities()), issues);
    }

    static List<Row> differences(Map<String,Integer> current, Map<String,Integer> platform) {
        var keys = new TreeSet<>(current.keySet());
        keys.addAll(platform.keySet());
        return keys.stream().map(sku -> {
            int quantity = current.getOrDefault(sku,0), actual = platform.getOrDefault(sku,0);
            return new Row(sku,quantity,actual,(long) quantity-actual,platform.containsKey(sku));
        }).toList();
    }

    public void remove(long id) {
        var book = book(id,true);
        jdbc.update("DELETE FROM noon_inventory_book_event WHERE book_id=?", id);
        if (jdbc.update("DELETE FROM noon_inventory_book WHERE book_id=?", id)!=1)
            throw new IllegalStateException("删除账本失败");
        warehouses.delete(((Number) book.get("warehouse_id")).longValue());
    }
}
