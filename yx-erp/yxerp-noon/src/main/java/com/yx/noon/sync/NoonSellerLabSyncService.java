package com.yx.noon.sync;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.yx.framework.security.site.SiteAuthGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Seller Lab 只读查询结果落库：FBN 库存快照与 Sales 明细。
 * 只写独立快照表，不覆盖 ERP 业务账表、不过账；按 (site, 平台键) 幂等 upsert。
 * 未同步/失败可见，空结果不当作 ERP 库存为 0。
 */
@Service
public class NoonSellerLabSyncService
{
    private final NoonSellerLabClient client;
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;

    public NoonSellerLabSyncService(NoonSellerLabClient client, JdbcTemplate jdbc, SiteAuthGuard guard)
    {
        this.client = client;
        this.jdbc = jdbc;
        this.guard = guard;
    }

    /** 手动/任务触发同步；siteCode 必须 AE/SA 且通过站点闸门。 */
    @Transactional(rollbackFor = Exception.class)
    public synchronized NoonSellerLabSyncResult syncFbnInventory(String siteCode)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        Timestamp dbStartedAt = jdbc.queryForObject("SELECT CURRENT_TIMESTAMP(3)", Timestamp.class);
        List<FbnInventoryRow> rows = client.listFbnInventory(site);
        int written = persistFbn(site, rows, dbStartedAt);
        return new NoonSellerLabSyncResult(site, "FBN_INVENTORY", rows.size(), written);
    }

    @Transactional(rollbackFor = Exception.class)
    public synchronized NoonSellerLabSyncResult syncSales(String siteCode, String fromDate, String toDate, int maxPages)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        List<SalesItemRow> rows = client.listSales(site, fromDate, toDate, maxPages);
        int written = persistSales(site, rows);
        return new NoonSellerLabSyncResult(site, "SALES", rows.size(), written, client.isLastSalesTruncated());
    }

    /**
     * 库存对比：官方快照行 vs 系统 FBN 仓台账。
     * 口径：系统只取 is_fbn=1 的仓库，按同站点 + sku_id 汇总（跨 FBN 仓合并），
     * 不再把本地仓计入；仓库码无法与平台匹配时标注不可比较，**不做差**。
     */
    public NoonSellerLabCompare compare(String siteCode, int offset, int limit)
    {
        return compare(siteCode, null, offset, limit);
    }

    public NoonSellerLabCompare compare(String siteCode, Long runId, int offset, int limit)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        if (offset < 0 || limit < 1 || limit > 200) throw new IllegalArgumentException("分页参数无效");
        List<Timestamp> snapshots = runId == null
                ? jdbc.queryForList("SELECT MAX(captured_at) FROM noon_fbn_sync_run WHERE site_code=?", Timestamp.class, site)
                : jdbc.queryForList("SELECT captured_at FROM noon_fbn_sync_run WHERE site_code=? AND id=?", Timestamp.class, site, runId);
        if (snapshots.size() != 1 || snapshots.get(0) == null) {
            if (runId == null) return new NoonSellerLabCompare(site, java.util.List.of(), 0);
            throw new IllegalArgumentException("快照不存在，请先同步平台库存");
        }
        Timestamp snapshot = snapshots.get(0);
        List<Long> bindings = jdbc.queryForList("SELECT b.noon_warehouse_id FROM noon_fbn_ledger_binding b JOIN md_warehouse w ON w.id=b.noon_warehouse_id AND w.site_code=b.site_code WHERE b.site_code=? AND w.is_fbn=1 AND w.status='ACTIVE'", Long.class, site);
        Long boundWarehouse = bindings.size() == 1 ? bindings.get(0) : null;
        // 1) 官方最新快照，按 partner_sku 汇总各仓（同 SKU 多仓相加），保留仓库清单
        String snapSql = "SELECT f.partner_sku,MAX(f.sku) AS noon_sku,s.id AS sku_id,s.sku_code,MAX(s.image_url) AS image_url,MAX(COALESCE(NULLIF(s.name_en,''),s.name_ar)) AS product_name,"
                + "SUM(f.saleable) AS official_saleable,SUM(f.non_saleable) AS official_non_saleable,"
                + "SUM(f.qty) AS official_qty,COUNT(DISTINCT f.warehouse_code) AS official_wh_count,"
                + "MAX(f.captured_at) AS captured_at,MAX(f.synced_at) AS synced_at "
                + "FROM noon_fbn_inventory_snapshot f "
                + "LEFT JOIN md_partner_sku p ON p.partner_sku=f.partner_sku AND p.site_code=f.site_code AND p.business_model='noon' "
                + "LEFT JOIN md_sku s ON s.id=p.sku_id "
                + "WHERE f.site_code=? AND f.captured_at=? "
                + "GROUP BY f.partner_sku,s.id,s.sku_code ";
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM (" + snapSql + ") fbn_rows", Long.class, site, snapshot);
        long platformTotal = total == null ? 0 : total;
        String missingWhere = " FROM inv_stock_ledger l JOIN md_sku s ON s.id=l.sku_id "
                + "WHERE l.site_code=? AND l.warehouse_id=? AND NOT EXISTS (SELECT 1 FROM md_partner_sku p JOIN noon_fbn_inventory_snapshot f "
                + "ON f.site_code=p.site_code AND f.partner_sku=p.partner_sku AND f.captured_at=? "
                + "WHERE p.site_code=l.site_code AND p.sku_id=l.sku_id AND p.business_model='noon') ";
        Long missingTotal = boundWarehouse == null ? 0L : jdbc.queryForObject("SELECT COUNT(*)" + missingWhere, Long.class, site, boundWarehouse, snapshot);
        snapSql += "ORDER BY f.partner_sku LIMIT ? OFFSET ?";
        List<NoonSellerLabCompare.Row> rows = jdbc.query(snapSql, (rs, i) ->
        {
            Long skuId = (Long) rs.getObject("sku_id");
            String skuCode = rs.getString("sku_code");
            String note = "";
            Integer avail = null, unsellable = null, transit = null;
            if (skuId == null || skuCode == null)
            {
                note = "系统未维护对应 SKU，无法比较（不按 0 处理）";
            }
            else if (boundWarehouse == null)
            {
                note = "站点未明确唯一 ERP FBN 虚拟仓，暂不可比较";
            }
            else if (jdbc.queryForObject("SELECT COUNT(*) FROM md_partner_sku WHERE site_code=? AND sku_id=? AND business_model='noon'", Integer.class, site, skuId) != 1 ||
                    jdbc.queryForObject("SELECT COUNT(*) FROM md_partner_sku WHERE site_code=? AND partner_sku=? AND business_model='noon'", Integer.class, site, rs.getString("partner_sku")) != 1)
            {
                note = "平台与系统商品映射有歧义，暂不可比较";
            }
            else
            {
                // 2) 系统只统计 FBN 仓（is_fbn=1），按 sku_id + site 汇总，避免本地仓参与相减
                java.util.Map<String, Object> led = jdbc.queryForMap(
                        "SELECT COALESCE(SUM(qty_available),0) AS a,COALESCE(SUM(qty_unsellable),0) AS u,"
                                + "COALESCE(SUM(qty_in_transit),0) AS t,COUNT(*) AS n "
                                + "FROM inv_stock_ledger l JOIN md_warehouse w ON w.id=l.warehouse_id "
                                + "WHERE l.sku_id=? AND l.site_code=? AND w.site_code=? AND w.is_fbn=1 AND w.id=?",
                        skuId, site, site, boundWarehouse);
                long n = ((Number) led.get("n")).longValue();
                if (n == 0)
                    note = "系统无 FBN 仓台账记录（未发生入库/直发收货），不可比较，差异不代表丢货";
                else
                {
                    avail = ((Number) led.get("a")).intValue();
                    unsellable = ((Number) led.get("u")).intValue();
                    transit = ((Number) led.get("t")).intValue();
                }
            }
            return new NoonSellerLabCompare.Row(
                    rs.getString("partner_sku"), rs.getString("noon_sku"), skuCode, rs.getString("image_url"), rs.getString("product_name"),
                    rs.getInt("official_saleable"), rs.getInt("official_non_saleable"), rs.getInt("official_qty"),
                    avail, unsellable, transit,
                    "FBN仓x" + rs.getInt("official_wh_count"), rs.getTimestamp("captured_at"), rs.getTimestamp("synced_at"), note);
        }, site, snapshot, limit, offset);
        int remaining = limit - rows.size();
        if (boundWarehouse != null && remaining > 0) {
            int missingOffset = (int) Math.max(0L, (long) offset - platformTotal);
            rows.addAll(jdbc.query("SELECT l.sku_id,s.sku_code,s.image_url,COALESCE(NULLIF(s.name_en,''),s.name_ar) AS product_name,"
                            + "l.qty_available,l.qty_unsellable,l.qty_in_transit,"
                            + "(SELECT MIN(p.partner_sku) FROM md_partner_sku p WHERE p.site_code=l.site_code AND p.sku_id=l.sku_id AND p.business_model='noon') AS partner_sku "
                            + missingWhere + "ORDER BY s.sku_code,l.sku_id LIMIT ? OFFSET ?",
                    (rs,i)->new NoonSellerLabCompare.Row(
                            rs.getString("partner_sku") == null ? rs.getString("sku_code") : rs.getString("partner_sku"), null,
                            rs.getString("sku_code"), rs.getString("image_url"), rs.getString("product_name"), 0, 0, 0,
                            rs.getInt("qty_available"), rs.getInt("qty_unsellable"), rs.getInt("qty_in_transit"), null, snapshot, null,
                            "快照未匹配，平台按 0 显示；请核对商品映射"), site, boundWarehouse, snapshot, remaining, missingOffset));
        }
        return new NoonSellerLabCompare(site, rows, platformTotal + (missingTotal == null ? 0 : missingTotal));
    }

    /** 保存过的完整同步批次，按同步时间倒序。 */
    public com.yx.noon.masterdata.PageResult<Map<String,Object>> fbnRuns(String siteCode,int offset,int limit) {
        String site=NoonSellerLabClient.requireSite(siteCode); guard.requireSite(site);
        if(offset<0 || limit<1 || limit>200) throw new IllegalArgumentException("分页参数无效");
        Long total=jdbc.queryForObject("SELECT COUNT(DISTINCT DATE(captured_at)) FROM noon_fbn_sync_run WHERE site_code=?",Long.class,site);
        var rows=jdbc.queryForList("SELECT r.id,r.site_code,r.captured_at,r.row_count FROM noon_fbn_sync_run r WHERE r.site_code=? AND NOT EXISTS (SELECT 1 FROM noon_fbn_sync_run newer WHERE newer.site_code=r.site_code AND DATE(newer.captured_at)=DATE(r.captured_at) AND (newer.captured_at>r.captured_at OR (newer.captured_at=r.captured_at AND newer.id>r.id))) ORDER BY r.captured_at DESC,r.id DESC LIMIT ? OFFSET ?",site,limit,offset);
        return new com.yx.noon.masterdata.PageResult<>(rows,total==null?0:total);
    }
    /** 仅返回指定批次的官方快照，不混入当前系统库存。 */
    public com.yx.noon.masterdata.PageResult<Map<String,Object>> fbnRunItems(String siteCode,long runId,int offset,int limit) {
        String site=NoonSellerLabClient.requireSite(siteCode); guard.requireSite(site);
        if(runId<=0 || offset<0 || limit<1 || limit>200) throw new IllegalArgumentException("查询参数无效");
        var runs=jdbc.queryForList("SELECT captured_at FROM noon_fbn_sync_run WHERE id=? AND site_code=?",java.sql.Timestamp.class,runId,site);
        if(runs.size()!=1) throw new IllegalArgumentException("快照批次不存在");
        Long total=jdbc.queryForObject("SELECT COUNT(*) FROM noon_fbn_inventory_snapshot WHERE site_code=? AND captured_at=?",Long.class,site,runs.get(0));
        var rows=jdbc.queryForList("SELECT f.partner_sku,f.sku,f.warehouse_code,f.saleable,f.non_saleable,f.qty, (SELECT CASE WHEN COUNT(DISTINCT p.sku_id)=1 THEN MAX(s.sku_code) ELSE NULL END FROM md_partner_sku p JOIN md_sku s ON s.id=p.sku_id WHERE p.site_code=f.site_code AND p.business_model='noon' AND TRIM(p.partner_sku)=TRIM(f.partner_sku)) AS sku_code, (SELECT CASE WHEN COUNT(DISTINCT p.sku_id)=1 THEN MAX(COALESCE(NULLIF(p.image_url,''),NULLIF(s.image_url,''))) ELSE NULL END FROM md_partner_sku p JOIN md_sku s ON s.id=p.sku_id WHERE p.site_code=f.site_code AND p.business_model='noon' AND TRIM(p.partner_sku)=TRIM(f.partner_sku)) AS image_url FROM noon_fbn_inventory_snapshot f WHERE f.site_code=? AND f.captured_at=? ORDER BY f.partner_sku,f.warehouse_code LIMIT ? OFFSET ?",site,runs.get(0),limit,offset);
        return new com.yx.noon.masterdata.PageResult<>(rows,total==null?0:total);
    }

    /** 系统虚拟仓有记录但最新平台批次找不到映射的商品；不将缺失推断为平台零库存。 */
    public List<Map<String, Object>> systemOnlyInventory(String siteCode) { return systemOnlyInventory(siteCode,null); }
    public List<Map<String, Object>> systemOnlyInventory(String siteCode, Long runId)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        Integer runs = jdbc.queryForObject("SELECT COUNT(*) FROM noon_fbn_sync_run WHERE site_code=?", Integer.class, site);
        if (runs == null || runs == 0) throw new IllegalArgumentException("该站点尚无新版库存快照，请先同步平台库存");
        Integer bound = jdbc.queryForObject("SELECT COUNT(*) FROM noon_fbn_ledger_binding b JOIN md_warehouse w ON w.id=b.noon_warehouse_id AND w.site_code=b.site_code WHERE b.site_code=? AND w.is_fbn=1 AND w.status='ACTIVE'", Integer.class, site);
        if (bound == null || bound != 1) throw new IllegalArgumentException("该站点尚未绑定启用的 Noon 实收仓");
        List<Timestamp> selected = runId == null
                ? jdbc.queryForList("SELECT MAX(captured_at) FROM noon_fbn_sync_run WHERE site_code=?",Timestamp.class,site)
                : jdbc.queryForList("SELECT captured_at FROM noon_fbn_sync_run WHERE site_code=? AND id=?",Timestamp.class,site,runId);
        if(selected.size()!=1 || selected.get(0)==null) throw new IllegalArgumentException("快照批次不存在");
        return jdbc.queryForList("SELECT s.sku_code,s.image_url,COALESCE(NULLIF(s.name_en,''),s.name_ar) AS product_name,p.partner_sku,l.qty_available,l.qty_unsellable "
                + "FROM inv_stock_ledger l JOIN noon_fbn_ledger_binding b ON b.site_code=l.site_code AND b.noon_warehouse_id=l.warehouse_id "
                + "JOIN md_warehouse w ON w.id=b.noon_warehouse_id AND w.site_code=b.site_code AND w.is_fbn=1 AND w.status='ACTIVE' "
                + "JOIN md_sku s ON s.id=l.sku_id "
                + "LEFT JOIN md_partner_sku p ON p.sku_id=l.sku_id AND p.site_code=l.site_code AND p.business_model='noon' "
                + "WHERE l.site_code=? AND (p.id IS NULL OR NOT EXISTS (SELECT 1 FROM noon_fbn_inventory_snapshot f "
                + "WHERE f.site_code=l.site_code AND f.partner_sku=p.partner_sku AND f.captured_at=?)) "
                + "ORDER BY s.sku_code,p.partner_sku LIMIT 201", site, selected.get(0));
    }

    /** Sales 列表：item_nr 作编号，按 (site, item_nr) 唯一；保留来源与同步时间。 */
    public com.yx.noon.masterdata.PageResult<com.yx.noon.sync.SalesItemRow> listSales(String siteCode, int offset, int limit)
    {
        return listSales(siteCode, offset, limit, null, null);
    }

    public com.yx.noon.masterdata.PageResult<com.yx.noon.sync.SalesItemRow> listSales(String siteCode, int offset, int limit,
                                                                                       String fromDate, String toDate)
    {
        return listSales(siteCode, offset, limit, fromDate, toDate, null, null);
    }

    public com.yx.noon.masterdata.PageResult<com.yx.noon.sync.SalesItemRow> listSales(
            String siteCode, int offset, int limit, String fromDate, String toDate, String partnerSku, String status)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        StringBuilder where = new StringBuilder(" WHERE site_code=?");
        List<Object> args = new ArrayList<>();
        args.add(site);
        if (fromDate != null && !fromDate.isBlank())
        {
            where.append(" AND order_ts>=?");
            args.add(java.sql.Timestamp.valueOf(fromDate + " 00:00:00"));
        }
        if (toDate != null && !toDate.isBlank())
        {
            where.append(" AND order_ts<?");
            args.add(Timestamp.valueOf(java.time.LocalDate.parse(toDate).plusDays(1).atStartOfDay()));
        }
        if (partnerSku != null && !partnerSku.isBlank()) {
            String sku = partnerSku.trim();
            if (sku.length() > 128) throw new IllegalArgumentException("Partner SKU 过长");
            where.append(" AND partner_sku LIKE ? ESCAPE '!'");
            args.add("%" + sku.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        }
        if (status != null && !status.isBlank()) {
            if (status.length() > 128) throw new IllegalArgumentException("状态过长");
            where.append(" AND status=?");
            args.add(status.trim());
        }
        String w = where.toString();
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM noon_sales_item" + w, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(limit);
        pageArgs.add(offset);
        List<SalesItemRow> rows = jdbc.query(
                "SELECT item_nr,partner_sku,sku,status,fulfillment_model,order_ts,shipment_ts,delivered_ts,"
                        + "price_amount,currency_code,awb_nr,"
                        + "(SELECT order_basis FROM noon_sales_time_basis b WHERE b.site_code=noon_sales_item.site_code AND b.item_nr=noon_sales_item.item_nr) AS order_basis,"
                        + "(SELECT delivered_basis FROM noon_sales_time_basis b WHERE b.site_code=noon_sales_item.site_code AND b.item_nr=noon_sales_item.item_nr) AS delivered_basis FROM noon_sales_item" + w
                        + " ORDER BY (order_ts IS NULL), order_ts DESC, item_nr DESC LIMIT ? OFFSET ?",
                (rs, i) -> new SalesItemRow(site, rs.getString("item_nr"), rs.getString("partner_sku"),
                        rs.getString("sku"), rs.getString("status"), rs.getString("fulfillment_model"),
                        ts(rs.getTimestamp("order_ts")), ts(rs.getTimestamp("shipment_ts")),
                        ts(rs.getTimestamp("delivered_ts")), decimal(rs.getBigDecimal("price_amount")),
                        rs.getString("currency_code"), rs.getString("awb_nr"), rs.getString("order_basis"), rs.getString("delivered_basis")),
                pageArgs.toArray());
        return new com.yx.noon.masterdata.PageResult<>(rows, total);
    }

    public List<String> listSalesStatuses(String siteCode) {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        return jdbc.queryForList("SELECT DISTINCT status FROM noon_sales_item WHERE site_code=? AND status IS NOT NULL AND status<>'' ORDER BY status", String.class, site);
    }

    private static String ts(java.sql.Timestamp t) { return t == null ? null : t.toString(); }
    private static String decimal(java.math.BigDecimal d) { return d == null ? null : d.toPlainString(); }

    /** ASN 只读同步：按站点 + 平台 asn_nr 幂等 upsert，不关联 ERP 内部 ASN、不过账。 */
    public synchronized NoonSellerLabSyncResult syncAsn(String siteCode, int maxPages)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        List<PlatformAsnRow> rows = client.listAsn(site, maxPages);
        int written = persistAsn(site, rows);
        return new NoonSellerLabSyncResult(site, "ASN", rows.size(), written, client.isLastAsnTruncated());
    }

    @Transactional(rollbackFor = Exception.class)
    int persistAsn(String site, List<PlatformAsnRow> rows)
    {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int count = 0;
        for (PlatformAsnRow r : rows)
        {
            if (r.platformAsnNr() == null || r.platformAsnNr().isBlank()) continue;
            count += affected(jdbc.update(con ->
            {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO noon_asn_platform(site_code,platform_asn_nr,status,dst_warehouse_code,"
                                + "expected_qty,qty_received,qty_putaway,platform_updated_at,items_json,source,synced_at) "
                                + "VALUES(?,?,?,?,?,?,?,?,?, 'NOON_SELLERLAB',?) "
                                + "ON DUPLICATE KEY UPDATE status=VALUES(status),dst_warehouse_code=VALUES(dst_warehouse_code),"
                                + "expected_qty=VALUES(expected_qty),qty_received=VALUES(qty_received),"
                                + "qty_putaway=VALUES(qty_putaway),platform_updated_at=VALUES(platform_updated_at),"
                                + "source=VALUES(source),synced_at=VALUES(synced_at)");
                ps.setString(1, site);
                ps.setString(2, r.platformAsnNr());
                ps.setString(3, emptyToNull(r.status()));
                ps.setString(4, emptyToNull(r.dstWarehouseCode()));
                setInt(ps, 5, r.expectedQty());
                setInt(ps, 6, r.qtyReceived());
                setInt(ps, 7, r.qtyPutaway());
                setTs(ps, 8, r.platformUpdatedAt(), false);
                ps.setString(9, r.itemsJson());
                ps.setTimestamp(10, now);
                return ps;
            }));
        }
        return count;
    }

    /** ASN 列表：仅平台快照，不关联 ERP 内部 ASN。 */
    public com.yx.noon.masterdata.PageResult<PlatformAsnRow> listAsn(String siteCode, int offset, int limit)
    { return listAsn(siteCode,offset,limit,null); }

    public List<String> listAsnStatuses(String siteCode)
    {
        String site=NoonSellerLabClient.requireSite(siteCode); guard.requireSite(site);
        return jdbc.queryForList("SELECT DISTINCT status FROM noon_asn_platform WHERE site_code=? AND status IS NOT NULL AND status<>'' ORDER BY status",String.class,site);
    }

    public com.yx.noon.masterdata.PageResult<PlatformAsnRow> listAsn(String siteCode, int offset, int limit, String status)
    { return listAsn(siteCode,offset,limit,status,null); }

    public com.yx.noon.masterdata.PageResult<PlatformAsnRow> listAsn(String siteCode, int offset, int limit, String status, String sku)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        if (offset < 0 || limit < 1 || limit > 200) throw new IllegalArgumentException("分页参数无效");
        boolean filtered=status!=null && !status.isBlank();
        if(filtered && status.length()>128) throw new IllegalArgumentException("状态无效");
        String keyword = sku == null ? "" : sku.trim();
        if (keyword.length()>128) throw new IllegalArgumentException("SKU 过长");
        List<Long> matches = new ArrayList<>();
        if (!keyword.isEmpty()) {
            String lower = keyword.toLowerCase(java.util.Locale.ROOT);
            String candidateSql = "SELECT p.id,p.items_json FROM noon_asn_platform p WHERE p.site_code=? "
                    + (filtered ? "AND p.status=? " : "") + "ORDER BY p.platform_updated_at DESC,p.id DESC";
            Object[] candidateArgs = filtered ? new Object[]{site,status} : new Object[]{site};
            jdbc.query(candidateSql, rs -> {
                if (asnDetailsContainSku(rs.getString("items_json"), lower)) matches.add(rs.getLong("id"));
            }, candidateArgs);
        }
        long total = !keyword.isEmpty() ? matches.size() : filtered ? jdbc.queryForObject("SELECT COUNT(*) FROM noon_asn_platform WHERE site_code=? AND status=?", Long.class, site,status)
                : jdbc.queryForObject("SELECT COUNT(*) FROM noon_asn_platform WHERE site_code=?", Long.class, site);
        if (!keyword.isEmpty() && offset >= matches.size()) return new com.yx.noon.masterdata.PageResult<>(List.of(), total);
        String where=filtered ? "WHERE p.site_code=? AND p.status=? " : "WHERE p.site_code=? ";
        var args=new ArrayList<Object>(); args.add(site); if(filtered) args.add(status);
        if (!keyword.isEmpty()) {
            var page=matches.subList(offset, Math.min(matches.size(), offset + limit));
            where += "AND p.id IN (" + String.join(",", java.util.Collections.nCopies(page.size(), "?")) + ") ";
            args.addAll(page); args.add(limit); args.add(0);
        } else { args.add(limit); args.add(offset); }
        List<PlatformAsnRow> rows = jdbc.query(
                "SELECT p.platform_asn_nr,p.status,p.dst_warehouse_code,p.expected_qty,p.qty_received,p.qty_putaway,p.platform_updated_at, "
                        + "p.items_json,f.shipment_no AS first_leg_no,a.asn_no AS erp_asn_no,c.confirmed_rows "
                        + "FROM noon_asn_platform p LEFT JOIN noon_asn_inventory_confirmation c ON c.platform_asn_id=p.id "
                        + "LEFT JOIN noon_platform_asn_binding b ON b.platform_asn_id=p.id "
                        + "LEFT JOIN log_first_leg f ON f.id=b.first_leg_id LEFT JOIN log_asn a ON a.id=b.asn_id "
                        + where + "ORDER BY p.platform_updated_at DESC, p.id DESC LIMIT ? OFFSET ?",
                (rs, i) -> new PlatformAsnRow(site, rs.getString("platform_asn_nr"), rs.getString("status"),
                        rs.getString("dst_warehouse_code"), integer(rs.getObject("expected_qty")),
                        integer(rs.getObject("qty_received")), integer(rs.getObject("qty_putaway")),
                        ts(rs.getTimestamp("platform_updated_at")), null,rs.getString("first_leg_no"),rs.getString("erp_asn_no"),hasFetchedAsnDetails(rs.getString("items_json")),confirmedQuantity(rs.getString("confirmed_rows")),normalReceivedQuantity(rs.getString("items_json"))),
                args.toArray());
        return new com.yx.noon.masterdata.PageResult<>(rows, total);
    }

    private static boolean asnDetailsContainSku(String raw, String keyword) {
        if (raw == null || raw.isBlank()) return false;
        try {
            var doc = ASN_JSON.readTree(raw);
            for (String name : List.of("declared", "received")) {
                var lines = doc.path(name);
                if (!lines.isArray()) continue;
                for (var line : lines)
                    for (String field : List.of("partner_sku", "sku"))
                        if (line.path(field).asText("").toLowerCase(java.util.Locale.ROOT).contains(keyword)) return true;
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) { }
        return false;
    }

    private static Integer integer(Object v) { return v == null ? null : ((Number) v).intValue(); }

    private static final com.fasterxml.jackson.databind.ObjectMapper ASN_JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private static Long normalReceivedQuantity(String raw) {
        if (raw == null) return null;
        try {
            var receipts = ASN_JSON.readTree(raw).path("received");
            if (!receipts.isArray()) return null;
            long quantity = 0;
            for (var line : receipts) {
                var code = line.path("reject_reason_code");
                var reasons = line.path("reject_reasons");
                var count = line.path("qty_received");
                if ((!code.isNull() && !code.isTextual()) || !reasons.isArray()
                        || !count.isIntegralNumber() || !count.canConvertToInt() || count.intValue() < 0)
                    return null;
                if (code.asText("").isBlank() && reasons.isEmpty()) quantity += count.intValue();
            }
            return quantity;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return null;
        }
    }

    private static Long confirmedQuantity(String raw) {
        if (raw == null) return null;
        try {
            var lines = ASN_JSON.readValue(raw, AsnInventoryConfirmation.Line[].class);
            return java.util.Arrays.stream(lines).mapToLong(AsnInventoryConfirmation.Line::confirmed).sum();
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("ASN 确认数量格式异常", e);
        }
    }

    private static boolean hasFetchedAsnDetails(String value) {
        if(value==null || value.isBlank())return false;
        try { var node=new com.fasterxml.jackson.databind.ObjectMapper().readTree(value);return node.isObject() && node.path("declared").isArray() && !node.path("fetchedAt").asText("").isBlank(); }
        catch(Exception ignored){return false;}
    }

    private static void setInt(PreparedStatement ps, int index, Integer value) throws java.sql.SQLException
    {
        if (value == null) ps.setNull(index, java.sql.Types.INTEGER); else ps.setInt(index, value);
    }

    @Transactional(rollbackFor = Exception.class)
    int persistFbn(String site, List<FbnInventoryRow> rows)
    {
        Timestamp dbStartedAt = jdbc.queryForObject("SELECT CURRENT_TIMESTAMP(3)", Timestamp.class);
        return persistFbn(site, rows, dbStartedAt);
    }

    int persistFbn(String site, List<FbnInventoryRow> rows, Timestamp dbStartedAt)
    {
        if (dbStartedAt == null) throw new IllegalStateException("无法获取数据库时间，未保存库存快照");
        // 页间漂移、跨站或缺失标识不能当成完整快照。
        java.util.Set<List<String>> keys = new java.util.HashSet<>();
        for (FbnInventoryRow row : rows)
        {
            if (!site.equals(row.siteCode()) || row.partnerSku() == null || row.partnerSku().isBlank()
                    || row.warehouseCode() == null || row.warehouseCode().isBlank()
                    || !keys.add(List.of(row.partnerSku(), row.warehouseCode())))
                throw new IllegalStateException("库存同步存在跨站、缺失标识或跨页重复，未保存本次快照");
        }
        // 每次完整同步使用独立时间；批次记录与快照在同一事务提交，空结果也有记录。
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")).truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        Timestamp captured = now;
        // 同站点同步串行化；锁在事务结束后释放。
        var lockedSites=jdbc.queryForList("SELECT id FROM md_site WHERE site_code=? ORDER BY id FOR UPDATE",Long.class,site);
        if(lockedSites.isEmpty()) throw new IllegalStateException("站点资料不存在，未保存库存快照");
        Integer referenced=jdbc.queryForObject("SELECT COUNT(*) FROM noon_opening_proposal p JOIN noon_fbn_sync_run r ON r.site_code=p.site_code AND r.captured_at=p.snapshot_at WHERE r.site_code=? AND DATE(r.captured_at)=DATE(?)",Integer.class,site,captured);
        if(referenced!=null && referenced>0) throw new IllegalStateException("当天快照已被期初清单引用，不能覆盖；请先处理期初清单");
        jdbc.update("DELETE FROM noon_fbn_inventory_snapshot WHERE site_code=? AND DATE(captured_at)=DATE(?)",site,captured);
        jdbc.update("DELETE FROM noon_fbn_sync_run WHERE site_code=? AND DATE(captured_at)=DATE(?)",site,captured);
        int count = 0;
        for (FbnInventoryRow r : rows)
        {
            // MySQL ON DUPLICATE KEY UPDATE 返回 1(insert)/2(update)，按“处理 1 行”归一计数
            count += affected(jdbc.update("INSERT INTO noon_fbn_inventory_snapshot"
                            + "(site_code,partner_sku,sku,warehouse_code,saleable,non_saleable,qty,captured_at,source,synced_at) "
                            + "VALUES(?,?,?,?,?,?,?,?, 'NOON_SELLERLAB', ?) "
                            + "ON DUPLICATE KEY UPDATE saleable=VALUES(saleable),non_saleable=VALUES(non_saleable),"
                            + "qty=VALUES(qty),sku=VALUES(sku),source=VALUES(source),synced_at=VALUES(synced_at)",
                    site, r.partnerSku(), r.sku(), r.warehouseCode(),
                    r.saleable(), r.nonSaleable(), r.qty(), captured, now));
        }
        jdbc.update("INSERT INTO noon_fbn_sync_run(site_code,captured_at,db_started_at,row_count) VALUES(?,?,?,?)", site, captured, dbStartedAt, rows.size());
        return count;
    }

    @Transactional(rollbackFor = Exception.class)
    int persistSales(String site, List<SalesItemRow> rows)
    {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int count = 0;
        for (SalesItemRow r : rows)
        {
            if (r.itemNr() == null || r.itemNr().isBlank()) continue; // 无明细标识不入库
            count += affected(jdbc.update(con ->
            {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO noon_sales_item(site_code,item_nr,partner_sku,sku,status,fulfillment_model,"
                                + "order_ts,shipment_ts,delivered_ts,price_amount,currency_code,awb_nr,source,synced_at) "
                                + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,'NOON_SELLERLAB',?) "
                                + "ON DUPLICATE KEY UPDATE partner_sku=VALUES(partner_sku),sku=VALUES(sku),"
                                + "status=VALUES(status),fulfillment_model=VALUES(fulfillment_model),"
                                + "order_ts=VALUES(order_ts),shipment_ts=VALUES(shipment_ts),delivered_ts=VALUES(delivered_ts),"
                                + "price_amount=VALUES(price_amount),currency_code=VALUES(currency_code),"
                                + "awb_nr=VALUES(awb_nr),source=VALUES(source),synced_at=VALUES(synced_at)");
                ps.setString(1, site);
                ps.setString(2, r.itemNr());
                ps.setString(3, emptyToNull(r.partnerSku()));
                ps.setString(4, emptyToNull(r.sku()));
                ps.setString(5, emptyToNull(r.status()));
                ps.setString(6, emptyToNull(r.fulfillmentModel()));
                setTs(ps, 7, r.orderTs(), true);
                setTs(ps, 8, r.shipmentTs(), false);
                setTs(ps, 9, r.deliveredTs(), true);
                setDecimal(ps, 10, r.priceAmount());
                ps.setString(11, emptyToNull(r.currencyCode()));
                ps.setString(12, emptyToNull(r.awbNr()));
                ps.setTimestamp(13, now);
                return ps;
            }));
            jdbc.update("INSERT INTO noon_sales_time_basis(site_code,item_nr,order_raw,shipment_raw,delivered_raw,order_basis,shipment_basis,delivered_basis,synced_at) VALUES(?,?,?,?,?,?,?,?,?) "
                            + "ON DUPLICATE KEY UPDATE order_raw=VALUES(order_raw),shipment_raw=VALUES(shipment_raw),delivered_raw=VALUES(delivered_raw),order_basis=VALUES(order_basis),shipment_basis=VALUES(shipment_basis),delivered_basis=VALUES(delivered_basis),synced_at=VALUES(synced_at)",
                    site, r.itemNr(), r.orderTs(), r.shipmentTs(), r.deliveredTs(), timeBasis(r.orderTs(), true), timeBasis(r.shipmentTs(), false), timeBasis(r.deliveredTs(), true), now);
        }
        return count;
    }

    /** MySQL upsert 影响行数归一：1/2 都算处理 1 行，避免重复同步计数翻倍。 */
    private static int affected(int jdbcCount)
    {
        return jdbcCount > 0 ? 1 : 0;
    }

    /** 无时区的 T 格式仅对下单/送达按 AE/SA 报表各 13 条、9/8 条样本视为 UTC；原文和依据另存。 */
    private static void setTs(PreparedStatement ps, int index, String value, boolean sampledUtc) throws java.sql.SQLException
    {
        Timestamp timestamp = parseSalesTime(value, sampledUtc);
        if (timestamp == null) ps.setNull(index, java.sql.Types.TIMESTAMP);
        else ps.setTimestamp(index, timestamp);
    }

    private static Timestamp parseSalesTime(String value, boolean sampledUtc)
    {
        if (value == null || value.isBlank()) return null;
        try
        {
            String text = value.trim();
            if (text.endsWith("Z") || text.matches(".*[+-]\\d{2}:\\d{2}$"))
                return Timestamp.valueOf(java.time.OffsetDateTime.parse(text).atZoneSameInstant(java.time.ZoneId.of("Asia/Shanghai")).toLocalDateTime());
            LocalDateTime local = Timestamp.valueOf(text.replace('T', ' ')).toLocalDateTime();
            if (sampledUtc && text.contains("T"))
                local = local.atOffset(java.time.ZoneOffset.UTC).atZoneSameInstant(java.time.ZoneId.of("Asia/Shanghai")).toLocalDateTime();
            return Timestamp.valueOf(local);
        }
        catch (DateTimeParseException | IllegalArgumentException e) { return null; }
    }

    private static String timeBasis(String value, boolean sampledUtc)
    {
        if (value == null || value.isBlank()) return null;
        if (parseSalesTime(value, sampledUtc) == null) return "INVALID";
        String text = value.trim();
        if (text.endsWith("Z") || text.matches(".*[+-]\\d{2}:\\d{2}$")) return "EXPLICIT";
        if (sampledUtc && text.contains("T")) return "SAMPLE_UTC";
        return "UNKNOWN";
    }

    private static void setDecimal(PreparedStatement ps, int index, String value) throws java.sql.SQLException
    {
        if (value == null || value.isBlank())
        {
            ps.setNull(index, java.sql.Types.DECIMAL);
            return;
        }
        try
        {
            ps.setBigDecimal(index, new java.math.BigDecimal(value));
        }
        catch (NumberFormatException e)
        {
            ps.setNull(index, java.sql.Types.DECIMAL);
        }
    }

    private static String emptyToNull(String value)
    {
        return value == null || value.isBlank() ? null : value;
    }
}
