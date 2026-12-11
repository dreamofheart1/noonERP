package com.yx.noon.sync;

import com.yx.noon.asn.AsnItemRow;
import java.util.*;

/** Pure validation for the boundary between Noon GRN evidence and ERP shipment lines. */
public final class AsnReceiptMatcher {
    public record Match(long asnItemId, String partnerSku, int shipped, int received, int rejected) {}
    private AsnReceiptMatcher() {}

    public static List<Match> match(List<AsnGrnClassifier.Item> platform, List<AsnItemRow> lines) {
        return matchReviewed(platform, lines, null);
    }
    public static List<Match> matchReviewed(List<AsnGrnClassifier.Item> platform, List<AsnItemRow> lines, Map<String,String> decisions) {
        return matchInternal(platform, lines, decisions, false);
    }
    /** 平台实收独立入账，允许系统单据已收货，不改变系统仓库存。 */
    public static List<Match> matchIndependent(List<AsnGrnClassifier.Item> platform, List<AsnItemRow> lines, Map<String,String> decisions) {
        return matchInternal(platform, lines, decisions, true);
    }
    private static List<Match> matchInternal(List<AsnGrnClassifier.Item> platform, List<AsnItemRow> lines, Map<String,String> decisions, boolean independent) {
        if (platform == null || platform.isEmpty() || lines == null || lines.isEmpty())
            throw new IllegalArgumentException("平台或系统 ASN 明细为空，需核对");
        Map<String, AsnItemRow> erp = new HashMap<>();
        for (AsnItemRow line : lines) {
            String partner = line.partnerSku() == null ? "" : line.partnerSku().trim();
            if (partner.isEmpty() || line.id() == null || line.qtyShipped() == null || line.qtyShipped() <= 0
                    || line.childBatchId() == null || (!independent && (!"IN_TRANSIT".equals(line.childStatus())
                    || (line.qtyReceived() != null && line.qtyReceived() != 0))))
                throw new IllegalArgumentException("系统 ASN 明细缺少编码或不处于未收货在途状态，需核对");
            if (erp.putIfAbsent(partner, line) != null)
                throw new IllegalArgumentException("同一商品对应多个系统明细，需核对批次分配");
        }
        List<Match> result = new ArrayList<>();
        for (AsnGrnClassifier.Item item : platform) {
            AsnItemRow line = erp.remove(item.partnerSku());
            if (line == null || line.qtyShipped() != item.declared())
                throw new IllegalArgumentException("平台和系统 ASN 商品或申报数量不一致，需核对");
            int received=item.received();
            if (item.review()) {
                String choice=decisions == null ? null : decisions.get(item.partnerSku());
                if ("SHIPPED".equals(choice)) received=line.qtyShipped();
                else if (!"PLATFORM".equals(choice)) throw new IllegalArgumentException(item.note());
            }
            if (received > line.qtyShipped()) throw new IllegalArgumentException("平台可售实收超过发运量，超额库存成本尚需处理，请勿入账");
            result.add(new Match(line.id(), item.partnerSku(), line.qtyShipped(), received, item.rejected()));
        }
        if (!erp.isEmpty()) throw new IllegalArgumentException("系统 ASN 存在平台未申报的商品，需核对");
        return List.copyOf(result);
    }
}
