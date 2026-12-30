package com.yx.noon.shipment;

import java.math.BigDecimal;
import java.util.List;

/** 不传 poIds 时仅更新运输信息；变更关联时同时提交打开弹窗时的采购单集合。 */
public record FirstLegUpdateInput(BigDecimal freightAmount, String currency, String carrier,
        String trackingNo, String remark, List<Long> poIds, List<Long> originalPoIds) {
    public FirstLegUpdateInput(BigDecimal freightAmount, String currency, String carrier, String trackingNo, String remark) {
        this(freightAmount, currency, carrier, trackingNo, remark, null, null);
    }
}
