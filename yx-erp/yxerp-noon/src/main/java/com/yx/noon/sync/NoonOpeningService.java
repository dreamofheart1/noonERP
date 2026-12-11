package com.yx.noon.sync;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.yx.framework.security.site.SiteAuthGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 期初库存：先生成"建议 + 待核项"，由用户查看确认后才建 inv_batch / inv_stock_ledger。
 *
 * <p>安全边界：
 * <ul>
 *   <li>generate() 只读平台快照与 ERP 现状，绝不写库存账；</li>
 *   <li>重叠（已有真实入库/测试数据/已销售/在途）只标注，不自动抵扣或删除；</li>
 *   <li>成本未知标 UNKNOWN，不允许以 0 成本建批；</li>
 *   <li>confirm() 必须显式 proposalNo + 操作人，且逐行校验仍 PENDING；</li>
 *   <li>建账按 proposal 唯一约束幂等，重复确认不会重复计入。</li>
 * </ul>
 */
@Service
public class NoonOpeningService
{
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;

    public NoonOpeningService(JdbcTemplate jdbc, SiteAuthGuard guard)
    {
        this.jdbc = jdbc;
        this.guard = guard;
    }

    /** 生成建议（只读，不改库存）。返回建议行，含与 ERP 现状的重叠/待核说明。 */
    @Transactional(rollbackFor = Exception.class)
    public List<OpeningProposalRow> generate(String siteCode, String proposalNo, String asOfDate)
    {
        return generate(siteCode, proposalNo, asOfDate, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<OpeningProposalRow> generate(String siteCode, String proposalNo, String asOfDate, String partnerSkuFilter)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        if (proposalNo == null || proposalNo.isBlank())
            throw new IllegalArgumentException("proposalNo 不能为空");
        if (asOfDate == null || asOfDate.isBlank())
            throw new IllegalArgumentException("请选择期初截止日期");
        try { java.time.LocalDate.parse(asOfDate); }
        catch (java.time.format.DateTimeParseException e) { throw new IllegalArgumentException("截止日期格式应为 YYYY-MM-DD"); }
        Integer completedRuns = jdbc.queryForObject("SELECT COUNT(*) FROM noon_fbn_sync_run WHERE site_code=? AND DATE(captured_at)<=DATE(?)", Integer.class, site, asOfDate);
        if (completedRuns == null || completedRuns == 0)
            throw new IllegalArgumentException("截止日前没有完整库存快照，请先同步并选择有效日期");

        List<Long> openingBindings = jdbc.queryForList("SELECT b.noon_warehouse_id FROM noon_fbn_ledger_binding b JOIN md_warehouse w ON w.id=b.noon_warehouse_id AND w.site_code=b.site_code WHERE b.site_code=? AND w.is_fbn=1 AND w.status='ACTIVE'", Long.class, site);
        if (openingBindings.size() != 1) throw new IllegalStateException("请先绑定启用的 FBN 虚拟仓");
        Long openingWarehouse = openingBindings.get(0);
        // Serialize generation and confirmation for this warehouse, so a timeout retry can reuse the original proposal.
        jdbc.queryForList("SELECT id FROM md_warehouse WHERE id=? AND site_code=? FOR UPDATE",Long.class,openingWarehouse,site);
        Integer existingProposal = jdbc.queryForObject("SELECT COUNT(*) FROM noon_opening_proposal WHERE proposal_no=? AND site_code=?", Integer.class, proposalNo, site);
        if (existingProposal != null && existingProposal > 0)
            return loadExistingProposal(site, proposalNo, asOfDate, partnerSkuFilter, openingWarehouse);

        // 汇总先于映射：一个平台商品只形成一行，映射不唯一时保留数量并标记待核。
        String sql = "SELECT f.partner_sku,pm.sku_id,pm.mapping_count,sm.sku_mapping_count,"
                + "f.saleable,f.non_saleable,f.snap,l.ledger_rows,l.system_saleable,l.system_non_saleable,"
                + "l.system_updated_at,l.other_ledger_rows,l.transit_rows,COALESCE(s.sold_count,0) sold_count "
                + "FROM (SELECT partner_sku,SUM(saleable) saleable,SUM(non_saleable) non_saleable,MAX(captured_at) snap "
                + "FROM noon_fbn_inventory_snapshot WHERE site_code=? AND captured_at=(SELECT MAX(captured_at) FROM noon_fbn_sync_run WHERE site_code=? AND DATE(captured_at)<=DATE(?)) "
                + "AND (? IS NULL OR partner_sku=?) GROUP BY partner_sku) f "
                + "LEFT JOIN (SELECT partner_sku,CASE WHEN COUNT(*)=1 THEN MIN(sku_id) ELSE NULL END sku_id,COUNT(*) mapping_count "
                + "FROM md_partner_sku WHERE site_code=? AND business_model='noon' GROUP BY partner_sku) pm ON pm.partner_sku=f.partner_sku "
                + "LEFT JOIN (SELECT sku_id,COUNT(*) sku_mapping_count FROM md_partner_sku WHERE site_code=? AND business_model='noon' GROUP BY sku_id) sm ON sm.sku_id=pm.sku_id "
                + "LEFT JOIN (SELECT x.sku_id,COUNT(CASE WHEN x.warehouse_id=? THEN 1 END) ledger_rows,"
                + "SUM(CASE WHEN x.warehouse_id=? THEN x.qty_available ELSE 0 END) system_saleable,"
                + "SUM(CASE WHEN x.warehouse_id=? THEN x.qty_unsellable ELSE 0 END) system_non_saleable,"
                + "MAX(CASE WHEN x.warehouse_id=? THEN x.updated_at ELSE NULL END) system_updated_at,"
                + "COUNT(CASE WHEN x.warehouse_id<>? THEN 1 END) other_ledger_rows,"
                + "COUNT(CASE WHEN x.qty_in_transit>0 THEN 1 END) transit_rows "
                + "FROM inv_stock_ledger x JOIN md_warehouse w ON w.id=x.warehouse_id AND w.site_code=x.site_code AND w.is_fbn=1 WHERE x.site_code=? AND x.warehouse_id<>(SELECT system_warehouse_id FROM noon_fbn_ledger_binding WHERE site_code=x.site_code) GROUP BY x.sku_id) l ON l.sku_id=pm.sku_id "
                + "LEFT JOIN (SELECT i.sku_id,COUNT(*) sold_count FROM noon_sales_link z JOIN sal_order_item i ON i.id=z.sal_order_item_id WHERE z.site_code=? GROUP BY i.sku_id) s ON s.sku_id=pm.sku_id ORDER BY f.partner_sku";
        String skuFilter = partnerSkuFilter == null || partnerSkuFilter.isBlank() ? null : partnerSkuFilter.trim();
        List<Map<String,Object>> rows=jdbc.queryForList(sql,site,site,asOfDate,skuFilter,skuFilter,site,site,
                openingWarehouse,openingWarehouse,openingWarehouse,openingWarehouse,openingWarehouse,site,site);
        List<OpeningProposalRow> out=new ArrayList<>();
        Timestamp snapshotDbStartedAt=null;
        for(Map<String,Object> r:rows) {
            String partnerSku=(String)r.get("partner_sku");
            Long skuId=r.get("sku_id") instanceof Number v ? v.longValue() : null;
            int saleable=((Number)r.get("saleable")).intValue(), nonSaleable=((Number)r.get("non_saleable")).intValue();
            Object snapObj=r.get("snap");
            Timestamp snap=snapObj instanceof Timestamp t?t:snapObj instanceof LocalDateTime l?Timestamp.valueOf(l):null;
            if(snap==null) throw new IllegalStateException("平台快照缺少有效时间，不能生成期初建议");
            if(snapshotDbStartedAt==null) {
                List<Timestamp> starts=jdbc.queryForList("SELECT db_started_at FROM noon_fbn_sync_run WHERE site_code=? AND captured_at=?",Timestamp.class,site,snap);
                if(starts.size()!=1 || starts.get(0)==null) throw new IllegalStateException("平台快照缺少数据库开始时间，不能安全对账");
                snapshotDbStartedAt=starts.get(0);
            }
            List<String> notes=new ArrayList<>();
            int ledgerRows=r.get("ledger_rows") instanceof Number v?v.intValue():0;
            Integer systemSaleable=ledgerRows==0?null:((Number)r.get("system_saleable")).intValue();
            Integer systemNonSaleable=ledgerRows==0?null:((Number)r.get("system_non_saleable")).intValue();
            Object updated=r.get("system_updated_at");
            Timestamp systemUpdatedAt=updated instanceof Timestamp t?t:updated instanceof LocalDateTime l?Timestamp.valueOf(l):null;
            if(ledgerRows>0) {
                if(systemUpdatedAt==null || !systemUpdatedAt.before(snapshotDbStartedAt)) notes.add("ERP 库存在平台同步开始后变化或时间缺失，须重新同步核对");
                notes.add("已有 FBN 台账记录 "+ledgerRows+" 仓，需核实是否重复旧货");
            }
            if(r.get("other_ledger_rows") instanceof Number n && n.intValue()>0) notes.add("其他 FBN 仓有库存记录，需核对是否重复旧货");
            int sold=((Number)r.get("sold_count")).intValue();
            if(sold>0) notes.add("已关联销售明细 "+sold+" 条，需核实是否已含于快照");
            if(r.get("transit_rows") instanceof Number n && n.intValue()>0) notes.add("存在 FBN 在途 "+n.intValue()+" 仓，需核实起点时点");
            int mappingCount=r.get("mapping_count") instanceof Number n?n.intValue():0;
            int skuMappingCount=r.get("sku_mapping_count") instanceof Number n?n.intValue():0;
            if(mappingCount>1) notes.add("商品映射存在歧义，不可直接建账");
            else if(skuId==null) notes.add("未匹配系统 SKU，不可比较也不可建账");
            else if(skuMappingCount!=1) notes.add("商品映射存在歧义，不可直接建账");
            if(notes.isEmpty()) notes.add("未发现明显重叠，仍需人工确认");
            out.add(new OpeningProposalRow(proposalNo,site,partnerSku,skuId,saleable,nonSaleable,systemSaleable,systemNonSaleable,systemUpdatedAt,snapshotDbStartedAt,snap,String.join("；",notes),"UNKNOWN","PENDING"));
        }
        jdbc.batchUpdate("INSERT INTO noon_opening_proposal(proposal_no,site_code,partner_sku,sku_id,warehouse_id,qty_saleable,qty_non_saleable,snapshot_at,overlap_note,cost_status,status,source) VALUES(?,?,?,?,?,?,?,?,?,?,'PENDING','NOON_SELLERLAB')",out,out.size()==0?1:out.size(),(ps,row)->{
            ps.setString(1,row.proposalNo());ps.setString(2,row.siteCode());ps.setString(3,row.partnerSku());
            if(row.skuId()==null)ps.setNull(4,java.sql.Types.BIGINT);else ps.setLong(4,row.skuId());
            ps.setLong(5,openingWarehouse);ps.setInt(6,row.qtySaleable());ps.setInt(7,row.qtyNonSaleable());ps.setTimestamp(8,row.snapshotAt());ps.setString(9,row.overlapNote());ps.setString(10,"UNKNOWN");
        });
        return out;
    }

    /** 读取已经生成的清单；不会覆盖已确认的记录或重复建账。 */
    private List<OpeningProposalRow> loadExistingProposal(String site,String proposalNo,String asOfDate,String partnerSkuFilter,long warehouseId)
    {
        List<Timestamp> selected=jdbc.queryForList("SELECT MAX(captured_at) FROM noon_fbn_sync_run WHERE site_code=? AND DATE(captured_at)<=DATE(?)",Timestamp.class,site,asOfDate);
        Timestamp snapshot=selected.isEmpty()?null:selected.get(0);
        List<Map<String,Object>> heads=jdbc.queryForList("SELECT DISTINCT snapshot_at,warehouse_id FROM noon_opening_proposal WHERE proposal_no=? AND site_code=?",proposalNo,site);
        if(snapshot==null || heads.size()!=1 || !snapshot.equals(toTimestamp(heads.get(0).get("snapshot_at"))) || !(heads.get(0).get("warehouse_id") instanceof Number w) || w.longValue()!=warehouseId)
            throw new IllegalArgumentException("该批次已用于其他库存快照或仓库，请换一个批次号");
        String filter=partnerSkuFilter==null || partnerSkuFilter.isBlank()?null:partnerSkuFilter.trim();
        return jdbc.query("SELECT p.partner_sku,p.sku_id,p.qty_saleable,p.qty_non_saleable,p.snapshot_at,p.overlap_note,p.cost_status,p.status,"
                + "l.qty_available,l.qty_unsellable,l.updated_at,r.db_started_at FROM noon_opening_proposal p "
                + "LEFT JOIN inv_stock_ledger l ON l.sku_id=p.sku_id AND l.warehouse_id=p.warehouse_id AND l.site_code=p.site_code "
                + "LEFT JOIN noon_fbn_sync_run r ON r.site_code=p.site_code AND r.captured_at=p.snapshot_at "
                + "WHERE p.site_code=? AND p.proposal_no=? AND (? IS NULL OR p.partner_sku=?) ORDER BY p.partner_sku",
                (rs,i)->new OpeningProposalRow(proposalNo,site,rs.getString("partner_sku"),rs.getObject("sku_id",Long.class),
                        rs.getInt("qty_saleable"),rs.getInt("qty_non_saleable"),rs.getObject("qty_available",Integer.class),rs.getObject("qty_unsellable",Integer.class),
                        rs.getTimestamp("updated_at"),rs.getTimestamp("db_started_at"),rs.getTimestamp("snapshot_at"),rs.getString("overlap_note"),rs.getString("cost_status"),rs.getString("status")),
                site,proposalNo,filter,filter);
    }
    private static Timestamp toTimestamp(Object value)
    {
        return value instanceof Timestamp t?t:value instanceof LocalDateTime l?Timestamp.valueOf(l):null;
    }

    /** 截止日前下单、截止时未记录送达的候选明细；当前状态不能证明历史状态。 */
    public List<Map<String, Object>> unfinishedOrders(String siteCode, String asOfDate)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        if (asOfDate == null || asOfDate.isBlank())
            throw new IllegalArgumentException("请选择期初截止日期");
        java.time.LocalDate day;
        try { day = java.time.LocalDate.parse(asOfDate); }
        catch (java.time.format.DateTimeParseException e) { throw new IllegalArgumentException("截止日期格式应为 YYYY-MM-DD"); }
        return jdbc.queryForList("SELECT i.item_nr,i.partner_sku,i.status,i.order_ts,i.delivered_ts,i.synced_at,b.order_basis,b.delivered_basis "
                        + "FROM noon_sales_item i LEFT JOIN noon_sales_time_basis b ON b.site_code=i.site_code AND b.item_nr=i.item_nr "
                        + "WHERE i.site_code=? AND (i.order_ts IS NULL OR i.order_ts<?) AND (i.delivered_ts IS NULL OR i.delivered_ts>=?) "
                        + "ORDER BY i.order_ts DESC LIMIT 201",
                site, Timestamp.valueOf(day.plusDays(2).atStartOfDay()), Timestamp.valueOf(day.atStartOfDay()));
    }

