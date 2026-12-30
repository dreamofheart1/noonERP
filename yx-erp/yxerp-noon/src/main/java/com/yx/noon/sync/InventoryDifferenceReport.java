package com.yx.noon.sync;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;

public final class InventoryDifferenceReport {
    private static final class Stock {
        final Set<String> partners = new TreeSet<>(), codes = new TreeSet<>();
        long available, good, bad;
        boolean listed;
        long delta() { return available - good - bad; }
    }

    public static byte[] export(JdbcTemplate db, Map<String,Object> book, long snapshotId, InventoryBookInitializationPlanner.Plan plan, boolean positiveLossOnly) throws IOException {
        Object site = book.get("site_code");
        var runs = db.queryForList("SELECT captured_at,row_count FROM noon_fbn_sync_run WHERE site_code=? AND id=?", site, snapshotId);
        if (runs.size() != 1) throw new IllegalArgumentException("找不到本站点的库存快照");
        Object time = runs.get(0).get("captured_at");
        Map<String,Stock> items = new TreeMap<>();
        Map<String,String> mapping = new HashMap<>();
        db.query("""
                SELECT s.sku_code,p.partner_sku,p.noon_sku FROM md_partner_sku p JOIN md_sku s ON s.id=p.sku_id
                WHERE p.business_model='noon' AND p.site_code IN ('SHARED',?) ORDER BY p.site_code='SHARED' DESC
                """, r -> {
            String key = r.getString(1), partner = r.getString(2).trim();
            mapping.put(partner,key);
            Stock item = items.computeIfAbsent(key,k -> new Stock());
            item.partners.add(partner);
            if (r.getString(3)!=null) item.codes.add(r.getString(3));
        }, site);
        plan.quantities().forEach((partner,q)->items.computeIfAbsent(mapping.getOrDefault(partner,partner),
                k->new Stock()).available+=q);
        var snapshot = db.queryForList("""
                SELECT partner_sku,sku,COALESCE(saleable,0) AS saleable,COALESCE(non_saleable,0) AS non_saleable FROM noon_fbn_inventory_snapshot
                WHERE site_code=? AND captured_at=?
                """,site,time);
        if (snapshot.size()!=((Number)runs.get(0).get("row_count")).intValue())
            throw new IllegalArgumentException("快照明细不完整，请重新选择快照");
        for (var row : snapshot) {
            String partner = Objects.toString(row.get("partner_sku"),"").trim();
            if (partner.isEmpty()) continue;
            Stock item = items.computeIfAbsent(mapping.getOrDefault(partner,partner),k -> new Stock());
            item.listed = true;
            item.partners.add(partner);
            if (row.get("sku")!=null) item.codes.add(row.get("sku").toString());
            item.good += ((Number)row.getOrDefault("saleable",0)).longValue();
            item.bad += ((Number)row.getOrDefault("non_saleable",0)).longValue();
        }
        var losses=BookMovements.losses(db,book,snapshotId);
        items.entrySet().removeIf(entry -> {
            var loss = losses.items().get(entry.getKey());
            return entry.getValue().delta() == 0 || (positiveLossOnly && (loss == null || loss.net() <= 0));
        });
        try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            Sheet summary = table(wb,"Review",new int[]{26,112},"Noon FBN","Inventory reconciliation request");
            line(summary,"Market",site);
            line(summary,"ERP warehouse",db.queryForObject("SELECT warehouse_code FROM md_warehouse WHERE id=? AND site_code=?",String.class,book.get("warehouse_id"),site));
            line(summary,"Opening basis",book.get("opening_mode")+"   "+Objects.toString(book.get("opening_at"),""));
            line(summary,"ERP cutoff",plan.end());
            line(summary,"Noon snapshot",time);
            line(summary,"Time basis","Snapshot in UTC+8. Movements use local posting dates including the cutoff day. Intraday timing may differ.");
            line(summary,"Request","Please trace receipts, deliveries, returns, transfers and adjustments for the listed items.");
            line(summary,"Follow-up","Please provide movement references and advise on reimbursement for any verified losses.");
            line(summary,"Difference","ERP expected less Noon saleable and non-saleable. Positive values require review, not proof of loss.");
            if (positiveLossOnly) line(summary,"Scope","Only differing SKUs with positive net loss (recorded losses minus recoveries) are included.");
            line(summary,"Not listed","Missing snapshot lines count as zero for comparison only. Please verify actual stock.");
            line(summary,"Review flags",plan.issues().size());
            line(summary,"Movements","Signed ERP entries for differing SKUs only. Opening balances and manual changes may be separate.");
            Sheet diff = table(wb,"Differences",new int[]{23,25,34,15,14,17,15,15,18,14,14,14,20},
                    "ERP SKU","Partner SKU","Noon SKU","ERP expected","Saleable","Non-saleable","Noon total","Difference","Snapshot","Lost","Found","Net loss","Unexplained");
            Sheet unexplained=table(wb,"Review needed",new int[]{24,38,18,15,22},
                    "ERP SKU","Noon SKU","Difference","Net loss","Unexplained");
            var keys = new ArrayList<>(items.keySet());
            keys.sort(Comparator.<String>comparingLong(k -> items.get(k).delta()).reversed());
            long positive=0,reverse=0;
            for (String key : keys) {
                Stock i = items.get(key);
                var loss=losses.items().getOrDefault(key,new BookMovements.Loss(0,0));
                line(diff,key,String.join(", ",i.partners),String.join(", ",i.codes),i.available,i.good,i.bad,
                        i.good+i.bad,i.delta(),i.listed?"Listed":"Not listed",loss.lost(),loss.found(),loss.net(),i.delta()-loss.net());
                if(i.delta()!=loss.net()) line(unexplained,key,String.join(", ",i.codes),i.delta(),loss.net(),i.delta()-loss.net());
                positive += Math.max(0,i.delta());
                reverse += Math.max(0,-i.delta());
            }
            line(summary,"ERP higher (units)",positive);
            line(summary,"Noon higher (units)",reverse);
            Sheet refs = table(wb,"Movements",new int[]{23,23,15,46,15,34},
                    "ERP SKU","Partner SKU","Source","Reference","Unit change","Event time (source)");
            for(var event:plan.events()) {
                String key=mapping.getOrDefault(event.sku(),event.sku());
                if(items.containsKey(key)) line(refs,key,event.sku(),event.type(),event.id(),event.change(),
                        event.occurredAt().equals(java.time.Instant.EPOCH)?"":event.occurredAt().toString());
            }
            for (Sheet sheet : List.of(diff,refs))
                if (sheet.getLastRowNum()>0) sheet.setAutoFilter(new CellRangeAddress(0,sheet.getLastRowNum(),0,sheet.getRow(0).getLastCellNum()-1));
            line(summary,"Unexplained","ERP minus snapshot minus net loss. Check timing and report coverage before filing a claim.");
            Sheet lossRows=table(wb,"Lost and Found",new int[]{20,24,32,18,16,35},
                    "Posted date","Partner SKU","Noon SKU","Change","Warehouse","Reference");
            for (var r:losses.entries()) {
                if (positiveLossOnly && (r.get("code") == null || !items.containsKey(r.get("code")))) continue;
                line(lossRows,r.get("posted_date"),r.get("partner_sku"),r.get("sku"),r.get("quantity"),r.get("warehouse_code"),r.get("document_number"));
            }
            if(lossRows.getLastRowNum()>0) lossRows.setAutoFilter(new CellRangeAddress(0,lossRows.getLastRowNum(),0,5));
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static Sheet table(Workbook wb,String name,int[] widths,String... headers) {
        Sheet sheet = wb.createSheet(name);
        sheet.createFreezePane(0,1);
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        line(sheet,(Object[])headers);
        sheet.getRow(0).setHeightInPoints(23);
        for (int j=0;j<headers.length;j++) {
            sheet.setColumnWidth(j,widths[j]*256);
            sheet.getRow(0).getCell(j).setCellStyle(style);
        }
        return sheet;
    }

    private static void line(Sheet sheet,Object... fields) {
        Row row = sheet.createRow(sheet.getPhysicalNumberOfRows());
        for (int j=0;j<fields.length;j++) {
            Cell cell = row.createCell(j);
            if (fields[j] instanceof Number n) cell.setCellValue(n.doubleValue());
            else cell.setCellValue(Objects.toString(fields[j],""));
        }
    }
}
