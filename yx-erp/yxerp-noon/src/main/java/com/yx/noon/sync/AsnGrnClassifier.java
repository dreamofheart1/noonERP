package com.yx.noon.sync;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** GRN 只读分类：异常或无法识别的数据一律不具备自动入账资格。 */
public final class AsnGrnClassifier {
    public record Item(String partnerSku,String sku,int declared,int received,int rejected,boolean review,String note) {}
    private record Key(String partner,String sku) {}
    private static final class Counts { int declared,received,rejected; boolean evidence; }
    private AsnGrnClassifier() {}

    public static List<Item> classify(JsonNode declared,JsonNode grn) {
        return classify(declared, grn, true);
    }

    static List<Item> classifyForInventoryBook(JsonNode declared, JsonNode grn) {
        return classify(declared, grn, false);
    }

    private static List<Item> classify(JsonNode declared, JsonNode grn, boolean includeRejectedInLimit) {
        if(declared==null || !declared.isArray() || declared.isEmpty() || grn==null || !grn.isArray())
            throw new IllegalArgumentException("申报或收货明细不完整，需核对");
        Map<Key,Counts> rows=new LinkedHashMap<>(); Set<String> seenIds=new HashSet<>();
        for(JsonNode row:declared) {
            Key key=key(row); Counts n=rows.computeIfAbsent(key,k->new Counts()); n.declared=add(n.declared,quantity(row,"qty"));
        }
        for(JsonNode row:grn) {
            String id=row.path("id_partner_asn_received_line").asText("");
            if(id.isBlank() || !seenIds.add(id)) throw new IllegalArgumentException("收货明细缺少唯一标识或重复，需核对");
            JsonNode code=row.get("reject_reason_code"), reasons=row.get("reject_reasons");
            if(code==null || reasons==null || !(code.isNull() || code.isTextual()) || !reasons.isArray())
                throw new IllegalArgumentException("拒收信息不完整，需核对");
            boolean rejected=(code.isTextual() && !code.asText().isBlank()) || !reasons.isEmpty();
            int qty=quantity(row,"qty_received");
            // 只允许人工实收核对跳过明确标注为不可识别的无编码拒收行。
            if (!includeRejectedInLimit && unidentified(row)) continue;
            Key key=key(row); Counts n=rows.get(key);
            if (n == null) {
                if (rejected && !includeRejectedInLimit) n=rows.computeIfAbsent(key,k->new Counts());
                else throw new IllegalArgumentException("收货商品不在申报明细中，需核对");
            }
            n.evidence = true;
            if(rejected)n.rejected=add(n.rejected,qty); else n.received=add(n.received,qty);
        }
        List<Item> result=new ArrayList<>();
        for(var entry:rows.entrySet()) {
            Counts n=entry.getValue(); boolean review=!n.evidence || n.received>n.declared || (includeRejectedInLimit && (long)n.received+n.rejected>n.declared);
            result.add(new Item(entry.getKey().partner,entry.getKey().sku,n.declared,n.received,n.rejected,review,
                    !n.evidence ? "缺少商品收货明细，需核对" : (review ? (includeRejectedInLimit ? "正常与拒收数量超过申报，需核对" : "正常实收数量超过申报，需核对") : "")));
        }
        return List.copyOf(result);
    }
    private static boolean unidentified(JsonNode row) {
        return "rr_unidentified_nonscannable".equals(row.path("reject_reason_code").asText())
                && row.path("partner_sku").asText("").isBlank() && row.path("sku").asText("").isBlank();
    }

    static int unidentifiedQty(JsonNode received) {
        int total = 0;
        for (JsonNode row : received)
            if (unidentified(row)) total = add(total, quantity(row, "qty_received"));
        return total;
    }

    private static Key key(JsonNode n) {
        String p=n.path("partner_sku").asText("").trim(),s=n.path("sku").asText("").trim();
        if(p.isEmpty() || s.isEmpty())throw new IllegalArgumentException("商品编码缺失，需核对"); return new Key(p,s);
    }
    private static int quantity(JsonNode row,String name) {
        JsonNode n=row.get(name); if(n==null || !n.isIntegralNumber() || !n.canConvertToInt() || n.intValue()<0)
            throw new IllegalArgumentException("数量缺失或无效，需核对"); return n.intValue();
    }
    private static int add(int a,int b) { try{return Math.addExact(a,b);}catch(ArithmeticException e){throw new IllegalArgumentException("数量过大，需核对");} }
}
