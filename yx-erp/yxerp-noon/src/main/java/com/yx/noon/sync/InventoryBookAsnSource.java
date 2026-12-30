package com.yx.noon.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yx.framework.security.site.SiteAuthGuard;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 从平台 ASN 读取人工确认的入仓事件；不修改库存。 */
@Service
public class InventoryBookAsnSource {
    public record Issue(String asn, String message) {}
    public record Receipts(List<InventoryBookReplay.Event> events,List<Issue> issues) {}
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    private final ObjectMapper json=new ObjectMapper();
    public InventoryBookAsnSource(JdbcTemplate jdbc,SiteAuthGuard guard){this.jdbc=jdbc;this.guard=guard;}

    public Receipts load(String siteCode) {
        return load(siteCode, false);
    }

    public Receipts load(String siteCode, boolean includeUndated) {
        String site=NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        var events=new ArrayList<InventoryBookReplay.Event>();
        var issues=new ArrayList<Issue>();
        for(var asn:jdbc.queryForList("SELECT p.platform_asn_nr,c.receipt_snapshot AS items_json,c.confirmed_rows FROM noon_asn_platform p LEFT JOIN noon_asn_inventory_confirmation c ON c.platform_asn_id=p.id WHERE p.site_code=? AND (p.status='ASN_STATUS_INBOUNDED' OR c.platform_asn_id IS NOT NULL) ORDER BY p.id",site)) {
            String nr=Objects.toString(asn.get("platform_asn_nr"),"");
            if (asn.get("confirmed_rows") == null) {
                issues.add(new Issue(nr, "实收数量尚未确认"));
                continue;
            }
            try {
                JsonNode doc=json.readTree(Objects.toString(asn.get("items_json"),"null"));
                if(doc==null || !doc.path("declaredSinglePage").asBoolean(false)) throw new IllegalArgumentException("申报明细未确认完整");
                int unidentified = AsnGrnClassifier.unidentifiedQty(doc.path("received"));
                if (unidentified > 0) issues.add(new Issue(nr, "无法识别的拒收件未计入库存：" + unidentified + " 件"));
                var confirmed = json.readValue(asn.get("confirmed_rows").toString(),
                        new com.fasterxml.jackson.core.type.TypeReference<List<AsnInventoryConfirmation.Line>>() {});
                Map<List<String>, Integer> remaining = new HashMap<>();
                for (var line : confirmed) remaining.put(List.of(line.partnerSku(), line.sku()), line.confirmed());
                for(JsonNode row:doc.path("received")) {
                    String partner=row.path("partner_sku").asText().trim(),sku=row.path("sku").asText().trim();
                    var key = List.of(partner, sku);
                    int available = remaining.getOrDefault(key, 0);
                    int quantity = Math.min(available, row.path("qty_received").asInt());
                    remaining.put(key, available - quantity);
                    if(quantity==0) continue;
                    String id=row.path("id_partner_asn_received_line").asText(),raw=row.path("created_at").asText();
                    Instant when;
                    try { when=OffsetDateTime.parse(raw).toInstant(); }
                    catch(Exception e) {
                        if (!includeUndated) {
                            issues.add(new Issue(nr,partner+"：收货时间缺少可确认的时区"));
                            continue;
                        }
                        when = Instant.EPOCH;
                    }
                    events.add(new InventoryBookReplay.Event("ASN",nr+":"+id,partner,quantity,when));
                }
                for (var entry : remaining.entrySet())
                    if (entry.getValue() > 0) issues.add(new Issue(nr,entry.getKey().get(0)+"：确认数量超过收货明细，无法确定入仓时间和数量"));
            } catch(Exception e) {issues.add(new Issue(nr,e instanceof IllegalArgumentException?e.getMessage():"明细缺失或格式错误"));}
        }
        return new Receipts(List.copyOf(events),List.copyOf(issues));
    }
}
