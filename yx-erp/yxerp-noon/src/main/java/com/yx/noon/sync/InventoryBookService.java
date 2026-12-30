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
    private NoonRtvConfirmationService rtv;
    @org.springframework.beans.factory.annotation.Autowired
    public void setRtv(NoonRtvConfirmationService rtv) { this.rtv = rtv; }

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

    @Transactional(readOnly = true)
    public byte[] differences(long id, long snapshotId, boolean positiveLossOnly) throws java.io.IOException {
        var data=book(id,false);
        return InventoryDifferenceReport.export(jdbc,data,snapshotId,asOf(data,snapshotId),positiveLossOnly);
    }

    @Transactional(readOnly = true)
    public Object losses(long id,long snapshotId) throws JsonProcessingException {
        var data=book(id,false);
        var plan=asOf(data,snapshotId);
        var summary=BookMovements.losses(jdbc,data,snapshotId);
        Map<String,Integer> expected=new TreeMap<>();
        Map<String,String> keys=new HashMap<>();
        jdbc.query("""
                SELECT TRIM(p.partner_sku),s.sku_code FROM md_partner_sku p JOIN md_sku s ON s.id=p.sku_id
                WHERE p.site_code IN ('SHARED',?) AND p.business_model='noon'
                """,r->{keys.put(r.getString(1),r.getString(2));},data.get("site_code"));
        plan.quantities().forEach((sku,q)->expected.merge(keys.getOrDefault(sku,sku),q,Integer::sum));
        return Map.of("items",summary.items(),"note",summary.note()+" 计算待核 "+plan.issues().size()+" 项。","expected",expected);
    }

    InventoryBookInitializationPlanner.Plan asOf(Map<String,Object> data,long run) throws JsonProcessingException {
        String site=data.get("site_code").toString();
        var times=jdbc.queryForList("SELECT captured_at FROM noon_fbn_sync_run WHERE site_code=? AND id=?",java.sql.Timestamp.class,site,run);
        if(times.size()!=1) throw new IllegalArgumentException("找不到本站点快照");
        Instant end=times.get(0).toLocalDateTime().atZone(ZoneId.of("Asia/Shanghai")).toInstant();
        boolean zero="ZERO".equals(data.get("opening_mode"));
        Instant start=zero?null:Instant.parse(data.get("opening_at").toString());
        if(start!=null && start.isAfter(end)) throw new IllegalArgumentException("请选择建仓起点之后的快照");
        Map<String,Integer> opening=zero?Map.of():json.readValue(data.get("opening_quantities").toString(),new TypeReference<>() {});
        var plan=planner.replay(site,start,opening,end);
        if(!Boolean.TRUE.equals(data.get("include_rtv")) && !(data.get("include_rtv") instanceof Number n && n.intValue()==1)) return plan;
        var result=InventoryBookReplay.calculate(plan.quantities(),start,end,rtv.events(site));
        var events=new ArrayList<>(plan.events());
        events.addAll(result.events());
        return new InventoryBookInitializationPlanner.Plan(start,end,result.quantities(),events,plan.issues());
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
        if (!Set.of("TRIAL","REVIEW","INITIALIZING").contains(book.get("status")))
            throw new IllegalArgumentException("实收仓状态无效");
        return book;
    }

    public void refresh(long id) throws JsonProcessingException {
        calculate(id, false);
    }

    /** 根据当前来源和该仓已处理事件的差额更新库存；来源检查仍会读取历史记录。 */
    public void update(long id) throws JsonProcessingException {
        calculate(id, true);
    }

    private void calculate(long id, boolean incremental) throws JsonProcessingException {
        var book = book(id, true);
        if (incremental && "INITIALIZING".equals(book.get("status")))
            throw new IllegalArgumentException("仓库尚未初始化");
        if (incremental && book.get("quantities") != null)
            throw new IllegalArgumentException("该仓库尚未写入库存，请先使用从头重新计算");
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
        if (Boolean.TRUE.equals(book.get("include_rtv")) || (book.get("include_rtv") instanceof Number n && n.intValue() == 1)) {
            var extra = rtv.events(site);
            var result = InventoryBookReplay.calculate(plan.quantities(), plan.start(), plan.end(), extra);
            var allEvents = new ArrayList<>(plan.events());
            allEvents.addAll(result.events());
            plan = new InventoryBookInitializationPlanner.Plan(plan.start(), plan.end(), result.quantities(), allEvents, plan.issues());
        }
        var old = new HashMap<Key,InventoryBookReplay.Event>();
        for (var row : jdbc.queryForList("SELECT source_type,source_id,partner_sku,qty_change,occurred_at FROM noon_inventory_book_event WHERE book_id=?", id)) {
            Key key = new Key((String) row.get("source_type"), (String) row.get("source_id"));
            old.put(key, new InventoryBookReplay.Event(key.type(), key.id(), (String) row.get("partner_sku"),
                    ((Number) row.get("qty_change")).intValue(), Instant.parse((String) row.get("occurred_at"))));
        }
        var quantities = new HashMap<>(plan.quantities());
        Map<String,Integer> delta = new HashMap<>();
        var issues = new ArrayList<>(plan.issues());
        var replacementKeys = new HashSet<Key>();
        List<Object[]> inserts = new ArrayList<>();
        for (var event : plan.events()) {
            Key key = new Key(event.type(), event.id());
            if (old.remove(key, event)) continue;
            var previous = old.get(key);
            if (previous != null) delta.merge(previous.sku(), -previous.change(), Math::addExact);
            delta.merge(event.sku(), event.change(), Math::addExact);
            replacementKeys.add(key);
            inserts.add(new Object[]{id,event.type(),event.id(),event.sku(),event.change(),event.occurredAt().toString()});
        }
        // A later order status can hide a delivery. Keep its posted deduction until
        // a separate inventory movement documents the return.
        var remaining = old.entrySet().iterator();
        int retainedSales = 0;
        var beforeOpening = plan.start()==null ? Set.<String>of() : new HashSet<>(jdbc.queryForList(
                "SELECT item_nr FROM noon_fbn_movement WHERE site_code=? AND transaction_type='Customer Shipment' AND posted_date<=?",
                String.class,site,plan.start().atZone(BookMovements.zone(site)).toLocalDate()));
        while (remaining.hasNext()) {
            var entry = remaining.next();
            var event = entry.getValue();
            if ("SALE".equals(event.type()) && !beforeOpening.contains(event.id()) && !replacementKeys.contains(entry.getKey())) {
                quantities.merge(event.sku(), event.change(), Math::addExact);
                remaining.remove();
                retainedSales++;
            } else if (incremental && "ASN".equals(event.type()) && !replacementKeys.contains(entry.getKey())
                    && issues.stream().anyMatch(issue -> event.id().startsWith(issueAsnPrefix(issue)))) {
                remaining.remove();
            }
        }
        if (retainedSales > 0)
            issues.add("保留 " + retainedSales + " 条已确认销售扣减，当前销售明细未重现，请核对库存流水");
        for (var entry : old.entrySet()) {
            if (!replacementKeys.contains(entry.getKey()))
                delta.merge(entry.getValue().sku(), -entry.getValue().change(), Math::addExact);
        }
        if (!old.isEmpty()) jdbc.batchUpdate("DELETE FROM noon_inventory_book_event WHERE book_id=? AND source_type=? AND source_id=?",
                old.keySet().stream().map(k -> new Object[]{id,k.type(),k.id()}).toList());
        if (!inserts.isEmpty()) jdbc.batchUpdate("""
                INSERT INTO noon_inventory_book_event(book_id,source_type,source_id,partner_sku,qty_change,occurred_at)
                VALUES(?,?,?,?,?,?)
                """, inserts);
        long warehouseId = ((Number) book.get("warehouse_id")).longValue();
        if (incremental) applyStockDelta(warehouseId, site, delta);
        else writeStock(warehouseId, site, quantities, issues);
        jdbc.update("UPDATE noon_inventory_book SET quantities=NULL,issues=?,status=?,calculated_at=? WHERE book_id=?",
                json.writeValueAsString(issues), issues.isEmpty() ? "TRIAL" : "REVIEW",
                LocalDateTime.ofInstant(plan.end(), ZoneId.of("Asia/Shanghai")), id);
    }

    private static String issueAsnPrefix(String issue) {
        if (!issue.startsWith("ASN ")) return "\u0000";
        int end = issue.indexOf('：');
        return end < 5 ? "\u0000" : issue.substring(4, end) + ":";
    }

    private void applyStockDelta(long warehouseId, String site, Map<String,Integer> delta) {
        delta.entrySet().removeIf(e -> e.getValue() == 0);
        if (delta.isEmpty()) return;
        var mappings = new HashMap<String,Long>();
        var counts = new HashMap<Long,Integer>();
        for (var row : jdbc.queryForList("SELECT partner_sku,sku_id FROM md_partner_sku WHERE ? IN (site_code, CASE WHEN site_code='SHARED' THEN 'AE' END, CASE WHEN site_code='SHARED' THEN 'SA' END) AND business_model='noon'", site)) {
            long sku = ((Number) row.get("sku_id")).longValue();
            mappings.put((String) row.get("partner_sku"), sku);
            counts.merge(sku, 1, Integer::sum);
        }
        for (var entry : new TreeMap<>(delta).entrySet()) {
            Long sku = mappings.get(entry.getKey());
            if (sku == null || counts.get(sku) != 1)
                throw new IllegalStateException(entry.getKey() + "：商品映射缺失或不唯一，库存未更新");
            jdbc.update("INSERT INTO inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE qty_available=qty_available+VALUES(qty_available)", sku, warehouseId, site, entry.getValue());
        }
    }

    private void writeStock(long warehouseId, String site, Map<String,Integer> quantities, List<String> issues) {
        Map<String,Long> skuIds = new HashMap<>();
        for (var row : jdbc.queryForList("""
                SELECT partner_sku,sku_id FROM md_partner_sku WHERE ? IN (site_code, CASE WHEN site_code='SHARED' THEN 'AE' END, CASE WHEN site_code='SHARED' THEN 'SA' END) AND business_model='noon'
                """, site)) {
            skuIds.put((String) row.get("partner_sku"), ((Number) row.get("sku_id")).longValue());
        }
        Map<Long,Long> aliases = new HashMap<>();
        for (Long skuId : skuIds.values()) aliases.merge(skuId, 1L, Long::sum);
        List<Object[]> stock = new ArrayList<>();
        boolean unresolved = false;
        for (var entry : new TreeMap<>(quantities).entrySet()) {
            Long skuId = skuIds.get(entry.getKey());
            if (skuId == null || aliases.get(skuId) != 1) {
                unresolved = true;
                issues.add(entry.getKey() + "：商品映射缺失或不唯一，未写入库存");
                continue;
            }
            stock.add(new Object[]{skuId, warehouseId, site, entry.getValue()});
        }
        if (unresolved && !jdbc.queryForList("SELECT id FROM inv_stock_ledger WHERE warehouse_id=? AND site_code=? FOR UPDATE", Long.class, warehouseId, site).isEmpty())
            throw new IllegalStateException("存在商品映射问题，已保留原库存，请先核对");
        clearStock(warehouseId, site);
        if (!stock.isEmpty()) jdbc.batchUpdate("""
                INSERT INTO inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available)
                VALUES (?,?,?,?)
                """, stock);
    }

    private void clearStock(long warehouseId, String site) {
        var otherStock = jdbc.queryForList("""
                SELECT id FROM inv_stock_ledger WHERE warehouse_id=?
                  AND (site_code<>? OR qty_reserved<>0 OR qty_in_transit<>0 OR qty_unsellable<>0)
                FOR UPDATE
                """, Long.class, warehouseId, site);
        if (!otherStock.isEmpty()) throw new IllegalStateException("仓库有其他业务库存，请核对后处理");
        jdbc.update("DELETE FROM inv_stock_ledger WHERE warehouse_id=? AND site_code=?", warehouseId, site);
    }

    @Transactional(readOnly = true)
    public Comparison compare(long id, Long snapshotId) throws JsonProcessingException {
        var book = book(id,false);
        String site = (String) book.get("site_code");
        if (book.get("issues")==null) throw new IllegalArgumentException("请先更新账本");
        if (snapshotId==null) {
            var latest = jdbc.queryForList("SELECT id FROM noon_fbn_sync_run WHERE site_code=? ORDER BY captured_at DESC,id DESC LIMIT 1", Long.class,site);
            if (!latest.isEmpty()) snapshotId = latest.get(0);
        }
        var snapshot = snapshotId==null ? null : openings.load(site,snapshotId);
        Map<String,Integer> current = new TreeMap<>();
        if (book.get("quantities") != null) {
            current.putAll(json.readValue(book.get("quantities").toString(), new TypeReference<Map<String,Integer>>() {}));
        } else {
            jdbc.query("""
                    SELECT COALESCE(p.partner_sku,s.sku_code) AS partner_sku,l.qty_available
                    FROM inv_stock_ledger l JOIN md_sku s ON s.id=l.sku_id
                    LEFT JOIN md_partner_sku p ON (p.site_code=l.site_code OR (p.site_code='SHARED' AND l.site_code IN ('AE','SA'))) AND p.business_model='noon' AND p.sku_id=l.sku_id
                    WHERE l.warehouse_id=? AND l.site_code=?
                    """, rs -> { current.put(rs.getString("partner_sku"), rs.getInt("qty_available")); },
                    ((Number) book.get("warehouse_id")).longValue(), site);
        }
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
        clearStock(((Number) book.get("warehouse_id")).longValue(), (String) book.get("site_code"));
        jdbc.update("DELETE FROM noon_inventory_book_event WHERE book_id=?", id);
        if (jdbc.update("DELETE FROM noon_inventory_book WHERE book_id=?", id)!=1)
            throw new IllegalStateException("删除账本失败");
        warehouses.delete(((Number) book.get("warehouse_id")).longValue());
    }
}
