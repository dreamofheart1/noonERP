package com.yx.noon.shipment;

import java.awt.image.BufferedImage;
import java.io.*;
import java.math.*;
import java.net.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.poi.hssf.usermodel.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;

/** 在货代提供的 BIFF8 模板上写入已保存的装箱行。 */
public final class PackingExcel {
    private PackingExcel() {}
    private static final int FIRST = 11, TOTAL = 25;

    @SuppressWarnings("unchecked")
    public static byte[] export(Map<String,Object> head) throws IOException {
        var boxes = (List<FirstLegService.Box>) head.get("boxes");
        var items = (List<Map<String,Object>>) head.get("items");
        if (boxes.isEmpty()) throw new IllegalArgumentException("请先保存装箱明细");
        Map<Long,Map<String,Object>> lines = new HashMap<>();
        Map<Long,Integer> left = new HashMap<>();
        for (var item : items) {
            long key = ((Number)item.get("item_id")).longValue();
            lines.put(key,item);
            left.put(key,((Number)item.get("qty_ordered")).intValue());
        }
        int count = 0;
        for (var box : boxes) for (var line : box.lines()) {
            count++;
            if (!left.containsKey(line.itemId()) || left.merge(line.itemId(),-line.qty(),Integer::sum)<0)
                throw new IllegalArgumentException("装箱数量与采购明细不符，请重新核对");
        }
        if (left.values().stream().anyMatch(q -> q != 0))
            throw new IllegalArgumentException("还有商品未装箱，请完成装箱并保存后再下载");
        if (count > 65500) throw new IllegalArgumentException("装箱行数超过 XLS 模板上限");
        try (var in = PackingExcel.class.getResourceAsStream("/templates/noon-packing.xls");
             var book = new HSSFWorkbook(in); var out = new ByteArrayOutputStream()) {
            var sheet = book.getSheetAt(0);
            int total = Math.max(TOTAL, FIRST + count);
            // WPS 的旧版 XLS 缺少内部 EXTERNALBOOK，POI shiftRows 无法处理。
            // 倒序平移页尾，合计公式稍后按实际范围重建。
            if (total > TOTAL) {
                for (int i=sheet.getNumMergedRegions()-1;i>=0;i--) {
                    var region=sheet.getMergedRegion(i);
                    if (region.getFirstRow()<TOTAL) continue;
                    sheet.removeMergedRegion(i);
                    sheet.addMergedRegion(new CellRangeAddress(region.getFirstRow()+total-TOTAL,
                            region.getLastRow()+total-TOTAL,region.getFirstColumn(),region.getLastColumn()));
                }
                for (int i=sheet.getLastRowNum();i>=TOTAL;i--) {
                    var src=sheet.getRow(i);
                    if (src==null) continue;
                    var dest=sheet.createRow(i+total-TOTAL);
                    dest.setHeight(src.getHeight());
                    for (Cell cell : src) {
                        var copy=dest.createCell(cell.getColumnIndex());
                        copy.setCellStyle(cell.getCellStyle());
                        if (cell.getCellType()==CellType.STRING) copy.setCellValue(cell.getRichStringCellValue());
                    }
                    sheet.removeRow(src);
                }
            }
            var sample = sheet.getRow(FIRST);
            for (int i=FIRST;i<total;i++) {
                var row = i<TOTAL ? sheet.getRow(i) : sheet.createRow(i);
                if (i>=TOTAL) {
                    row.setHeight(sample.getHeight());
                    for (int[] pair : new int[][]{{1,2},{8,9},{10,12}})
                        sheet.addMergedRegion(new CellRangeAddress(i,i,pair[0],pair[1]));
                }
                for (int c=0;c<16;c++) {
                    var cell = row.getCell(c,Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
                    if (i>=TOTAL) cell.setCellStyle(sample.getCell(c).getCellStyle());
                    cell.setBlank();
                }
            }
            var money = book.createCellStyle();
            money.cloneStyleFrom(sample.getCell(8).getCellStyle());
            money.setDataFormat(book.createDataFormat().getFormat("0.00##"));
            var text = book.createCellStyle();
            text.cloneStyleFrom(sample.getCell(1).getCellStyle());
            text.setWrapText(true);
            Map<String,Integer> pictures = new HashMap<>();
            long deadline = System.nanoTime()+20_000_000_000L;
            int pos = FIRST;
            Set<String> numbers = new HashSet<>();
            for (var box : boxes) {
                String suffix=box.number().trim().replaceFirst("^0+(?=[0-9]+$)", "");
                String number=boxes.size()+"-"+suffix;
                if (!numbers.add(number)) throw new IllegalArgumentException("导出箱号重复，请检查 "+number);
                boolean first=true;
                for (var line : box.lines()) {
                    var item=lines.get(line.itemId());
                    var row=sheet.getRow(pos++);
                    row.getCell(0).setCellValue(number);
                    row.getCell(1).setCellStyle(text);
                    row.getCell(1).setCellValue(Objects.toString(item.get("name_en"),""));
                    if (first) row.getCell(5).setCellValue(1);
                    first=false;
                    row.getCell(6).setCellValue(Objects.toString(item.get("sku_code"),""));
                    row.getCell(7).setCellValue(line.qty());
                    BigDecimal price=(BigDecimal)item.get("unit_price");
                    BigDecimal rate=(BigDecimal)item.get("fx_rate");
                    if ("CNY".equals(item.get("currency"))) rate=BigDecimal.ONE;
                    if (price==null || rate==null || rate.signum()<=0)
                        throw new IllegalArgumentException("请核对采购单价与人民币汇率");
                    row.getCell(8).setCellStyle(money);
                    row.getCell(8).setCellValue(price.multiply(rate).setScale(4,RoundingMode.HALF_UP).doubleValue());
                    row.getCell(10).setCellStyle(money);
                    row.getCell(10).setCellFormula("ROUND(H"+pos+"*I"+pos+",4)");
                    String url=Objects.toString(item.get("image_url"),"");
                    int picture=pictures.computeIfAbsent(url,u -> thumbnail(book,u,deadline));
                    if (picture>0) {
                        var anchor=new HSSFClientAnchor(70,10,950,246,(short)15,pos-1,(short)15,pos-1);
                        sheet.createDrawingPatriarch().createPicture(anchor,picture);
                    } else row.getCell(15).setCellValue("待补图");
                }
            }
            var footer=sheet.getRow(total);
            for (int c : new int[]{5,7,10}) {
                String col=String.valueOf((char)('A'+c));
                footer.getCell(c).setCellFormula("SUM("+col+"12:"+col+total+")");
            }
            book.getCreationHelper().createFormulaEvaluator().evaluateAll();
            book.write(out);
            return out.toByteArray();
        }
    }

    private static int thumbnail(HSSFWorkbook book,String url,long deadline) {
        if (url.isBlank() || System.nanoTime()>deadline) return -1;
        try {
            URI uri=URI.create(url);
            if (!"https".equals(uri.getScheme()) || !"f.nooncdn.com".equals(uri.getHost())
                    || uri.getPort()!=-1 || uri.getUserInfo()!=null) return -1;
            var conn=(HttpURLConnection)uri.toURL().openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(3000);
            try (var input=conn.getInputStream()) {
                byte[] bytes=input.readNBytes(4_000_001);
                if (bytes.length>4_000_000) return -1;
                var image=ImageIO.read(new ByteArrayInputStream(bytes));
                if (image==null) return -1;
                var thumb=new BufferedImage(160,160,BufferedImage.TYPE_INT_RGB);
                var g=thumb.createGraphics();
                g.setColor(java.awt.Color.WHITE);
                g.fillRect(0,0,160,160);
                double scale=160d/Math.max(image.getWidth(),image.getHeight());
                int w=(int)(scale*image.getWidth()), h=(int)(scale*image.getHeight());
                g.drawImage(image,(160-w)/2,(160-h)/2,w,h,null);
                g.dispose();
                var out=new ByteArrayOutputStream();
                ImageIO.write(thumb,"jpg",out);
                return book.addPicture(out.toByteArray(),Workbook.PICTURE_TYPE_JPEG);
            } finally { conn.disconnect(); }
        } catch (IOException | IllegalArgumentException e) { return -1; }
    }
}
