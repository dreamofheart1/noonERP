package com.yx.noon.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yx.framework.security.site.SiteAuthGuard;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 从平台 ASN 读取可验证的正常实收事件；不修改库存。 */
@Service
public class InventoryBookAsnSource {
    public record Issue(String asn, String message) {}
    public record Receipts(List<InventoryBookReplay.Event> events,List<Issue> issues) {}
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    private final ObjectMapper json=new ObjectMapper();
    public InventoryBookAsnSource(JdbcTemplate jdbc,SiteAuthGuard guard){this.jdbc=jdbc;this.guard=guard;}

    public Receipts load(String siteCode) {
        String site=NoonSellerLabClient.requireSite(siteCode);
        guard.requireSite(site);
        var events=new ArrayList<InventoryBookReplay.Event>();
        var issues=new ArrayList<Issue>();
        for(var asn:jdbc.queryForList("SELECT platform_asn_nr,items_json FROM noon_asn_platform WHERE site_code=? AND status='ASN_STATUS_INBOUNDED' ORDER BY id",site)) {
            String nr=Objects.toString(asn.get("platform_asn_nr"),"");
            try {
                JsonNode doc=json.readTree(Objects.toString(asn.get("items_json"),"null"));
                if(doc==null || !doc.path("declaredSinglePage").asBoolean(false)) throw new IllegalArgumentException("申报明细未确认完整");
                var classified=AsnGrnClassifier.classify(doc.get("declared"),doc.get("received"));
                Set<String> review=new HashSet<>();
                for(var item:classified) if(item.review()) {review.add(item.partnerSku()+"\u0000"+item.sku());issues.add(new Issue(nr,item.partnerSku()+"："+item.note()));}
                for(JsonNode row:doc.path("received")) {
                    String partner=row.path("partner_sku").asText().trim(),sku=row.path("sku").asText().trim();
                    if(review.contains(partner+"\u0000"+sku)) continue;
                    JsonNode reason=row.get("reject_reason_code");
                    if((reason!=null && reason.isTextual() && !reason.asText().isBlank()) || !row.path("reject_reasons").isEmpty()) continue;
                    int quantity=row.path("qty_received").asInt();
                    if(quantity==0) continue;
                    String id=row.path("id_partner_asn_received_line").asText(),raw=row.path("created_at").asText();
                    Instant when;
                    try { when=OffsetDateTime.parse(raw).toInstant(); }
                    catch(Exception e) {issues.add(new Issue(nr,partner+"：收货时间缺少可确认的时区"));continue;}
                    events.add(new InventoryBookReplay.Event("ASN",nr+":"+id,partner,quantity,when));
                }
            } catch(Exception e) {issues.add(new Issue(nr,e instanceof IllegalArgumentException?e.getMessage():"明细缺失或格式错误"));}
        }
        return new Receipts(List.copyOf(events),List.copyOf(issues));
    }
}
