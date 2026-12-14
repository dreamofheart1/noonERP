package com.yx.noon.masterdata;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.yx.framework.security.site.SiteAuthGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Partner SKU 映射行的「站点 + 系统 SKU」数量分布。
 *
 * <p>归属粒度：采购明细、ASN 明细、库存台账都只记录系统 sku_id + site_code，
 * 不记录 md_partner_sku.id；同一站点多条映射指向同一系统 SKU 时无法归属到单条映射，
 * 因此统一标注为「站点 + 系统 SKU 汇总」，禁止臆造分摊。</p>
 *
 * <p>阶段口径：采购确认后，尚未进入下一阶段的数量计入采购中；
 * 头程发运后，已到海外但尚未送仓的数量仍计入头程阶段；
 * 送仓在途 = ASN 已发运未官方收货（仅 SEALED）；
 * 本地仓取非 FBN 台账，官方仓按站点最新快照和 Partner SKU 统计。</p>
 */
@Service
public class PartnerSkuQuantityService
{
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;

    public PartnerSkuQuantityService(JdbcTemplate jdbc, SiteAuthGuard guard)
    {
        this.jdbc = jdbc;
        this.guard = guard;
    }

    public PartnerSkuQuantityBreakdown breakdown(long mappingId)
    {
        return breakdown(mappingId, null);
    }

    public PartnerSkuQuantityBreakdown breakdown(long mappingId, String requestedSite)
    {
        if (mappingId <= 0) throw new IllegalArgumentException("Partner SKU 映射 id 必须为正数");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT partner_sku,sku_id,site_code FROM md_partner_sku WHERE id=?", mappingId);
        if (rows.isEmpty()) throw new IllegalArgumentException("Partner SKU 映射不存在: id=" + mappingId);
        String siteCode = (String) rows.get(0).get("site_code");
        if ("SHARED".equals(siteCode)) {
            siteCode = requestedSite == null || requestedSite.isBlank()
                    ? guard.allowedSiteCodes().stream().filter(List.of("AE","SA")::contains).findFirst().orElse("AE")
                    : MasterDataRules.siteCode("siteCode", requestedSite);
            if (!List.of("AE","SA").contains(siteCode)) throw new IllegalArgumentException("请选择 AE 或 SA");
        }
        guard.requireSite(siteCode); // 服务端站点闸门，不信任前端
        long skuId = ((Number) rows.get(0).get("sku_id")).longValue();
        String partnerSku = (String) rows.get(0).get("partner_sku");

        List<String> skuCodes = jdbc.queryForList("SELECT sku_code FROM md_sku WHERE id=?", String.class, skuId);
        String skuCode = skuCodes.isEmpty() ? null : skuCodes.get(0);

        int shared = jdbc.queryForObject(
                "SELECT COUNT(*) FROM md_partner_sku WHERE sku_id=? AND ? IN (site_code, CASE WHEN site_code='SHARED' THEN 'AE' END, CASE WHEN site_code='SHARED' THEN 'SA' END) AND business_model='noon'",
                Integer.class, skuId, siteCode);
        String scopeNote = shared > 1
                ? "本站点有 " + shared + " 条 Partner SKU 映射到同一系统 SKU（" + skuCode
                        + "）。采购、运输和本地库存按系统 SKU 汇总，非本映射独有。官方仓按 Partner SKU 查询。"
                : "口径：站点 " + siteCode + " + 系统 SKU " + skuCode
                        + "；本站点当前仅此一条映射，汇总即本映射对应商品。";

        Integer overlap=jdbc.queryForObject("SELECT COUNT(*) FROM log_first_leg f JOIN log_first_leg_po fp ON fp.first_leg_id=f.id "
                + "JOIN pur_order_item pi ON pi.pur_order_id=fp.po_id JOIN log_asn_item ai ON ai.pur_order_item_id=pi.id "
                + "JOIN log_asn a ON a.id=ai.asn_id WHERE f.site_code=? AND a.site_code=? AND pi.sku_id=? "
                + "AND f.status='IN_TRANSIT' AND a.status='SEALED' AND ai.qty_shipped>ai.qty_received",Integer.class,siteCode,siteCode,skuId);
        if (overlap!=null && overlap>0) scopeNote+=" 有采购明细的头程尚未到海外，但 ASN 已发运；请核对单据状态。";
        Integer unlinked=jdbc.queryForObject("SELECT COUNT(*) FROM log_asn_item ai JOIN log_asn a ON a.id=ai.asn_id "
                + "WHERE a.site_code=? AND ai.sku_id=? AND a.status='SEALED' AND ai.qty_shipped>ai.qty_received "
                + "AND ai.pur_order_item_id IS NULL",Integer.class,siteCode,skuId);
        if (unlinked!=null && unlinked>0) scopeNote+=" 部分送仓明细未关联采购明细，无法确认与采购或头程是否重复，请核对。";
        Integer overAllocated=jdbc.queryForObject("SELECT COUNT(*) FROM pur_order_item i JOIN pur_order o ON o.id=i.pur_order_id "
                + "WHERE o.site_code=? AND i.sku_id=? AND o.status NOT IN ('DRAFT','CANCELLED') AND ("+rawRemainingQuantity()+")<0",Integer.class,siteCode,skuId);
        if (overAllocated!=null && overAllocated>0) scopeNote+=" 有采购明细的送仓与本地入库数量合计超过采购数量，余额按零显示，请核对。";

        List<StageQuantity> stages = new ArrayList<>();
        stages.add(purchasing(skuId, siteCode));
        stages.add(firstLegInTransit(skuId, siteCode));
        stages.add(inTransit(skuId, siteCode));
        stages.add(localAvailable(skuId, siteCode));

        List<PendingStage> pending = new ArrayList<>();
        Long shortage=jdbc.queryForObject("SELECT COALESCE(SUM(ai.qty_shipped-ai.qty_received),0) "
                + "FROM log_asn_item ai JOIN log_asn a ON a.id=ai.asn_id WHERE a.site_code=? AND ai.sku_id=? "
                + "AND a.status='RECEIVED' AND ai.qty_shipped>ai.qty_received",Long.class,siteCode,skuId);
        if (shortage!=null && shortage>0) pending.add(new PendingStage("ASN_SHORTAGE", "ASN 实收短少",
                shortage+" 件未被官方仓登记实收，请核对送仓单；该数量不再计入送仓中。"));

        return new PartnerSkuQuantityBreakdown(
                siteCode, skuId, skuCode, partnerSku, shared, scopeNote, stages, pending, officialStock(siteCode, partnerSku));
    }