    /** 用户逐商品核对后建立期初增量；旧账不覆盖、不删除，快照或库存变化时要求重新核对。 */
    @Transactional(rollbackFor = Exception.class)
    public int confirmLine(String siteCode, String proposalNo, String partnerSku, String operator,
                           Integer expectedCurrentSaleable, Integer expectedCurrentNonSaleable,
                           int targetSaleable, int targetNonSaleable, java.math.BigDecimal unitCostCny)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        if (proposalNo == null || proposalNo.isBlank() || partnerSku == null || partnerSku.isBlank()
                || operator == null || operator.isBlank() || targetSaleable < 0 || targetNonSaleable < 0)
            throw new IllegalArgumentException("期初确认参数无效");
        List<Long> bindings = jdbc.queryForList("SELECT b.noon_warehouse_id FROM noon_fbn_ledger_binding b JOIN md_warehouse w ON w.id=b.noon_warehouse_id AND w.site_code=b.site_code WHERE b.site_code=? AND w.is_fbn=1 AND w.status='ACTIVE'", Long.class, site);
        if (bindings.size() != 1) throw new IllegalStateException("请先绑定启用的 FBN 虚拟仓");
        long warehouseId = bindings.get(0);
        jdbc.queryForList("SELECT id FROM md_warehouse WHERE id=? AND site_code=? FOR UPDATE", warehouseId, site);
        List<Map<String, Object>> proposals = jdbc.queryForList("SELECT * FROM noon_opening_proposal WHERE site_code=? AND proposal_no=? AND partner_sku=? FOR UPDATE", site, proposalNo, partnerSku);
        if (proposals.size() != 1) throw new IllegalStateException("期初建议不存在或存在歧义，请重新生成");
        Map<String, Object> proposal = proposals.get(0);
        if (!"PENDING".equals(proposal.get("status"))) throw new IllegalStateException("该期初建议已处理，请勿重复确认");
        if (!(proposal.get("sku_id") instanceof Number skuValue)) throw new IllegalStateException("商品未匹配系统 SKU");
        long skuId = skuValue.longValue();
        if (proposal.get("warehouse_id") == null || ((Number) proposal.get("warehouse_id")).longValue() != warehouseId)
            throw new IllegalStateException("仓库绑定已变化，请重新生成期初建议");
        int pCount = jdbc.queryForObject("SELECT COUNT(*) FROM md_partner_sku WHERE site_code=? AND business_model='noon' AND partner_sku=? AND sku_id=?", Integer.class, site, partnerSku, skuId);
        int pTotal = jdbc.queryForObject("SELECT COUNT(*) FROM md_partner_sku WHERE site_code=? AND business_model='noon' AND partner_sku=?", Integer.class, site, partnerSku);
        int skuTotal = jdbc.queryForObject("SELECT COUNT(*) FROM md_partner_sku WHERE site_code=? AND business_model='noon' AND sku_id=?", Integer.class, site, skuId);
        if (pCount != 1 || pTotal != 1 || skuTotal != 1) throw new IllegalStateException("商品映射有歧义或已变化，请先核对");
        int elsewhere = jdbc.queryForObject("SELECT COUNT(*) FROM inv_stock_ledger l JOIN md_warehouse w ON w.id=l.warehouse_id WHERE l.sku_id=? AND l.site_code=? AND w.site_code=? AND w.is_fbn=1 AND w.id<>? AND w.id<>(SELECT system_warehouse_id FROM noon_fbn_ledger_binding WHERE site_code=l.site_code)", Integer.class, skuId, site, site, warehouseId);
        if (elsewhere > 0) throw new IllegalStateException("其他 FBN 仓有库存记录，请先核对是否重复旧货");
        List<Map<String, Object>> ledger = jdbc.queryForList("SELECT id,qty_available,qty_unsellable,updated_at FROM inv_stock_ledger WHERE sku_id=? AND warehouse_id=? AND site_code=? FOR UPDATE", skuId, warehouseId, site);
        if (ledger.size() > 1) throw new IllegalStateException("库存台账重复，请先核对");
        if (!ledger.isEmpty())
        {
            Object updated = ledger.get(0).get("updated_at");
            Timestamp updatedAt = updated instanceof Timestamp t ? t : updated instanceof LocalDateTime l ? Timestamp.valueOf(l) : null;
            List<Timestamp> starts = jdbc.queryForList("SELECT db_started_at FROM noon_fbn_sync_run WHERE site_code=? AND captured_at=?", Timestamp.class, site, proposal.get("snapshot_at"));
            if (updatedAt == null || starts.size() != 1 || starts.get(0) == null || !updatedAt.before(starts.get(0)))
                throw new IllegalStateException("ERP 库存在平台同步开始后变化或时间缺失，请先重新同步核对");
        }
        Integer actualSaleable = ledger.isEmpty() ? null : ((Number) ledger.get(0).get("qty_available")).intValue();
        Integer actualNonSaleable = ledger.isEmpty() ? null : ((Number) ledger.get(0).get("qty_unsellable")).intValue();
        if (!java.util.Objects.equals(actualSaleable, expectedCurrentSaleable) || !java.util.Objects.equals(actualNonSaleable, expectedCurrentNonSaleable))
            throw new IllegalStateException("ERP 库存已变化，请重新生成期初清单核对");
        int availableBefore = actualSaleable == null ? 0 : actualSaleable;
        int unavailableBefore = actualNonSaleable == null ? 0 : actualNonSaleable;
        int availableDelta = targetSaleable - availableBefore;
        int unavailableDelta = targetNonSaleable - unavailableBefore;
        if (availableDelta < 0 || unavailableDelta < 0)
            throw new IllegalArgumentException("确认数量小于已有库存，请先核对并通过库存调整处理");
        if (unitCostCny != null && unitCostCny.signum() <= 0)
            throw new IllegalArgumentException("单位成本必须大于零");
        if (availableDelta > 0)
            jdbc.update("INSERT INTO inv_batch(batch_no,sku_id,warehouse_id,site_code,received_at,qty_in,qty_remaining,unit_cost,currency,fx_rate,source_type,status) VALUES(?,?,?,?,?,?,?,?, 'CNY',1,'ADJUSTMENT','OPEN')",
                    "OPEN:" + proposal.get("id"), skuId, warehouseId, site, proposal.get("snapshot_at"), availableDelta, availableDelta, unitCostCny);
        if (ledger.isEmpty())
            jdbc.update("INSERT INTO inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable,qty_in_transit) VALUES(?,?,?,?,?,0)", skuId, warehouseId, site, targetSaleable, targetNonSaleable);
        else
            jdbc.update("UPDATE inv_stock_ledger SET qty_available=?,qty_unsellable=? WHERE id=?", targetSaleable, targetNonSaleable, ledger.get(0).get("id"));
        jdbc.update("UPDATE noon_opening_proposal SET status='CONFIRMED',cost_status=?,unit_cost=?,confirmed_by=?,confirmed_at=? WHERE id=?", unitCostCny == null ? "UNKNOWN" : "PROVIDED", unitCostCny, operator, Timestamp.valueOf(LocalDateTime.now()), proposal.get("id"));
        String detail = "{\"skuId\":" + skuId + ",\"beforeSaleable\":" + availableBefore + ",\"beforeNonSaleable\":" + unavailableBefore + ",\"targetSaleable\":" + targetSaleable + ",\"targetNonSaleable\":" + targetNonSaleable + "}";
        jdbc.update("INSERT INTO noon_opening_audit(proposal_no,site_code,action,operator,detail_json) VALUES(?,?,'CONFIRM',?,?)", proposalNo, site, operator, detail);
        return 1;
    }

    /** 批量确认同一站点批次，任一商品失败时整批回滚。 */
    @Transactional(rollbackFor = Exception.class)
    public int confirmLines(String site, String proposalNo, String operator, List<OpeningConfirmItem> items) {
        if(items==null || items.isEmpty() || items.size()>200) throw new IllegalArgumentException("请选择 1 至 200 条期初建议");
        var keys=new java.util.HashSet<String>();
        for(var item:items) if(item==null || item.partnerSku()==null || !keys.add(item.partnerSku())) throw new IllegalArgumentException("商品不能为空或重复");
        int count=0;
        for(var item:items) count+=confirmLine(site,proposalNo,item.partnerSku(),operator,item.expectedCurrentSaleable(),item.expectedCurrentNonSaleable(),item.targetSaleable(),item.targetNonSaleable(),item.unitCostCny());
        return count;
    }

    /** 用户确认后建账：需显式 proposalNo、站点、操作人、unitCost；成本为 null 拒绝（不造零成本）。 */
    @Transactional(rollbackFor = Exception.class)
    public int confirm(String siteCode, String proposalNo, String operator, java.math.BigDecimal unitCost)
    {
        String site = NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        if (proposalNo == null || proposalNo.isBlank()) throw new IllegalArgumentException("proposalNo 不能为空");
        if (operator == null || operator.isBlank()) throw new IllegalArgumentException("确认人不能为空");
        if (unitCost == null || unitCost.signum() <= 0)
            throw new IllegalArgumentException("期初成本未知或为 0，禁止建账（须先补真实成本）");

        List<Map<String, Object>> pending = jdbc.queryForList(
                "SELECT * FROM noon_opening_proposal WHERE proposal_no=? AND site_code=? AND status='PENDING' FOR UPDATE",
                proposalNo, site);
        if (pending.isEmpty()) return 0;
        if (pending.size() != 1)
            throw new IllegalStateException("当前确认只能填写一个成本；多商品期初需逐商品核对成本后再建账");
        List<Long> bindings = jdbc.queryForList("SELECT b.noon_warehouse_id FROM noon_fbn_ledger_binding b JOIN md_warehouse w ON w.id=b.noon_warehouse_id AND w.site_code=b.site_code WHERE b.site_code=? AND w.is_fbn=1 AND w.status='ACTIVE'", Long.class, site);
        if (bindings.size() != 1) throw new IllegalStateException("站点须先绑定启用的 FBN 虚拟仓，暂不能建期初");
        long warehouseId = bindings.get(0);
        for (Map<String, Object> proposal : pending)
        {
            if (!(proposal.get("sku_id") instanceof Number sku))
                throw new IllegalStateException("商品未匹配系统 SKU，暂不能建期初");
            String partnerSku = (String) proposal.get("partner_sku");
            Integer partnerMappings = jdbc.queryForObject("SELECT COUNT(*) FROM md_partner_sku WHERE site_code=? AND business_model='noon' AND partner_sku=? AND sku_id=?", Integer.class, site, partnerSku, sku.longValue());
            Integer skuMappings = jdbc.queryForObject("SELECT COUNT(*) FROM md_partner_sku WHERE site_code=? AND business_model='noon' AND sku_id=?", Integer.class, site, sku.longValue());
            Integer partnerTotal = jdbc.queryForObject("SELECT COUNT(*) FROM md_partner_sku WHERE site_code=? AND business_model='noon' AND partner_sku=?", Integer.class, site, partnerSku);
            if (partnerMappings == null || partnerMappings != 1 || skuMappings == null || skuMappings != 1 || partnerTotal == null || partnerTotal != 1)
                throw new IllegalStateException("商品映射有歧义或已变化，请先核对");
            Integer existing = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM inv_stock_ledger l JOIN md_warehouse w ON w.id=l.warehouse_id "
                            + "WHERE l.sku_id=? AND l.site_code=? AND w.site_code=? AND w.is_fbn=1 AND w.id<>(SELECT system_warehouse_id FROM noon_fbn_ledger_binding WHERE site_code=l.site_code)",
                    Integer.class, sku.longValue(), site, site);
            if (existing != null && existing > 0)
                throw new IllegalStateException("已有 FBN 库存记录，须先核对期初重叠，暂不能追加建账");
            if (((Number) proposal.get("qty_non_saleable")).intValue() > 0)
                throw new IllegalStateException("包含不可售库存，须先完善不可售期初处理，暂不能建账");
        }
        int built = 0;
        for (Map<String, Object> p : pending)
        {
            Long skuId = (Long) p.get("sku_id");
            String skuCode = jdbc.queryForObject("SELECT sku_code FROM md_sku WHERE id=?", String.class, skuId);
            int qty = ((Number) p.get("qty_saleable")).intValue();
            if (qty <= 0) continue; // 无可售量不建批；不可售另按待补处理，不伪造
            String batchNo = "OPEN:" + site + ":" + proposalNo + ":" + skuId;
            int inserted = jdbc.update("INSERT IGNORE INTO inv_batch"
                            + "(batch_no,sku_id,warehouse_id,site_code,received_at,qty_in,qty_remaining,"
                            + "unit_cost,currency,fx_rate,source_type,status) "
                            + "SELECT ?,?,w.id,?,?,?,?,?,'CNY',1,'ADJUSTMENT','OPEN' "
                            + "FROM md_warehouse w WHERE w.site_code=? AND w.is_fbn=1 AND w.id=?",
                    batchNo, skuId, site, p.get("snapshot_at"), qty, qty, unitCost, site, warehouseId);
            if (inserted > 0)
            {
                jdbc.update("INSERT INTO inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable,qty_in_transit) "
                                + "SELECT ?,w.id,?,?,0,0 FROM md_warehouse w WHERE w.site_code=? AND w.is_fbn=1 AND w.id=? "
                                + "ON DUPLICATE KEY UPDATE qty_available=qty_available+?",
                        skuId, site, qty, site, warehouseId, qty);
                built++;
            }
            jdbc.update("UPDATE noon_opening_proposal SET status='CONFIRMED',cost_status='PROVIDED',unit_cost=?,"
                            + "confirmed_by=?,confirmed_at=? WHERE id=?",
                    unitCost, operator, Timestamp.valueOf(LocalDateTime.now()), p.get("id"));
            jdbc.update("INSERT INTO noon_opening_audit(proposal_no,site_code,action,operator,detail_json) "
                            + "VALUES(?,?, 'CONFIRM',?,?)", proposalNo, site, operator,
                    "{\"skuId\":" + skuId + ",\"qty\":" + qty + "}");
        }
        return built;
    }
}
