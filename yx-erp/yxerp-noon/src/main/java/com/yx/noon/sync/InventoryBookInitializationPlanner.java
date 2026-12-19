package com.yx.noon.sync;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 把一份起点、平台实收和销售记录组合成只读初始化计划。 */
@Service
public class InventoryBookInitializationPlanner {
    public record Plan(Instant start, Instant end, Map<String,Integer> quantities,
                       List<InventoryBookReplay.Event> events, List<String> issues) {}
    private final InventoryBookOpeningLoader openings;
    private final InventoryBookAsnSource asns;
    private final InventoryBookSalesSource sales;
    private final org.springframework.jdbc.core.JdbcTemplate db;

    public InventoryBookInitializationPlanner(InventoryBookOpeningLoader openings,
            InventoryBookAsnSource asns, InventoryBookSalesSource sales,org.springframework.jdbc.core.JdbcTemplate db) {
        this.db=db;
        this.openings=openings; this.asns=asns; this.sales=sales;
    }

    public Plan plan(String site, String mode, Long snapshotId, Instant end) {
        if(end==null) throw new IllegalArgumentException("缺少计算截止时间");
        Instant start=null;
        Map<String,Integer> opening=Map.of();
        if("SNAPSHOT".equals(mode) && snapshotId!=null) {
            var result=openings.load(site,snapshotId);
            start=result.capturedAt(); opening=result.quantities();
        } else if(!"ZERO".equals(mode) || snapshotId!=null) {
            throw new IllegalArgumentException("建账起点无效");
        }
        return replay(site, start, opening, end);
    }

    // 站点当天的原始快照可被后续同步替换，已创建账本始终沿用建仓时的期初。
    Plan replay(String site, Instant start, Map<String,Integer> opening, Instant end) {
        var receipts = start == null ? asns.load(site, true) : asns.load(site);
        var delivered=sales.load(site);
        List<String> issues=new ArrayList<>();
        receipts.issues().forEach(i->issues.add("ASN "+i.asn()+"："+i.message()));
        delivered.issues().forEach(i->issues.add("销售 "+i.itemNr()+"："+i.message()));
        List<InventoryBookReplay.Event> events=new ArrayList<>(receipts.events());
        events.addAll(delivered.events());
        BookMovements.apply(db,site,start,end,events,issues);
        var calculation=InventoryBookReplay.calculate(opening,start,end,events);
        for(var entry:calculation.quantities().entrySet()) if(entry.getValue()<0)
            issues.add(entry.getKey()+"：计算结果为负数，请核对历史记录");
        return new Plan(start,end,calculation.quantities(),calculation.events(),List.copyOf(issues));
    }
}