    private StageQuantity purchasing(long skuId, String siteCode)
    {
        String sql = "SELECT o.id AS doc_id,o.order_no AS doc_no,"
                + remainingQuantity() + " AS qty "
                + "FROM pur_order_item i JOIN pur_order o ON o.id=i.pur_order_id "
                + "WHERE i.sku_id=? AND o.site_code=? AND o.status IN ('CONFIRMED','PARTIAL_RECEIVED','RECEIVED','CLOSED') "
                + "AND NOT EXISTS (SELECT 1 FROM log_first_leg_po fp JOIN log_first_leg f ON f.id=fp.first_leg_id WHERE fp.po_id=o.id AND f.status IN ('IN_TRANSIT','ARRIVED')) "
                + "AND " + remainingQuantity() + ">0 ORDER BY o.id";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, skuId, siteCode);
        return stage("PURCHASING", "采购中", rows,
                "采购单已确认，尚未进入头程、送仓或本地仓的数量；采购收货本身不移出此阶段");
    }

    /** 后续阶段占用以已封单的 ASN 发运量和已确认本地入库量为准；草稿不改变阶段。 */
    private String remainingQuantity()
    {
        return "GREATEST(0,"+rawRemainingQuantity()+")";
    }

    private String rawRemainingQuantity()
    {
        return "i.qty_ordered - COALESCE((SELECT SUM(ai.qty_shipped) FROM log_asn_item ai "
                + "JOIN log_asn a ON a.id=ai.asn_id WHERE ai.pur_order_item_id=i.id "
                + "AND a.site_code=o.site_code AND a.status IN ('SEALED','RECEIVED')),0) - COALESCE((SELECT SUM(ii.qty_qualified) "
                + "FROM inv_inbound_item ii JOIN inv_inbound ib ON ib.id=ii.inbound_id "
                + "WHERE ii.pur_order_item_id=i.id AND ib.status IN ('CONFIRMED','CLOSED')),0)";
    }

    private StageQuantity firstLegInTransit(long skuId, String siteCode)
    {
        String sql = "SELECT f.id AS doc_id,f.shipment_no AS doc_no,SUM("+remainingQuantity()+") AS qty "
                + "FROM log_first_leg f JOIN log_first_leg_po fp ON fp.first_leg_id=f.id "
                + "JOIN pur_order o ON o.id=fp.po_id JOIN pur_order_item i ON i.pur_order_id=o.id "
                + "WHERE f.site_code=? AND o.site_code=? AND i.sku_id=? AND f.status IN ('IN_TRANSIT','ARRIVED') "
                + "GROUP BY f.id,f.shipment_no HAVING SUM("+remainingQuantity()+")>0 ORDER BY f.id";
        return stage("FIRST_LEG_IN_TRANSIT", "头程中", jdbc.queryForList(sql, siteCode, siteCode, skuId),
                "头程已发运；已到海外但未送仓的货仍在此阶段，按 ASN 和本地入库的实际数量扣除");
    }

    private StageQuantity inTransit(long skuId, String siteCode)
    {
        String sql = "SELECT a.id AS doc_id,a.asn_no AS doc_no,"
                + "(i.qty_shipped-i.qty_received) AS qty "
                + "FROM log_asn_item i JOIN log_asn a ON a.id=i.asn_id "
                + "WHERE i.sku_id=? AND a.site_code=? AND a.status='SEALED' "
                + "AND i.qty_shipped>i.qty_received ORDER BY a.id";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, skuId, siteCode);
        return stage("IN_TRANSIT", "ASN 送仓在途（未官方收货）", rows,
                "log_asn_item.qty_shipped − qty_received，仅 ASN SEALED；DRAFT 未发运、RECEIVED 已收完");
    }

    private PartnerSkuQuantityBreakdown.OfficialStock officialStock(String siteCode, String partnerSku)
    {
        // 先确定本站最新一批，再查该商品，避免把旧批次的数量当作当前库存。
        String sql = """
                SELECT r.captured_at, SUM(f.saleable) AS saleable, SUM(f.non_saleable) AS non_saleable
                FROM (SELECT site_code, captured_at FROM noon_fbn_sync_run
                      WHERE site_code=? ORDER BY captured_at DESC,id DESC LIMIT 1) r
                LEFT JOIN noon_fbn_inventory_snapshot f ON f.site_code=r.site_code
                    AND f.captured_at=r.captured_at AND TRIM(f.partner_sku)=?
                GROUP BY r.captured_at
                """;
        return jdbc.query(sql, (rs, i) -> new PartnerSkuQuantityBreakdown.OfficialStock(
                rs.getTimestamp("captured_at").toLocalDateTime(),
                rs.getObject("saleable", Long.class), rs.getObject("non_saleable", Long.class)),
                siteCode, partnerSku.trim()).stream().findFirst().orElse(null);
    }

    private StageQuantity localAvailable(long skuId, String siteCode)
    {
        String sql = "SELECT w.id AS doc_id,w.warehouse_name AS doc_no,l.qty_available AS qty "
                + "FROM inv_stock_ledger l JOIN md_warehouse w ON w.id=l.warehouse_id "
                + "WHERE l.sku_id=? AND l.site_code=? AND w.site_code=? AND w.is_fbn=0 "
                + "AND l.qty_available>0 ORDER BY w.id";
        return stage("LOCAL_AVAILABLE", "本地仓可用", jdbc.queryForList(sql, skuId, siteCode, siteCode),
                "系统非 FBN 仓可用库存");
    }

    private StageQuantity stage(String code, String label, List<Map<String, Object>> rows, String source)
    {
        List<QuantityDoc> docs = new ArrayList<>();
        int total = 0;
        for (Map<String, Object> row : rows)
        {
            int qty = ((Number) row.get("qty")).intValue();
            docs.add(new QuantityDoc(
                    String.valueOf(row.get("doc_no")),
                    ((Number) row.get("doc_id")).longValue(),
                    null, qty));
            total += qty;
        }
        return new StageQuantity(code, label, total, source, docs);
    }
}
