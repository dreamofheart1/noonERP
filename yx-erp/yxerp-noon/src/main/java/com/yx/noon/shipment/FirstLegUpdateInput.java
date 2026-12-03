package com.yx.noon.shipment;
import java.math.BigDecimal;
/** 可在发运前后补录的信息；不接受站点、采购单或状态。 */
public record FirstLegUpdateInput(BigDecimal freightAmount, String currency, String carrier, String trackingNo, String remark) {}
