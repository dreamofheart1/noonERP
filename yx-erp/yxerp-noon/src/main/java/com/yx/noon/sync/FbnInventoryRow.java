package com.yx.noon.sync;

import com.fasterxml.jackson.databind.JsonNode;

/** Seller Lab FBN 库存平台原始行（只取需要回读的列，不输出敏感数据）。 */
public record FbnInventoryRow(String siteCode, String partnerSku, String sku, String warehouseCode,
                              int saleable, int nonSaleable, int qty)
{
    public FbnInventoryRow {
        if (partnerSku != null) partnerSku = partnerSku.trim();
        if (sku != null) sku = sku.trim();
    }

    public static FbnInventoryRow from(JsonNode n, String site)
    {
        return new FbnInventoryRow(site,
                n.path("partner_sku").asText(""),
                n.path("sku").asText(""),
                n.path("warehouse_code").asText(""),
                requiredQuantity(n, "saleable"),
                requiredQuantity(n, "non_saleable"),
                requiredQuantity(n, "qty"));
    }

    private static int requiredQuantity(JsonNode row, String field)
    {
        JsonNode value = row.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0)
            throw new IllegalStateException("平台库存字段无效：" + field + "，未保存本次快照");
        return value.intValue();
    }
}
