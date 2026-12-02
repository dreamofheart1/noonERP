package com.yx.noon.sync;

import com.fasterxml.jackson.databind.JsonNode;

/** Seller Lab Sales 明细平台行；item_nr 仅明细标识，不是整单号。 */
public record SalesItemRow(String siteCode, String itemNr, String partnerSku, String sku,
                           String status, String fulfillmentModel,
                           String orderTs, String shipmentTs, String deliveredTs,
                           String priceAmount, String currencyCode, String awbNr,
                           String orderTimeBasis, String deliveredTimeBasis)
{
    public SalesItemRow(String siteCode, String itemNr, String partnerSku, String sku,
                        String status, String fulfillmentModel, String orderTs, String shipmentTs,
                        String deliveredTs, String priceAmount, String currencyCode, String awbNr)
    {
        this(siteCode, itemNr, partnerSku, sku, status, fulfillmentModel, orderTs, shipmentTs,
                deliveredTs, priceAmount, currencyCode, awbNr, null, null);
    }
    /** 用户确认 Sales 每条 item_nr 对应一件；完整编号保留用于跨站去重。 */
    public int getUnitQty() { return 1; }

    /** 仅用于展示关联；不可作为唯一键，也不能用缺少后缀推断订单已加载完整。 */
    public String getOrderGroupHint()
    {
        if (itemNr == null || !itemNr.matches(".+-[0-9]+$")) return null;
        return itemNr.replaceFirst("-[0-9]+$", "");
    }

    public static SalesItemRow from(JsonNode n, String site)
    {
        return new SalesItemRow(site,
                n.path("item_nr").asText(""),
                n.path("partner_sku").asText(""),
                n.path("sku").asText(""),
                n.path("status").asText(""),
                n.path("fulfillment_model").asText(""),
                text(n, "order_timestamp"),
                text(n, "shipment_timestamp"),
                text(n, "delivered_timestamp"),
                n.path("offer_price").isMissingNode() || n.path("offer_price").isNull()
                        ? null : n.path("offer_price").asText(),
                n.path("currency_code").asText(""),
                n.path("awb_nr").asText(""));
    }

    private static String text(JsonNode n, String key)
    {
        JsonNode v = n.path(key);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }
}
