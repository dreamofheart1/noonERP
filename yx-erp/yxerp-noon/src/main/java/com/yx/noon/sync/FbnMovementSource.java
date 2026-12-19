package com.yx.noon.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class FbnMovementSource {
    private static final String ROOT = "https://fbn.noon.partners/_svc/export/";
    private static final String CATEGORY = "fbn_inventory_fbninventoryledgerreportdetailedview";
    private final ObjectMapper json = new ObjectMapper();
    private final NoonApiClient api;
    private final NoonSellerLabClient client;

    public FbnMovementSource(NoonApiClient api, NoonSellerLabClient client) {
        this.api = api;
        this.client = client;
    }

    record Report(String code, List<Entry> rows) {}
    record Entry(LocalDate day, Map<String,String> values, int quantity, String raw) {
        String get(String key) { return values.get(key).trim(); }
    }

    Report fetch(String site, LocalDate start, LocalDate end) throws IOException, InterruptedException {
        api.ensureLoggedIn();
        var params = Map.of("id_partner", Long.parseLong(api.projectCode().replaceFirst("^PRJ","")),
                "country",site.toLowerCase(Locale.ROOT),"from_date",start.toString(),"to_date",end.toString());
        String body = json.writeValueAsString(Map.of("exportCategoryCode",CATEGORY,
                "params",json.writeValueAsString(params),"channelCode","web"));
        String code = client.post(ROOT+"create",site,body).path("export").asText();
        if (!code.matches("EXP[A-Za-z0-9]+")) throw new IllegalStateException("报表生成失败");
        for (int i=0;i<180;i++) {
            Thread.sleep(4000);
            Report report = read(site,start,end,code);
            if (report!=null) return report;
        }
        throw new IllegalStateException("报表生成超时");
    }

    Report read(String site, LocalDate start, LocalDate end, String code) throws IOException {
        String body = json.writeValueAsString(Map.of("exportCode",code,"log",true));
        var report = client.post(ROOT+"status",site,body).path("export");
        String state = report.path("status_code").asText();
        if (Set.of("RUNNING","PENDING","QUEUED").contains(state)) return null;
        var params = json.readTree(report.path("params").asText());
        if (!"COMPLETE".equals(state) || !CATEGORY.equals(report.path("export_category_code").asText())
                || !code.equals(report.path("export_code").asText())
                || !site.equalsIgnoreCase(params.path("country").asText())
                || !start.toString().equals(params.path("from_date").asText())
                || !end.toString().equals(params.path("to_date").asText())
                || !api.projectCode().equals(params.path("project_code").asText()))
            throw new IllegalStateException("库存流水报表与请求不符");
        int count = json.readTree(report.path("result").asText()).path("total_rows").asInt(-1);
        String url = report.path("download_url").asText("");
        if (count==0 && url.isEmpty()) return new Report(code,List.of());
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme()) || !"storage.googleapis.com".equals(uri.getHost()))
            throw new IllegalStateException("未知报表下载地址");
        String csv = new String(api.download(url), StandardCharsets.UTF_8);
        return new Report(code,parse(csv,site,start,end,count));
    }

    // 交易没有稳定的逐行 ID。相同行可能是真实的多笔出库，必须保留。
    List<Entry> parse(String csv,String site,LocalDate start,LocalDate end,int expected) throws IOException {
        List<Entry> rows = new ArrayList<>();
        List<String> header = null, fields = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i=csv.startsWith("\uFEFF")?1:0;i<=csv.length();i++) {
            char c = i==csv.length()?'\n':csv.charAt(i);
            if (c=='"') {
                if (quoted && i+1<csv.length() && csv.charAt(i+1)=='"') { cell.append(c); i++; }
                else quoted=!quoted;
            } else if (!quoted && (c==',' || c=='\n' || c=='\r')) {
                if (fields.isEmpty() && cell.isEmpty() && c!=',') continue;
                fields.add(cell.toString());
                cell.setLength(0);
                if (c==',') continue;
                if (header==null) {
                    header=fields;
                    if (!header.containsAll(List.of("country_code","posted_date","warehouse_code","transaction_type",
                            "partner_sku","sku","item_nr","document_number","reason","quantity"))
                            || new HashSet<>(header).size()!=header.size()) throw new IOException("表头异常");
                } else {
                    if (fields.size()!=header.size()) throw new IOException("列数不一致");
                    Map<String,String> values = new LinkedHashMap<>();
                    for (int j=0;j<header.size();j++) values.put(header.get(j),fields.get(j));
                    LocalDate day = LocalDate.parse(values.get("posted_date"));
                    if (!site.equals(values.get("country_code")) || day.isBefore(start) || day.isAfter(end))
                        throw new IOException("站点或日期越界");
                    rows.add(new Entry(day,values,Integer.parseInt(values.get("quantity").trim()),json.writeValueAsString(values)));
                }
                fields=new ArrayList<>();
            } else cell.append(c);
        }
        if (quoted || header==null || rows.size()!=expected) throw new IOException("报表不完整");
        return rows;
    }
}
