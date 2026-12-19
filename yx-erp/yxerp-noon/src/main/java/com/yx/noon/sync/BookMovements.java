package com.yx.noon.sync;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** 发货按明细号覆盖旧送达事件。流水只有站点日期，不推断期初当天的先后顺序。 */
final class BookMovements {
    static final String SOURCE = """
          SELECT m.posted_date,m.transaction_type,m.item_nr,m.quantity,m.sku,m.partner_sku,
                 p.partner AS partner,p.code AS code
            FROM noon_fbn_movement m LEFT JOIN (
              SELECT p.noon_sku,MIN(TRIM(p.partner_sku)) partner,MIN(s.sku_code) code
                FROM md_partner_sku p JOIN md_sku s ON s.id=p.sku_id
               WHERE p.business_model='noon' AND p.site_code IN ('SHARED',?)
               GROUP BY p.noon_sku HAVING COUNT(DISTINCT p.sku_id)=1 AND COUNT(DISTINCT p.partner_sku)=1
            ) p ON m.sku=p.noon_sku
           WHERE m.site_code=?
          """;
    static ZoneId zone(String site) { return ZoneId.of("AE".equals(site)?"Asia/Dubai":"Asia/Riyadh"); }

    static void apply(JdbcTemplate db,String site,Instant start,Instant end,
                      List<InventoryBookReplay.Event> events,List<String> issues) {
        var zone=zone(site);
        var rows=db.queryForList(SOURCE+"""
             AND m.transaction_type IN ('Customer Shipment','Return Reinbound','Relabel')
             AND m.posted_date<=? ORDER BY m.posted_date,m.id
             """,site,site,end.atZone(zone).toLocalDate());
        var seen=new HashSet<String>();
        var shipments=new HashMap<String,String>();
        for (var e:events) if ("SALE".equals(e.type())) shipments.put(e.id(),e.sku());
        var posted=new ArrayList<InventoryBookReplay.Event>();
        var changes=new TreeMap<String,Integer>();
        int boundary=0;
        Instant lastRelabel=Instant.EPOCH;
        boolean missingLabel=false;
        for (var r:rows) {
            String type=r.get("transaction_type").toString();
            LocalDate day=LocalDate.parse(r.get("posted_date").toString());
            String sku=(String)r.get("partner");
            String id=r.get("item_nr").toString().trim();
            int q=((Number)r.get("quantity")).intValue();
            if (sku==null || sku.isBlank()) { if ("Relabel".equals(type)) missingLabel=true; issues.add(r.get("sku")+"：流水映射缺失或不唯一"); continue; }
            boolean sale="Customer Shipment".equals(type);
            if (sale && !id.isEmpty()) shipments.put(id,sku);
            if (start!=null && !day.isAfter(start.atZone(zone).toLocalDate())) {
                if (day.equals(start.atZone(zone).toLocalDate())) boundary++;
                if (sale) seen.add(id);
                continue;
            }
            if ("Relabel".equals(type)) {
                changes.merge(sku,q,Integer::sum);
                lastRelabel=day.atStartOfDay(zone).toInstant();
                continue;
            }
            if (id.isBlank() || (sale?q!=-1:q!=1)) {
                issues.add(sku+"：发货或回仓明细号、数量异常"); continue;
            }
            if (sale) seen.add(id);
            else if (!sku.equals(shipments.get(id)) && !(start!=null && !shipments.containsKey(id))) {
                issues.add(id+"：退货未匹配原发货"); continue;
            }
            posted.add(new InventoryBookReplay.Event(sale?"SALE":"RETURN",id,sku,q,day.atStartOfDay(zone).toInstant()));
        }
        events.removeIf(e -> "SALE".equals(e.type()) && seen.contains(e.id()));
        events.addAll(posted);
        if (boundary>0) issues.add("期初当天 "+boundary+" 条流水仅有日期，未重复计入，请核对");
        // 换标仅在本期所有腿可平衡时按 SKU 净变动记账。
        Instant labelTime=lastRelabel;
        if (!missingLabel && changes.values().stream().mapToLong(Integer::longValue).sum()==0) {
            changes.forEach((sku,q)->{if(q!=0) events.add(new InventoryBookReplay.Event("RELABEL",sku,sku,q,labelTime));});
        } else issues.add("换标数量不平，暂未入账");
    }

    record Loss(long lost,long found) {
        long net() { return lost-found; }
    }
    record Summary(Map<String,Loss> items,String note,List<Map<String,Object>> entries) {}
    static Summary losses(JdbcTemplate db,Map<String,Object> book,long run) {
        String site=book.get("site_code").toString();
        var snapshots=db.queryForList("SELECT captured_at FROM noon_fbn_sync_run WHERE site_code=? AND id=?",java.sql.Timestamp.class,site,run);
        if (snapshots.size()!=1) throw new IllegalArgumentException("找不到本站点快照");
        var to=snapshots.get(0).toLocalDateTime().atZone(ZoneId.of("Asia/Shanghai")).withZoneSameInstant(zone(site)).toLocalDate();
        var from=book.get("opening_at")==null?null:Instant.parse(book.get("opening_at").toString()).atZone(zone(site)).toLocalDate().plusDays(1);
        if (from!=null && from.isAfter(to)) return new Summary(Map.of(),"所选快照未晚于期初日期，不统计丢失与找回。",List.of());
        var dates=db.queryForList("SELECT posted_date FROM noon_fbn_movement_day WHERE site_code=? AND posted_date<=? ORDER BY posted_date",java.sql.Date.class,site,to);
        if(from==null && !dates.isEmpty()) from=dates.get(0).toLocalDate();
        if (from==null || from.isAfter(to)) return new Summary(Map.of(),"该日期范围无流水，无法核实丢失。",List.of());
        var entries=db.queryForList(SOURCE+" AND m.transaction_type='Lost and Found' AND m.posted_date BETWEEN ? AND ? ORDER BY m.posted_date,m.id",site,site,from,to);
        var result=new TreeMap<String,Loss>();
        int unknown=0;
        for(var r:entries) {
            String key=(String)r.get("code");
            if(key==null){unknown++;continue;}
            long q=((Number)r.get("quantity")).longValue();
            result.merge(key,new Loss(Math.max(-q,0),Math.max(q,0)),(a,b)->new Loss(a.lost+b.lost,a.found+b.found));
        }
        var first=from;
        long covered=dates.stream().filter(d->!d.toLocalDate().isBefore(first)).count();
        String note=from==null?"未拉取流水":("流水 "+from+" 至 "+to+"，缺 "+(to.toEpochDay()-from.toEpochDay()+1-covered)+" 天");
        return new Summary(result,note+"，未匹配 "+unknown+" 条。按站点日期汇总，期初当天不计，快照当天可能有时差。",entries);
    }
}
