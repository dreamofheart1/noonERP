package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import jakarta.annotation.PreDestroy;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class FbnMovementService {
    private final FbnMovementSource source;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final SiteAuthGuard guard;
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private final Map<String,Progress> jobs = new ConcurrentHashMap<>();
    public record Progress(boolean running, String message) {}

    public FbnMovementService(FbnMovementSource source, JdbcTemplate db, TransactionTemplate tx, SiteAuthGuard guard) {
        this.source=source;
        this.db=db;
        this.tx=tx;
        this.guard=guard;
    }

    @PreDestroy
    public void stop() { workers.shutdownNow(); }

    private String check(String code) {
        String site=NoonSellerLabClient.requireSite(code);
        guard.requireSite(site);
        return site;
    }

    public Map<String,Object> status(String code) {
        String site=check(code);
        var coverage=db.queryForMap("""
                SELECT MIN(posted_date) AS firstDay, MAX(posted_date) AS lastDay, COUNT(*) AS days,
                  COALESCE(DATEDIFF(MAX(posted_date),MIN(posted_date))+1-COUNT(*),0) AS gaps,
                  MAX(synced_at) AS lastSync FROM noon_fbn_movement_day WHERE site_code=?
                """,site);
        return Map.of("coverage",coverage,"progress",jobs.getOrDefault(site,new Progress(false,"")));
    }

    public synchronized void start(String code, LocalDate from, LocalDate to) {
        String site=check(code);
        if (jobs.containsKey(site) && jobs.get(site).running()) throw new IllegalArgumentException("该站点正在拉取");
        LocalDate today=LocalDate.now(ZoneId.of(site.equals("SA")?"Asia/Riyadh":"Asia/Dubai"));
        if (from==null && to==null) {
            var firstGap=db.queryForObject("""
                    SELECT MIN(d.posted_date) FROM noon_fbn_movement_day d
                    WHERE site_code=? AND NOT EXISTS (SELECT 1 FROM noon_fbn_movement_day n
                        WHERE n.site_code=d.site_code AND n.posted_date=DATE_ADD(d.posted_date,INTERVAL 1 DAY))
                    """,java.sql.Date.class,site);
            if (firstGap==null) throw new IllegalArgumentException("首次拉取请选择历史日期范围");
            var first=db.queryForObject("SELECT MIN(posted_date) FROM noon_fbn_movement_day WHERE site_code=?",java.sql.Date.class,site);
            from=firstGap.toLocalDate().minusDays(6);
            if (from.isBefore(first.toLocalDate())) from=first.toLocalDate();
            to=today;
        }
        if (from==null || to==null || from.isAfter(to) || to.isAfter(today) || from.isBefore(LocalDate.of(2022,7,1)))
            throw new IllegalArgumentException("请选择 2022 年 7 月起至站点当天的有效日期范围");
        LocalDate start=from,end=to;
        jobs.put(site,new Progress(true,"准备生成报表"));
        workers.execute(()->sync(site,start,end));
    }

    private void sync(String site, LocalDate first, LocalDate last) {
        int count=0;
        LocalDate start=first;
        try {
            while (!start.isAfter(last)) {
                LocalDate end=start.plusDays(30).isAfter(last)?last:start.plusDays(30);
                jobs.put(site,new Progress(true,"正在拉取 "+start+" 至 "+end+"，已写入 "+count+" 条"));
                var report=source.fetch(site,start,end);
                replace(site,start,end,report);
                count+=report.rows().size();
                start=end.plusDays(1);
            }
            jobs.put(site,new Progress(false,first+" 至 "+last+" 拉取完成，共 "+count+" 条"));
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            jobs.put(site,new Progress(false,"从 "+start+" 起未完成，已写入 "+count+" 条。请检查 Noon 报表后重试该时段"));
        }
    }

    void replace(String site, LocalDate start, LocalDate end, FbnMovementSource.Report report) {
        tx.executeWithoutResult(status -> {
            List<Object> dates=new ArrayList<>();
            start.datesUntil(end.plusDays(1)).forEach(day -> Collections.addAll(dates,site,day,report.code()));
            String markers=String.join(",",Collections.nCopies(dates.size()/3,"(?,?,?,NOW())"));
            dates.add(report.code());
            db.update("INSERT INTO noon_fbn_movement_day(site_code,posted_date,report_code,synced_at) VALUES "+markers+
                    " ON DUPLICATE KEY UPDATE report_code=?,synced_at=NOW()",dates.toArray());
            db.update("DELETE FROM noon_fbn_movement WHERE site_code=? AND posted_date BETWEEN ? AND ?",site,start,end);
            for (int i=0;i<report.rows().size();i+=200) {
                var batch=report.rows().subList(i,Math.min(i+200,report.rows().size()));
                List<Object> args=new ArrayList<>();
                for (var r:batch) Collections.addAll(args,site,r.day(),r.get("warehouse_code"),r.get("transaction_type"),
                        r.get("partner_sku"),r.get("sku"),r.get("document_number"),r.get("item_nr"),r.get("reason"),r.quantity(),r.raw());
                db.update("""
                        INSERT INTO noon_fbn_movement(site_code,posted_date,warehouse_code,transaction_type,partner_sku,sku,
                            document_number,item_nr,reason,quantity,source_row) VALUES
                        """+String.join(",",Collections.nCopies(batch.size(),"(?,?,?,?,?,?,?,?,?,?,?)")),args.toArray());
            }
        });
    }

    public Map<String,Object> list(String code,String sku,String type,LocalDate from,LocalDate to,int offset) {
        String site=check(code);
        String where=" WHERE site_code=?";
        List<Object> args=new ArrayList<>(List.of(site));
        if (!sku.isBlank()) {
            where+=" AND (LOCATE(?,partner_sku)>0 OR LOCATE(?,sku)>0)";
            args.add(sku.trim()); args.add(sku.trim());
        }
        if (!type.isBlank()) { where+=" AND transaction_type=?"; args.add(type); }
        if (from!=null) { where+=" AND posted_date>=?"; args.add(from); }
        if (to!=null) { where+=" AND posted_date<=?"; args.add(to); }
        var totals=db.queryForMap("SELECT COUNT(*) AS total,COALESCE(SUM(quantity),0) AS net FROM noon_fbn_movement"+where,args.toArray());
        args.add(Math.max(offset,0));
        var rows=db.queryForList("""
                SELECT posted_date,warehouse_code,transaction_type,partner_sku,sku,document_number,item_nr,reason,quantity,
                    source_row->>'$.barcode' AS barcode,source_row->>'$.rtv_awb_nrs' AS awb
                FROM noon_fbn_movement
                """+where+" ORDER BY posted_date DESC,id DESC LIMIT 50 OFFSET ?",args.toArray());
        return Map.of("rows",rows,"totals",totals,"types",db.queryForList(
                "SELECT DISTINCT transaction_type FROM noon_fbn_movement WHERE site_code=? ORDER BY transaction_type",String.class,site));
    }

    public List<Map<String,Object>> inboundForAsn(String code, String number) {
        String site = check(code);
        if (number == null || number.isBlank()) throw new IllegalArgumentException("请输入平台 ASN 单号");
        return db.queryForList("""
                SELECT DATE_FORMAT(posted_date,'%Y-%m-%d') AS postedDate, warehouse_code AS warehouse,
                       TRIM(partner_sku) AS partnerSku, TRIM(sku) AS sku, quantity
                FROM noon_fbn_movement
                WHERE site_code=? AND document_number=? AND transaction_type='Inbound Received'
                ORDER BY posted_date, warehouse_code, id
                """, site, number.trim());
    }

    public Map<String,Object> compare(String code) {
        String site=check(code);
        var runs=db.queryForList("SELECT captured_at FROM noon_fbn_sync_run WHERE site_code=? ORDER BY captured_at DESC LIMIT 1",site);
        if (runs.isEmpty()) throw new IllegalArgumentException("该站点还没有库存快照");
        Object time=runs.get(0).get("captured_at");
        var rows=db.queryForList("""
                SELECT partner_sku,SUM(q) AS balance,SUM(s) AS snapshot,SUM(q)-SUM(s) AS difference,
                       MAX(listed) AS listed,MAX(recorded) AS recorded
                FROM (
                  SELECT partner_sku,quantity q,0 s,0 listed,1 recorded FROM noon_fbn_movement
                    WHERE site_code=? AND posted_date<=DATE(?)
                  UNION ALL
                  SELECT TRIM(partner_sku),0,COALESCE(saleable,0)+COALESCE(non_saleable,0),1,0
                    FROM noon_fbn_inventory_snapshot WHERE site_code=? AND captured_at=?
                ) a GROUP BY partner_sku ORDER BY ABS(SUM(q)-SUM(s)) DESC,partner_sku
                """,site,time,site,time);
        return Map.of("capturedAt",time,"rows",rows);
    }
}
